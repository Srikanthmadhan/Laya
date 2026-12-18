package com.example.laya

import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.playback.player.RepeatMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextQueueGenerationTest {

    @Test
    fun selectingTrackThreeInAlbumEnqueuesSuffixOnlyAndNeverRestartsPrefixWithRepeatOff() = runBlocking {
        val engine = QueueEngine()
        val album = listOf("1", "2", "3", "4", "5", "6")

        engine.setContext(album, startIndex = 2, sourceTitle = "Album")
        val snap = engine.snapshot.value

        assertEquals("3", snap.currentItem?.trackKey)
        assertEquals(listOf("4", "5", "6"), snap.contextQueue.map { it.trackKey })

        // Play through 4, 5, 6 and confirm 1 and 2 never appear after 6
        val playedOrder = mutableListOf(snap.currentItem!!.trackKey)
        while (engine.skipNext()) {
            playedOrder += engine.snapshot.value.currentItem!!.trackKey
        }
        assertEquals(listOf("3", "4", "5", "6"), playedOrder)
        assertFalse(engine.skipNext())
    }

    @Test
    fun replacingContextPreservesManuallyQueuedUserLayerAndDeduplicatesContext() = runBlocking {
        val engine = QueueEngine()
        engine.setContext(listOf("old-1", "old-2"), startIndex = 0, sourceTitle = "Old Album")
        engine.playNext("manual-1")
        engine.addToQueue("manual-2")

        // Switch to playlist with duplicate entries, starting at "p2" (index 1)
        engine.setContext(listOf("p1", "p2", "p3", "p2", "p4", "p3"), startIndex = 1, sourceTitle = "Playlist")
        val snap = engine.snapshot.value

        assertEquals("p2", snap.currentItem?.trackKey)
        assertEquals(listOf("manual-1", "manual-2"), snap.userQueue.map { it.trackKey })
        // Duplicate "p2" and "p3" must not be reinserted after their first appearance
        assertEquals(listOf("p3", "p4"), snap.contextQueue.map { it.trackKey })
        assertEquals(
            listOf("p2", "manual-1", "manual-2", "p3", "p4"),
            snap.items.drop(snap.currentIndex).map { it.trackKey }
        )
    }

    @Test
    fun shuffleKeepsSelectedTrackFirstAndShufflesOnlyRemainingContext() = runBlocking {
        val engine = QueueEngine()
        val tracks = (1..12).map { "t$it" }
        engine.setContext(tracks, startIndex = 2, sourceTitle = "Playlist", shuffle = true)
        val snap = engine.snapshot.value

        assertTrue(snap.isShuffle)
        assertEquals("t3", snap.currentItem?.trackKey)
        val upcomingKeys = snap.contextQueue.map { it.trackKey }
        assertEquals((4..12).map { "t$it" }.toSet(), upcomingKeys.toSet())
        assertEquals(9, upcomingKeys.size)

        // Turning shuffle off restores original suffix order 4..12
        engine.toggleShuffle()
        assertEquals((4..12).map { "t$it" }, engine.snapshot.value.contextQueue.map { it.trackKey })
    }

    @Test
    fun repeatModesAndAutoplayRespectLayerBoundaries() = runBlocking {
        var autoplayCalls = 0
        val engine = QueueEngine(
            scope = this,
            autoplayProvider = AutoplayProvider { _, excluded, _ ->
                autoplayCalls++
                listOf("rec-1", "rec-2").filterNot(excluded::contains)
            }
        )
        val album = listOf("1", "2", "3", "4", "5", "6")
        engine.setContext(album, startIndex = 0, sourceTitle = "Album")
        engine.awaitAutoplay()
        // With 5 tracks remaining in context (>2), autoplay does not trigger yet
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
        assertEquals(0, autoplayCalls)

        // Repeat ONE stays on current track on natural terminal playback
        engine.cycleRepeat() // ALL
        engine.cycleRepeat() // ONE
        assertEquals(RepeatMode.ONE, engine.snapshot.value.repeatMode)
        val firstId = engine.snapshot.value.currentItem!!.queueItemId
        engine.onTerminalPlayback(firstId) { true }
        assertEquals(firstId, engine.snapshot.value.currentItem?.queueItemId)

        // Repeat ALL loops collection after last track
        engine.cycleRepeat() // OFF
        engine.cycleRepeat() // ALL
        engine.jumpTo(engine.snapshot.value.items.last().queueItemId)
        assertTrue(engine.skipNext())
        assertEquals("1", engine.snapshot.value.currentItem?.trackKey)

        // Repeat OFF + Autoplay ON fills Layer 4 after context winds down
        engine.cycleRepeat() // ONE
        engine.cycleRepeat() // OFF
        assertEquals(RepeatMode.OFF, engine.snapshot.value.repeatMode)
        engine.jumpTo(engine.snapshot.value.items.last { it.origin == QueueOrigin.CONTEXT }.queueItemId)
        engine.awaitAutoplay()
        assertTrue(engine.snapshot.value.autoplayQueue.isNotEmpty())
        assertTrue(engine.skipNext())
        assertEquals(QueueOrigin.AUTOPLAY, engine.snapshot.value.currentItem?.origin)
    }
}
