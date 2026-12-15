package com.example.laya

import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.QueueDiffListener
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.QueueItem
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.playback.player.RepeatMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueStabilityTest {
    @Test
    fun concurrentInsertsKeepProjectionAndSnapshotInTheSameOrder() = runBlocking {
        val projected = mutableListOf<QueueItem>()
        val engine = QueueEngine(diffListener = object : QueueDiffListener {
            override suspend fun onPlaylistReplaced(
                items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean
            ) {
                projected.clear()
                projected.addAll(items)
            }

            override suspend fun onMediaItemAdded(index: Int, item: QueueItem) {
                delay(1)
                projected.add(index, item)
            }
        })
        engine.setContext(listOf("current", "next"), 0, "Context")
        coroutineScope {
            repeat(200) {
                launch(Dispatchers.Default) { engine.playNext("intentional-duplicate") }
            }
        }
        assertEquals(engine.snapshot.value.items, projected)
        assertEquals(202, projected.map { it.queueItemId }.toSet().size)
    }

    @Test
    fun automaticTransitionCommitsIdentityWithoutASecondSeek() = runBlocking {
        val seeks = mutableListOf<Int>()
        val engine = QueueEngine(diffListener = object : QueueDiffListener {
            override suspend fun onSeekToTrack(index: Int, positionMs: Long) {
                seeks.add(index)
            }
        })
        engine.toggleAutoplay()
        engine.setContext(listOf("a", "b"), 0, "Context")
        val first = engine.snapshot.value.currentItem!!
        val second = engine.snapshot.value.contextQueue.single()
        engine.onPlayerTransition(second.queueItemId) { true }
        engine.onPlayerTransition(first.queueItemId) { false }
        assertEquals(second, engine.snapshot.value.currentItem)
        assertTrue(seeks.isEmpty())

        assertEquals(RepeatMode.ALL, engine.cycleRepeat())
        engine.onTerminalPlayback(second.queueItemId) { true }
        engine.onTerminalPlayback(second.queueItemId) { true }
        assertEquals("a", engine.snapshot.value.currentItem?.trackKey)
        assertEquals(listOf(2), seeks)
    }

    @Test
    fun blockedRecommendationFetchDoesNotBlockQueueAndCanOnlyAddFreshEntries() = runBlocking {
        val suggestions = CompletableDeferred<List<String>>()
        val engine = QueueEngine(scope = this, autoplayProvider = AutoplayProvider { _, _, _ -> suggestions.await() })
        engine.setSingleTrack("current")
        withTimeout(1_000) { engine.playNext("manual") }
        suggestions.complete(listOf("current", "manual", "fresh", "fresh"))
        engine.awaitAutoplay()
        assertEquals(listOf("manual"), engine.snapshot.value.userQueue.map { it.trackKey })
        assertEquals(listOf("fresh"), engine.snapshot.value.autoplayQueue.map { it.trackKey })
    }

    @Test
    fun restoredPositionIsProjectedPausedAfterAttaching() = runBlocking {
        val engine = QueueEngine()
        val entries = listOf(QueueItem(trackKey = "one", origin = QueueOrigin.CONTEXT))
        engine.restoreFromPersistence(entries, 0, false, RepeatMode.OFF, false, "Album", 45_123)
        val projection = object : QueueDiffListener {
            override suspend fun onPlaylistReplaced(
                items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean
            ) {
                assertEquals(entries, items)
                assertEquals(0, startIndex)
                assertEquals(45_123L, positionMs)
                assertFalse(autoPlay)
            }
        }
        engine.attachProjection(projection)
        engine.detachProjection(projection)
        engine.attachProjection(projection)
    }

    @Test
    fun shuffleCanRestoreOriginalOrderAfterProcessRestart() = runBlocking {
        val entries = listOf("now", "one", "two", "three").map { QueueItem(trackKey = it, origin = QueueOrigin.CONTEXT) }
        val engine = QueueEngine()
        engine.restoreFromPersistence(
            persistedItems = listOf(entries[0], entries[3], entries[1], entries[2]),
            savedCurrentIndex = 0,
            savedIsShuffle = true,
            savedRepeatMode = RepeatMode.OFF,
            savedIsAutoplay = false,
            savedSourceTitle = "Album",
            savedOriginalContextOrder = entries.drop(1).map { it.queueItemId },
            savedContextTrackKeys = entries.map { it.trackKey }
        )
        engine.toggleShuffle()
        assertEquals(entries, engine.snapshot.value.items)
    }

    @Test
    fun refreshAndClearOnlyReplaceRecommendations() = runBlocking {
        var generation = 0
        val engine = QueueEngine(scope = this, autoplayProvider = AutoplayProvider { _, _, _ ->
            listOf("suggestion-${++generation}")
        })
        engine.setContext(listOf("current", "album-next"), 0, "Album")
        engine.awaitAutoplay()
        val manual = engine.playNext("manual")
        assertEquals(listOf("suggestion-1"), engine.snapshot.value.autoplayQueue.map { it.trackKey })
        engine.refreshRecommendations()
        engine.awaitAutoplay()
        assertEquals(listOf("suggestion-2"), engine.snapshot.value.autoplayQueue.map { it.trackKey })
        engine.clearRecommendations()
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
        assertEquals(listOf(manual), engine.snapshot.value.userQueue)
        assertEquals(listOf("album-next"), engine.snapshot.value.contextQueue.map { it.trackKey })
    }

    @Test
    fun promotingRecommendationDoesNotPreventIntentionalManualDuplicates() = runBlocking {
        val engine = QueueEngine(scope = this, autoplayProvider = AutoplayProvider { _, _, _ ->
            listOf("recommended")
        })
        engine.setSingleTrack("current")
        engine.awaitAutoplay()
        engine.playNext("recommended")
        engine.addToQueue("recommended")
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
        assertEquals(2, engine.snapshot.value.userQueue.map { it.queueItemId }.distinct().size)
    }
}
