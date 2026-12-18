package com.example.laya

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.domain.model.Song
import com.example.laya.recommendation.PlaybackOutcome
import com.example.laya.recommendation.ResonanceBandit
import com.example.laya.recommendation.ResonanceFeatureSpace
import com.example.laya.recommendation.ResonanceGraph
import com.example.laya.recommendation.ResonanceRanker
import com.example.laya.recommendation.ResonanceRewardCalculator
import com.example.laya.recommendation.ResonanceTrack
import com.example.laya.recommendation.ResonanceTransitionModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResonanceEngineTest {

    @Test
    fun rewardCalculatorMatchesSpecAndIgnoresFailuresAndInterruptions() {
        assertEquals(5f, ResonanceRewardCalculator.computeReward(0L, 180_000L, PlaybackOutcome.EXPLICIT_FEEDBACK, favourite = true), 0.001f)
        assertEquals(4f, ResonanceRewardCalculator.computeReward(0L, 180_000L, PlaybackOutcome.EXPLICIT_FEEDBACK, playlistAdd = true), 0.001f)
        assertEquals(3f, ResonanceRewardCalculator.computeReward(160_000L, 180_000L, PlaybackOutcome.COMPLETED), 0.001f)
        assertEquals(2f, ResonanceRewardCalculator.computeReward(140_000L, 180_000L, PlaybackOutcome.PARTIAL_75), 0.001f)
        assertEquals(1f, ResonanceRewardCalculator.computeReward(100_000L, 180_000L, PlaybackOutcome.PARTIAL_50), 0.001f)
        assertEquals(-3f, ResonanceRewardCalculator.computeReward(4_000L, 180_000L, PlaybackOutcome.EARLY_SKIP, priorRecentSkips = 0), 0.001f)
        assertEquals(-4f, ResonanceRewardCalculator.computeReward(4_000L, 180_000L, PlaybackOutcome.EARLY_SKIP, priorRecentSkips = 1), 0.001f)
        assertEquals(-6f, ResonanceRewardCalculator.computeReward(0L, 180_000L, PlaybackOutcome.EXPLICIT_FEEDBACK, notInterested = true), 0.001f)

        // Network/decoder errors and interruptions must never produce negative taste penalties
        assertEquals(0f, ResonanceRewardCalculator.computeReward(2_000L, 180_000L, PlaybackOutcome.FAILURE, notInterested = false), 0.001f)
        assertEquals(0f, ResonanceRewardCalculator.computeReward(2_000L, 180_000L, PlaybackOutcome.INTERRUPTED), 0.001f)
    }

    @Test
    fun banditUpdatesWithShermanMorrisonAndPersistsState() {
        val bandit = ResonanceBandit()
        val ctx = FloatArray(ResonanceBandit.DIM) { if (it == 0 || it == 1) 1f else 0f }
        val (beforeMean, beforeStd) = bandit.scoreComponents(ctx)
        assertEquals(0f, beforeMean, 0.001f)

        repeat(4) { bandit.update(ctx, 3f) }
        val (afterMean, afterStd) = bandit.scoreComponents(ctx)
        assertTrue(afterMean > beforeMean)
        assertTrue(afterStd < beforeStd)

        // Clamping: zero exploration when intensity is 0 or base relevance below gate
        assertEquals(0f, bandit.explorationBonus(ctx, discoveryIntensity = 0f, baseRelevance = 0.8f), 0.001f)
        assertEquals(0f, bandit.explorationBonus(ctx, discoveryIntensity = 0.2f, baseRelevance = 0.05f), 0.001f)

        val restored = ResonanceBandit.fromSerialized(bandit.serializeInvA(), bandit.serializeB(), bandit.updatesCount)
        assertEquals(bandit.updatesCount, restored.updatesCount)
        val (restoredMean, restoredStd) = restored.scoreComponents(ctx)
        assertEquals(afterMean, restoredMean, 1e-4f)
        assertEquals(afterStd, restoredStd, 1e-4f)
    }

    @Test
    fun coldStartAndTasteAdaptationRankRelevantTracksAndRespectDiversity() {
        val now = 1_765_000_000_000L
        val seed = sampleSong("s0", "Vaseegara", "Bombay Jayashri", "Minnalae", "Melody", "Tamil", 2001)
        val candidates = listOf(
            sampleSong("s1", "Ondra Renda", "Bombay Jayashri", "Kaakha Kaakha", "Melody", "Tamil", 2003),
            sampleSong("s2", "Zara Zara", "Bombay Jayashri", "RHTDM", "Melody", "Hindi", 2001),
            sampleSong("s3", "Venmathiye", "Tippu", "Minnalae", "Melody", "Tamil", 2001),
            sampleSong("s4", "Snehithane", "Sadhana Sargam", "Alaipayuthey", "Melody", "Tamil", 2000),
            sampleSong("s5", "Heavy Metal", "Noise Band", "Loud", "Metal", "English", 2020),
            sampleSong("s6", "Ondra Renda (Live)", "Bombay Jayashri", "Kaakha Kaakha", "Melody", "Tamil", 2003, durationMs = 240_000L)
        ).map { ResonanceTrack.fromSong(it) }

        val seedMeta = ResonanceTrack.fromSong(seed)
        val coldStart = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = candidates,
            events = emptyList(),
            sessionKeys = emptyList(),
            excludedKeys = emptySet(),
            excludedArtists = emptySet(),
            playlistsByTrack = emptyMap(),
            bandit = ResonanceBandit(),
            discoveryIntensity = 0.2f,
            count = 5,
            nowMs = now
        )
        assertTrue(coldStart.isNotEmpty())
        // Language filter excludes s2 (Hindi) and s5 (English) when Tamil seed language is known
        assertTrue(coldStart.none { it.song.stableSongKey == "s5" })
        assertTrue(coldStart.first().breakdown.reasons.isNotEmpty())

        // Taste adaptation + Not interested suppression
        val events = listOf(
            event("s4", reward = 5f, favourite = true, ts = now - 60_000L),
            event("s1", reward = -6f, notInterested = true, ts = now - 30_000L)
        )
        val adapted = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = candidates,
            events = events,
            sessionKeys = listOf("s0"),
            excludedKeys = emptySet(),
            excludedArtists = emptySet(),
            playlistsByTrack = mapOf("s4" to setOf("favs")),
            bandit = ResonanceBandit(),
            discoveryIntensity = 0.2f,
            count = 5,
            nowMs = now
        )
        assertTrue(adapted.none { it.song.stableSongKey == "s1" })
        assertTrue(adapted.any { it.song.stableSongKey == "s4" })
    }

    @Test
    fun graphAndTransitionModelsCaptureCoListeningAndChronology() {
        val now = 1_765_000_000_000L
        val tracks = (1..6).map { i ->
            ResonanceTrack.fromSong(
                sampleSong("t$i", "Track $i", if (i <= 3) "Artist A" else "Artist B", "Alb$i", "Pop", "Tamil", 2020)
            )
        }
        val events = listOf(
            event("t1", reward = 3f, session = "sess1", ts = now - 120_000L),
            event("t4", reward = 3f, session = "sess1", ts = now - 60_000L)
        )
        val graph = ResonanceGraph(tracks, mapOf("t1" to setOf("p1"), "t5" to setOf("p1")), events, now)
        val prox = graph.personalizedProximity(listOf("t1"))
        assertTrue((prox["t4"] ?: 0f) > 0f)
        assertTrue((prox["t5"] ?: 0f) > 0f)

        val markov = ResonanceTransitionModel(events, now)
        assertTrue(markov.hasTransitions("t1"))
        assertTrue(markov.probability("t1", "t4") > markov.probability("t1", "t6"))

        val v1 = ResonanceFeatureSpace.encodeTrack(tracks.first())
        assertEquals(ResonanceFeatureSpace.DIMENSION, v1.size)
        assertNotNull(ResonanceFeatureSpace.buildUserTasteVector(events, tracks.associate { it.songKey to ResonanceFeatureSpace.encodeTrack(it) }, now))
    }

    @Test
    fun controlledMultilingualRecommendationsExcludeUnwantedAndFailedFeedback() {
        val now = 1_765_000_000_000L
        val tracks = listOf("Tamil", "Hindi", "English").flatMap { language ->
            (0..24).map { i -> ResonanceTrack.fromSong(sampleSong("$language-$i", "$language song $i",
                "$language artist $i", "$language album $i", "Pop", language, 2020)) }
        }
        val vectors = tracks.associate { it.songKey to ResonanceFeatureSpace.encodeTrack(it) }
        val failure = event("Tamil-1", 0f, ts = now).copy(outcome = PlaybackOutcome.FAILURE.name)
        assertNull(ResonanceFeatureSpace.buildUserTasteVector(listOf(failure), vectors, now))
        val positive = listOf(event("Tamil-2", 5f, ts = now), event("Hindi-2", 3f, ts = now), event("English-2", 3f, ts = now))
        val negative = event("Tamil-3", -6f, notInterested = true, ts = now)
        for (language in listOf("Tamil", "English")) {
            val seed = tracks.first { it.songKey == "$language-0" }
            for (history in listOf(emptyList(), positive.take(1), positive + negative + failure)) {
                val recs = ResonanceRanker.rank(seed, tracks, history, listOf(seed.songKey),
                    setOf("$language-2"), emptySet(), emptyMap(), ResonanceBandit(), 0.2f, 20, now)
                assertEquals(20, recs.size)
                assertTrue(recs.all { it.song.catalogueLanguage == language })
                assertEquals(20, recs.map { it.song.stableSongKey }.distinct().size)
                assertTrue(recs.none { it.song.stableSongKey == "$language-2" })
                if (history.contains(negative)) assertTrue(recs.none { it.song.stableSongKey == "Tamil-3" })
            }
        }
    }

    private fun sampleSong(
        key: String,
        title: String,
        artist: String,
        album: String,
        genre: String,
        language: String,
        year: Int,
        durationMs: Long = 240_000L
    ) = Song(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        genre = genre,
        year = year,
        catalogueLanguage = language,
        storedKey = key,
        isAvailable = true
    )

    private fun event(
        songKey: String,
        reward: Float,
        session: String = "s",
        favourite: Boolean = false,
        notInterested: Boolean = false,
        ts: Long
    ) = ResonanceEventEntity(
        songKey = songKey,
        source = "OFFLINE",
        transport = "LOCAL",
        sessionId = session,
        timestampMs = ts,
        activePlaybackMs = 120_000L,
        totalDurationMs = 180_000L,
        completionRatio = 0.67f,
        outcome = if (notInterested) PlaybackOutcome.EXPLICIT_FEEDBACK.name else PlaybackOutcome.COMPLETED.name,
        impression = true,
        recommendedOrigin = "AUTOPLAY",
        favourite = favourite,
        playlistAdd = false,
        voluntaryReplay = false,
        notInterested = notInterested,
        reward = reward,
        policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
        propensity = 0.5f,
        dedupeKey = "$songKey:$ts"
    )
}
