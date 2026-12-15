package com.example.laya

import com.example.laya.data.remote.OnlineTrackTraits
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.data.repository.OnlineListening
import com.example.laya.data.repository.rankOnlineCandidates
import com.example.laya.data.repository.relevanceToQuery
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.QueueDiffListener
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.RepeatMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineDiscoveryTest {
    private fun song(id: String, artist: String = "Lead artist", album: String = "Soundtrack") =
        Song(title = id, artist = artist, album = album, isOnline = true, storedKey = "jiosaavn:$id")

    @Test
    fun rankFiltersHiddenRecentUnrelatedAndDuplicateTracks() {
        val seed = song("Seed")
        val recent = song("Recent")
        val hidden = song("Hidden")
        val good = song("Favourite")
        val unrelated = song("Unrelated", artist = "Other artist", album = "Different album")
        val library = OnlineLibrary(
            recentTracks = listOf(recent.stableSongKey),
            hidden = setOf(hidden.stableSongKey),
            favourites = listOf(good.stableSongKey),
            listening = listOf(OnlineListening("2026-12-07", good.stableSongKey, plays = 4, completions = 3))
        )
        val candidates = listOf(unrelated, good, good, recent, hidden, seed, song("Other"), song("Third"))
        val ranked = rankOnlineCandidates(seed, candidates, library, emptySet(), 10)
        assertEquals(good, ranked.first())
        assertEquals(2, ranked.size)
        assertFalse(ranked.any { it.stableSongKey in setOf(recent.stableSongKey, hidden.stableSongKey, unrelated.stableSongKey) })
    }

    @Test
    fun languageAndRecordingOverridesPersonalAffinity() {
        val seed = song("Anchor").copy(durationMs = 214_000)
        val duplicate = song("Reissue").copy(title = "Anchor (2018 Remastered)", durationMs = 215_000)
        val wrongLanguage = song("Favourite in another language")
        val unavailable = song("Out of catalogue").copy(isAvailable = false)
        val related = song("Related", "Different singer", "Different album")
        val sessionOnly = song("Drift", "Different singer", "Different album")
        val library = OnlineLibrary(favourites = listOf(wrongLanguage.stableSongKey))
        val ranked = rankOnlineCandidates(
            seed, listOf(duplicate, wrongLanguage, unavailable, related, sessionOnly),
            library, emptySet(), 12, OnlineTrackTraits(language = "Tamil"),
            traits = { OnlineTrackTraits(language = if (it == wrongLanguage) "Hindi" else "Tamil") },
            relatedKeys = setOf(related.stableSongKey), session = listOf(sessionOnly)
        )
        assertEquals(listOf(related), ranked)
    }

    @Test
    fun searchPrefersExactTitleAndFindsMultipleFieldsAndUnicode() {
        val track = song("Vaseegara", artist = "Bombay Jayashri", album = "Minnale")
        assertTrue(relevanceToQuery(track, "VASEEGARA") > relevanceToQuery(track, "vaseeg"))
        assertTrue(relevanceToQuery(track, "Bombay Minnale") > 0)
        assertTrue(relevanceToQuery(song("வசீகரா"), "வசீ") > 0)
        assertEquals(0, relevanceToQuery(track, "completely different"))
    }

    @Test
    fun onlineAutoplayHonoursManualPriorityRepeatAndSource() = runBlocking {
        val engine = QueueEngine(
            scope = this, onlineAutoplay = true, diffListener = object : QueueDiffListener {},
            autoplayProvider = AutoplayProvider { _, _, _ -> listOf("local-key", "jiosaavn:suggested", "jiosaavn:suggested") }
        )
        engine.setAutoplayEnabled(true)
        engine.setContext(listOf("jiosaavn:seed", "jiosaavn:queued"), 0, "Online")
        withTimeout(3000) { engine.awaitAutoplay() }
        engine.playNext("jiosaavn:manual")
        assertEquals(listOf("jiosaavn:seed", "jiosaavn:manual", "jiosaavn:queued", "jiosaavn:suggested"),
            engine.snapshot.value.items.map { it.trackKey })
        assertEquals(RepeatMode.ALL, engine.cycleRepeat())
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
        assertEquals(RepeatMode.ONE, engine.cycleRepeat())
        assertTrue(engine.snapshot.value.autoplayQueue.isEmpty())
        engine.setAutoplayEnabled(false)
    }

    @Test
    fun replacingAnOnlineSeedCancelsTheOldRecommendationRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val engine = QueueEngine(
            scope = this, onlineAutoplay = true, diffListener = object : QueueDiffListener {},
            autoplayProvider = AutoplayProvider { seed, _, _ ->
                if (seed.endsWith("old")) {
                    started.complete(Unit)
                    kotlinx.coroutines.awaitCancellation()
                }
                listOf("jiosaavn:suggested-new")
            }
        )
        engine.setAutoplayEnabled(true)
        engine.setSingleTrack("jiosaavn:old")
        withTimeout(3000) { started.await() }
        engine.setSingleTrack("jiosaavn:new")
        withTimeout(3000) { engine.awaitAutoplay() }
        assertEquals(listOf("jiosaavn:new", "jiosaavn:suggested-new"), engine.snapshot.value.items.map { it.trackKey })
    }
}
