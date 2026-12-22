package com.example.laya

import android.net.Uri
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.data.local.preferences.HomeSource
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.OutputRoute
import com.example.laya.playback.player.SleepTimerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class Phase03SoundStudioTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun settingsSearchAndConditionalDownloadsWorkCorrectly() {
        runBlocking {
            compose.activity.preferenceManager.setHomeSource(HomeSource.OFFLINE)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").performClick()

        // Downloads section must be completely hidden when Home is Offline
        compose.onNodeWithTag("settings-search").performTextInput("Downloads")
        compose.onNodeWithTag("settings-downloads-section").assertDoesNotExist()
        compose.onNodeWithTag("settings-search").performTextClearance()

        // Switch Home source to Online and verify Downloads section becomes visible
        runBlocking {
            compose.activity.preferenceManager.setHomeSource(HomeSource.ONLINE)
            compose.activity.preferenceManager.preferencesFlow.first { it.homeSource == HomeSource.ONLINE }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("settings-search").performTextInput("Downloads")
        compose.onNodeWithText("Wi-Fi only downloads").performClick()
        compose.waitUntil(3_000) {
            compose.onAllNodesWithTag("settings-downloads-section").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-downloads-section").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithTag("settings-search").performTextClearance()
        compose.onNodeWithTag("settings-search").performTextInput("Lyrics")
        compose.onNodeWithText("Auto-fetch Synced Lyrics (LRCLIB)").performClick()
        compose.onNodeWithText("Auto-fetch Synced Lyrics (LRCLIB)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithTag("settings-search").performTextClearance()
        compose.onNodeWithTag("settings-search").performTextInput("Diagnostics")
        compose.onNodeWithText("Diagnostics").performClick()
        compose.onNodeWithText("Export Diagnostics").assertIsDisplayed()

        runBlocking {
            compose.activity.preferenceManager.setHomeSource(HomeSource.OFFLINE)
        }
    }

    @Test
    fun soundStudioPresetsRouteProfilesAndBypassPersistAcrossRecreation() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Audio & Playback").performClick()
        compose.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        ).performScrollToNode(hasText("Sound Studio"))
        compose.onNodeWithTag("settings-open-sound-studio").performClick()

        compose.onNodeWithText("Audio effects").assertIsDisplayed()
        compose.onNodeWithText("Frequency Response Curve").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Experimental HRTF Binaural", substring = true).performScrollTo().assertIsDisplayed()

        // Apply Studio built-in preset
        compose.onNodeWithTag("preset-studio").performScrollTo().performClick()
        compose.waitUntil(3_000) {
            compose.activity.playerManager.soundStudioManager.uiState.value.activePresetId == "studio"
        }
        assertEquals("studio", compose.activity.playerManager.soundStudioManager.uiState.value.activePresetId)

        // Toggle A/B Bypass preserves underlying knob state
        compose.onNodeWithTag("sound-studio-bypass").performClick()
        assertTrue(compose.activity.playerManager.soundStudioManager.uiState.value.bypassActive)
        compose.onNodeWithTag("sound-studio-bypass").performClick()
        assertEquals("studio", compose.activity.playerManager.soundStudioManager.uiState.value.activePresetId)

        // Switch per-route profile independently for Bluetooth
        compose.onNodeWithTag("route-chip-bluetooth").performScrollTo().performClick()
        compose.onNodeWithTag("preset-vocal").performScrollTo().performClick()
        compose.waitUntil(3_000) {
            val profile = compose.activity.playerManager.soundStudioManager.uiState.value.routeProfiles[OutputRoute.BLUETOOTH]
            profile?.presetId == "vocal"
        }

        // Verify DataStore persistence across Activity recreation
        compose.activityRule.scenario.recreate()
        compose.waitUntil(5_000) {
            runCatching {
                compose.activity.playerManager.soundStudioManager.uiState.value.routeProfiles[OutputRoute.BLUETOOTH]?.presetId == "vocal"
            }.getOrDefault(false)
        }
        val stateAfterRecreate = compose.activity.playerManager.soundStudioManager.uiState.value
        assertEquals("vocal", stateAfterRecreate.routeProfiles[OutputRoute.BLUETOOTH]?.presetId)

        // Clean up back to Pure
        compose.activity.playerManager.soundStudioManager.selectRouteForEditing(OutputRoute.BLUETOOTH)
        compose.activity.playerManager.soundStudioManager.resetSelectedRouteProfile()
        compose.activity.playerManager.soundStudioManager.selectRouteForEditing(OutputRoute.SPEAKER, followHardware = true)
        compose.activity.playerManager.soundStudioManager.resetSelectedRouteProfile()
    }

    @Test
    fun sleepTimerAndExoPlayerDspPipelineProcessRealLocalAudio() = runBlocking<Unit> {
        val playerManager = compose.activity.playerManager
        val soundStudio = playerManager.soundStudioManager

        withContext(Dispatchers.Main) {
            playerManager.sleepTimerManager.startTimerMinutes(15) {}
        }
        assertTrue(playerManager.sleepTimerManager.remainingSeconds.value > 0)
        withContext(Dispatchers.Main) {
            playerManager.sleepTimerManager.setEndOfQueueMode()
        }
        assertEquals(SleepTimerMode.EndOfQueue, playerManager.sleepTimerManager.mode.value)
        withContext(Dispatchers.Main) {
            playerManager.sleepTimerManager.cancel()
        }

        // Write a real 5-second 48kHz stereo WAV test file
        val wavFile = File(compose.activity.filesDir, "laya_phase03_dsp_test.wav")
        writeTestWav(wavFile, durationSec = 5, sampleRate = 48_000)

        try {
            val fileUri = Uri.fromFile(wavFile).toString()
            val testSong = Song(
                title = "DSP Test Tone",
                artist = "Laya Diagnostics",
                album = "Phase 03",
                durationMs = 5000L,
                contentUri = fileUri,
                mimeType = "audio/wav",
                isOnline = false,
                storedKey = fileUri
            )
            soundStudio.applyPreset("studio")
            withContext(Dispatchers.Main) {
                playerManager.playSong(testSong)
            }

            val startMs = System.currentTimeMillis()
            while (System.currentTimeMillis() - startMs < 15_000L) {
                val t = compose.activity.audioProcessor.telemetry.value
                if (t.sampleRateHz == 48_000 && t.channelCount == 2 && !t.activeDspPath.startsWith("Pure")) break
                kotlinx.coroutines.delay(150)
            }
            val activeTelemetry = compose.activity.audioProcessor.telemetry.value
            assertTrue(
                "DSP telemetry was not populated (conn=${playerManager.connectionState.value}, playing=${playerManager.isPlaying.value}, song=${playerManager.currentSong.value?.stableSongKey}, telemetry=$activeTelemetry)",
                activeTelemetry.sampleRateHz > 0
            )
            assertEquals(48_000, activeTelemetry.sampleRateHz)
            assertEquals(2, activeTelemetry.channelCount)
            assertTrue(activeTelemetry.activeDspPath.contains("EQ"))

            // Flip to Pure bypass live during playback
            soundStudio.setBypassActive(true)
            compose.waitUntil(3_000) {
                compose.activity.audioProcessor.telemetry.value.activeDspPath.startsWith("Pure")
            }
        } finally {
            withContext(Dispatchers.Main) {
                playerManager.pausePlayback()
            }
            soundStudio.setBypassActive(false)
            soundStudio.resetSelectedRouteProfile()
            wavFile.delete()
        }
    }

    @Test
    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    fun homePreservesPlaybackAndRemovingTheTaskStopsIt() = runBlocking<Unit> {
        val activity = compose.activity
        val playerManager = activity.playerManager
        val activityManager = activity.getSystemService(android.app.ActivityManager::class.java)
        val notifications = activity.getSystemService(android.app.NotificationManager::class.java)
        val task = activityManager.appTasks.first { it.taskInfo?.taskId == activity.taskId }
        val wav = File(activity.filesDir, "laya_task_removal_test.wav")
        writeTestWav(wav, durationSec = 18, sampleRate = 48_000)
        val uri = Uri.fromFile(wav).toString()
        try {
            withContext(Dispatchers.Main) {
                playerManager.playSong(Song(
                    title = "Task Removal Tone", artist = "Laya Diagnostics", album = "Playback fixtures",
                    durationMs = 18_000L, contentUri = uri, mimeType = "audio/wav", storedKey = uri
                ))
            }
            kotlinx.coroutines.withTimeout(12_000L) { playerManager.isPlaying.first { it } }
            withContext(Dispatchers.Main) { activity.moveTaskToBack(true) }
            kotlinx.coroutines.delay(600)
            assertTrue("Backgrounding the task should preserve playback", playerManager.isPlaying.value)
            withContext(Dispatchers.Main) { task.finishAndRemoveTask() }
            kotlinx.coroutines.withTimeout(6_000L) {
                playerManager.isPlaying.first { !it }
                while (notifications.activeNotifications.any { it.id == 1001 }) {
                    kotlinx.coroutines.delay(100)
                }
            }
        } finally {
            withContext(Dispatchers.Main) { playerManager.pausePlayback() }
            wav.delete()
        }
    }

    private fun writeTestWav(file: File, durationSec: Int, sampleRate: Int) {
        val channels = 2
        val numFrames = sampleRate * durationSec
        val dataBytes = numFrames * channels * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataBytes)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1) // PCM
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * channels * 2)
        buffer.putShort((channels * 2).toShort())
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataBytes)
        for (i in 0 until numFrames) {
            val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 12000.0).toInt().toShort()
            buffer.putShort(sample)
            buffer.putShort(sample)
        }
        file.writeBytes(buffer.array())
    }
}
