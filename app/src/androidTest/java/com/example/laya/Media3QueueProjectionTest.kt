package com.example.laya

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.playback.service.Media3QueueProjection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class Media3QueueProjectionTest {
    @Test
    fun realTimelineMatchesThroughQueueEditsAndPlayerRecreation() = runBlocking {
        withContext(Dispatchers.Main) {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val wav = File.createTempFile("queue-projection-", ".wav", context.cacheDir)
            val audioSize = 8_000 * 2 * 3
            val wave = ByteBuffer.allocate(44 + audioSize).order(ByteOrder.LITTLE_ENDIAN)
            wave.put("RIFF".toByteArray()).putInt(36 + audioSize).put("WAVEfmt ".toByteArray())
            wave.putInt(16).putShort(1).putShort(1).putInt(8_000).putInt(16_000)
            wave.putShort(2).putShort(16).put("data".toByteArray()).putInt(audioSize)
            wav.writeBytes(wave.array())
            val engine = QueueEngine(dispatcher = Dispatchers.Main.immediate)
            engine.toggleAutoplay()
            var player = ExoPlayer.Builder(context).build()
            fun projection() = Media3QueueProjection(player) { items ->
                items.map {
                    MediaItem.Builder()
                        .setUri(Uri.fromFile(wav))
                        .setMediaId(it.queueItemId)
                        .build()
                }
            }
            fun assertTimeline() {
                assertEquals(
                    engine.snapshot.value.items.map { it.queueItemId },
                    (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
                )
                assertEquals(engine.snapshot.value.currentItem?.queueItemId, player.currentMediaItem?.mediaId)
            }

            var bridge = projection()
            try {
                engine.attachProjection(bridge)
                engine.setContext(listOf("a", "b", "c", "d"), 0, "Album", autoPlay = false)
                withTimeout(5_000) {
                    while (player.playbackState != androidx.media3.common.Player.STATE_READY) delay(10)
                }
                player.play()
                withTimeout(5_000) {
                    while (player.currentPosition < 200L) {
                        check(player.playerError == null) { "Local WAV playback failed" }
                        delay(10)
                    }
                }
                player.pause()
                val manual = engine.playNext("b")
                engine.addToQueue("b")
                player.seekTo(680L)
                // Repair a shortened upcoming timeline without moving the current track or playback head.
                player.removeMediaItem(player.mediaItemCount - 1)
                engine.toggleShuffle()
                assertTimeline()
                assertEquals(680L, player.currentPosition)
                engine.toggleShuffle()
                repeat(20) {
                    engine.toggleShuffle()
                    assertTimeline()
                    assertEquals(680L, player.currentPosition)
                }
                engine.reorderWithinSection(QueueOrigin.CONTEXT, 0, 2)
                engine.remove(manual.queueItemId)
                engine.clearUserQueue()
                val upcoming = engine.snapshot.value.contextQueue
                assertTrue(engine.reorderUpcoming(upcoming.last().queueItemId, upcoming.first().queueItemId))
                assertTimeline()
                assertEquals(680L, player.currentPosition)
                val removed = engine.removeUpcoming(setOf(upcoming.first().queueItemId))
                assertTimeline()
                assertTrue(engine.undoRemoval(removed))
                assertTimeline()
                assertTrue(engine.moveUpcoming(setOf(upcoming.last().queueItemId), true))
                assertTimeline()
                assertEquals(680L, player.currentPosition)

                assertTimeline()

                val entry = player.currentMediaItem!!.mediaId
                bridge.close()
                engine.detachProjection(bridge)
                player.release()
                wav.delete()
                player = ExoPlayer.Builder(context).build()
                bridge = projection()
                engine.attachProjection(bridge, entry, 680L)
                assertTimeline()
                assertEquals(680L, player.currentPosition)
                assertFalse(player.playWhenReady)
            } finally {
                bridge.close()
                engine.detachProjection(bridge)
                player.release()
            }
        }
    }
}
