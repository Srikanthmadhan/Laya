package com.example.laya

import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.playback.player.LayaPlayerManager
import com.example.laya.playback.player.RepeatMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlinePlaybackServiceTest {
    @Test
    fun realServiceStreamsSwitchesAndContinuesWithTheScreenOff() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveService") == "true")
        val context = instrumentation.targetContext
        lateinit var player: LayaPlayerManager

        suspend fun await(label: String, ready: () -> Boolean) = withTimeout(30_000) {
            try {
                while (!ready()) delay(100)
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                throw AssertionError("Timed out waiting for " + label + ". Failure: " +
                    player.queueManager.playbackFailure.value?.name.orEmpty())
            }
        }

        fun shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
                .bufferedReader().use { it.readText() }

        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { player = it.playerManager }
            await("a focused app window before requesting audio focus") {
                var focused = false
                scenario.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            val catalogue = LayaMusicRepository(PreferenceManager(context), context)
            val first = catalogue.searchSongs("Vaseegara", 1).getOrThrow().songs
                .first { it.title.equals("Vaseegara", ignoreCase = true) }
            val second = catalogue.searchSongs("Munbe Vaa", 1).getOrThrow().songs
                .first { it.title.equals("Munbe Vaa", ignoreCase = true) }

            withContext(Dispatchers.Main) { player.playSong(first) }
            await("the first online song") {
                player.currentSong.value?.stableSongKey == first.stableSongKey &&
                    player.isPlaying.value && player.currentPositionMs.value > 750L
            }
            withContext(Dispatchers.Main) { player.pausePlayback() }
            await("pause") { !player.isPlaying.value }
            // MediaController can publish a masked position before the playback
            // service confirms the real pause point. Check stability after both
            // have settled.
            withTimeout(5_000L) {
                var observed: Long
                do {
                    observed = player.currentPositionMs.value
                    delay(400)
                } while (player.isPlaying.value || observed != player.currentPositionMs.value)
            }
            val pausedAt = player.currentPositionMs.value
            delay(500)
            assertEquals(pausedAt, player.currentPositionMs.value)
            withContext(Dispatchers.Main) { player.togglePlayPause() }
            await("resume") { player.isPlaying.value && player.currentPositionMs.value > pausedAt + 250L }
            val target = player.durationMs.value / 2
            assertTrue(target > 10_000L)
            withContext(Dispatchers.Main) { player.seekTo(target) }
            await("playback beyond the seek point") { player.isPlaying.value && player.currentPositionMs.value > target + 500L }

            withContext(Dispatchers.Main) {
                player.playSong(first)
                player.playSong(second)
            }
            await("the latest track selection") {
                player.currentSong.value?.stableSongKey == second.stableSongKey &&
                    player.isPlaying.value && player.currentPositionMs.value in 500L..30_000L
            }

            withContext(Dispatchers.Main) { player.playCollection(listOf(first, second), first.title) }
            await("the two-song queue") {
                player.currentSong.value?.stableSongKey == first.stableSongKey &&
                    player.isPlaying.value && player.currentPositionMs.value > 750L &&
                    player.queueManager.engine.snapshot.value.contextQueue.any { it.trackKey == second.stableSongKey }
            }
            val beforeRecreation = player.currentPositionMs.value
            scenario.recreate()
            await("playback through activity recreation") {
                player.currentSong.value?.stableSongKey == first.stableSongKey &&
                    player.isPlaying.value && player.currentPositionMs.value > beforeRecreation
            }

            repeat(3) {
                shell("cmd media_session dispatch next")
                await("the system Next command") {
                    player.currentSong.value?.stableSongKey == second.stableSongKey &&
                        player.isPlaying.value && player.currentPositionMs.value > 250L
                }
                withContext(Dispatchers.Default) {
                    player.queueManager.withActiveQueue { engine ->
                        val entry = engine.snapshot.value.items.first { it.trackKey == first.stableSongKey }
                        engine.jumpTo(entry.queueItemId)
                    }
                }
                await("a queue jump from a background caller") {
                    player.currentSong.value?.stableSongKey == first.stableSongKey &&
                        player.isPlaying.value && player.currentPositionMs.value > 250L
                }
            }

            val originalRepeat = player.repeatMode.value
            if (originalRepeat != RepeatMode.OFF) {
                repeat(if (originalRepeat == RepeatMode.ONE) 1 else 2) {
                    withContext(Dispatchers.Main) { player.cycleRepeatMode() }
                }
                await("repeat to be disabled for the radio test") { player.repeatMode.value == RepeatMode.OFF }
            }
            try {
                val previousEntry = player.queueManager.engine.snapshot.value.currentItem?.queueItemId
                withContext(Dispatchers.Main) { player.startOnlineRadio(listOf(first), first.title) }
                await("radio playback and recommendations") {
                    val queue = player.queueManager.engine.snapshot.value
                    player.currentSong.value?.stableSongKey == first.stableSongKey && player.isPlaying.value &&
                        queue.currentItem?.queueItemId != previousEntry && queue.autoplayQueue.isNotEmpty() &&
                        player.currentPositionMs.value > 750L && player.durationMs.value > 10_000L
                }
                val recommended = player.queueManager.engine.snapshot.value.autoplayQueue
                val unique = recommended.map { it.trackKey }.toSet()
                assertEquals(recommended.size, unique.size)
                assertTrue(first.stableSongKey !in unique)
                withContext(Dispatchers.Main) { player.seekTo(player.durationMs.value - 400L) }
                await("the first autoplay transition") {
                    player.currentSong.value?.stableSongKey in unique && player.isPlaying.value &&
                        player.currentPositionMs.value >= 500L
                }

                shell("input keyevent KEYCODE_HOME")
                val backgroundAt = player.currentPositionMs.value
                await("background playback progress") {
                    player.isPlaying.value && player.currentPositionMs.value > backgroundAt + 750L
                }
                shell("input keyevent KEYCODE_SLEEP")
                try {
                    await("the screen turning off") {
                        shell("dumpsys power").contains("mWakefulness=Asleep") ||
                            shell("dumpsys power").contains("mWakefulness=Dozing")
                    }
                    val screenOffAt = player.currentPositionMs.value
                    await("screen-off playback progress") {
                        player.isPlaying.value && player.currentPositionMs.value > screenOffAt + 2_000L
                    }
                } finally {
                    shell("input keyevent KEYCODE_WAKEUP")
                    shell("wm dismiss-keyguard")
                }
            } finally {
                if (originalRepeat != RepeatMode.OFF) {
                    repeat(if (originalRepeat == RepeatMode.ALL) 1 else 2) {
                        withContext(Dispatchers.Main) { player.cycleRepeatMode() }
                    }
                }
                withContext(Dispatchers.Main) { player.pausePlayback() }
                await("playback to pause after the test") { !player.isPlaying.value }
            }
        }
    }
}
