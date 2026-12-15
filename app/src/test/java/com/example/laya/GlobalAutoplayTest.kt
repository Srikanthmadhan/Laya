package com.example.laya

import com.example.laya.playback.player.AutoplayRequest
import com.example.laya.playback.player.QueueDiffListener
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.QueueItem
import kotlinx.coroutines.CompletableDeferred
import com.example.laya.playback.player.RecordingIdentity
import com.example.laya.playback.player.SessionAutoplayProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalAutoplayTest {
    @Test
    fun unavailableRecommendationsLeaveSelectedTrackPlaying() = runBlocking {
        val requestStarted = CompletableDeferred<Unit>()
        val failure = CompletableDeferred<Unit>()
        val provider = object : SessionAutoplayProvider {
            override suspend fun provideSuggestions(request: AutoplayRequest): List<String> {
                requestStarted.complete(Unit)
                failure.await()
                throw java.io.IOException("Catalogue unavailable")
            }
        }
        var projected: QueueItem? = null
        val engine = QueueEngine(scope = this, autoplayProvider = provider, diffListener = object : QueueDiffListener {
            override suspend fun onPlaylistReplaced(items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean) {
                if (autoPlay) projected = items[startIndex]
            }
        })
        engine.setSingleTrack("selected")
        withTimeout(3_000) { requestStarted.await() }
        assertEquals("selected", projected?.trackKey)
        failure.complete(Unit)
        withTimeout(3_000) { engine.awaitAutoplay() }
        assertEquals(projected, engine.snapshot.value.currentItem)
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
    }

    @Test
    fun refillsAnchoredQueueAndStopsWithoutRepeatingAcrossRestore() = runBlocking {
        val requests = mutableListOf<AutoplayRequest>()
        val catalogue = (1..40).map { "track-$it" }
        val source = object : SessionAutoplayProvider {
            override suspend fun provideSuggestions(request: AutoplayRequest): List<String> {
                requests += request
                return listOf("seed-deluxe", "dismissed-deluxe") +
                    catalogue.filterNot(request.excludedKeys::contains).take(request.count)
            }
        }
        val identity: (String) -> RecordingIdentity = { key ->
            RecordingIdentity(key.removeSuffix("-deluxe"), setOf("artist"), 180_000)
        }
        fun engine() = QueueEngine(scope = this, autoplayProvider = source, recordingIdentity = identity,
            diffListener = object : QueueDiffListener {})

        val original = engine()
        original.setSingleTrack("seed")
        withTimeout(3_000) { original.awaitAutoplay() }
        assertEquals(12, original.snapshot.value.autoplayQueue.size)
        original.excludeSuggestion("dismissed")
        original.playNext("manual")
        assertTrue(original.skipNext())
        assertEquals("manual", original.snapshot.value.currentItem?.trackKey)
        repeat(20) { assertTrue(original.skipNext()) }
        original.awaitAutoplay()
        val saved = original.snapshot.value
        val restored = engine()
        restored.restoreFromPersistence(saved.items, saved.currentIndex, saved.isShuffle, saved.repeatMode,
            saved.isAutoplay, saved.contextSourceTitle, savedContextTrackKeys = saved.contextTrackKeys,
            savedAnchor = saved.sessionAnchor, savedRejectedTracks = saved.rejectedTracks)
        restored.attachProjection(object : QueueDiffListener {})
        withTimeout(3_000) {
            repeat(20) { assertTrue(restored.skipNext()) }
            assertFalse(restored.skipNext())
            assertFalse(restored.skipNext())
        }
        val tracks = restored.snapshot.value.items.map { it.trackKey }
        assertEquals(listOf("seed", "manual") + catalogue, tracks)
        assertTrue(requests.all { it.anchorKey == "seed" })
        assertTrue(requests.any { it.currentKey != "seed" })
    }

    @Test
    fun orderedCollectionAndManualEntriesPlayBeforeAutomaticRecommendations() = runBlocking {
        val source = object : SessionAutoplayProvider {
            override suspend fun provideSuggestions(request: AutoplayRequest) = listOf("recommended")
        }
        val engine = QueueEngine(scope = this, autoplayProvider = source)
        engine.toggleShuffle()
        engine.setContext(listOf("album opener", "album middle", "album end"), 0, "Album")
        engine.playNext("manual")
        engine.awaitAutoplay()
        assertEquals(listOf("album opener", "manual", "album middle", "album end", "recommended"),
            engine.snapshot.value.items.map { it.trackKey })
        repeat(4) { assertTrue(engine.skipNext()) }
        assertFalse(engine.skipNext())
    }
}
