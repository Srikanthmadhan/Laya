package com.example.laya

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.AutoplayDeckEngine
import com.example.laya.playback.player.AutoplayTrackFeature
import com.example.laya.recommendation.PlaybackOutcome
import com.example.laya.recommendation.ResonanceBandit
import com.example.laya.recommendation.ResonanceFeatureSpace
import com.example.laya.recommendation.ResonanceGraph
import com.example.laya.recommendation.ResonanceRanker
import com.example.laya.recommendation.ResonanceRewardCalculator
import com.example.laya.recommendation.ResonanceTrack
import com.example.laya.recommendation.ResonanceTransitionModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.ln

class ResonanceEvaluationTest {

    @Test
    fun chronologicalEvaluationComparesResonanceAgainstBaselineAndMeasures5kLatency() = runBlocking {
        val now = 1_765_000_000_000L
        val genres = listOf("Melody", "Indie", "Classical", "Rock", "Electronic")
        val languages = listOf("Tamil", "Hindi", "English")
        val catalogue = (0 until 240).map { idx ->
            val cluster = idx % 6
            Song(
                title = "Track $idx",
                artist = "Artist ${cluster}_${idx % 18}",
                album = "Album ${idx % 30}",
                durationMs = 200_000L + (idx % 5) * 15_000L,
                genre = genres[cluster % genres.size],
                year = 2000 + (cluster * 4),
                catalogueLanguage = languages[cluster % languages.size],
                isLiked = cluster in setOf(0, 1) && idx % 4 == 0,
                playCount = if (cluster in setOf(0, 1)) 4 else 0,
                storedKey = "track_$idx",
                isAvailable = true
            )
        }
        val metas = catalogue.map { ResonanceTrack.fromSong(it) }

        // Chronological sequence preferring cluster 0 & 1 (no future leakage)
        val preferred = catalogue.filterIndexed { idx, _ -> (idx % 6) in setOf(0, 1) }
        val timeline = (0 until 90).map { step ->
            val song = preferred[step % preferred.size]
            ResonanceEventEntity(
                songKey = song.stableSongKey,
                source = "OFFLINE",
                transport = "LOCAL",
                sessionId = "eval-session-${step / 6}",
                timestampMs = now - (90 - step) * 120_000L,
                activePlaybackMs = 180_000L,
                totalDurationMs = 200_000L,
                completionRatio = 0.90f,
                outcome = PlaybackOutcome.COMPLETED.name,
                impression = true,
                recommendedOrigin = "AUTOPLAY",
                favourite = song.isLiked,
                playlistAdd = false,
                voluntaryReplay = false,
                notInterested = false,
                reward = if (song.isLiked) 8f else 3f,
                policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                propensity = 0.5f,
                dedupeKey = "eval_$step"
            )
        }

        val train = timeline.take(60)
        val testHeldOut = timeline.drop(60).map { it.songKey }.toSet()
        val seed = metas.first { it.songKey == train.last().songKey }

        val resonanceRecs = ResonanceRanker.rank(
            seed = seed,
            candidates = metas,
            events = train,
            sessionKeys = train.takeLast(5).map { it.songKey },
            excludedKeys = setOf(seed.songKey),
            excludedArtists = emptySet(),
            playlistsByTrack = emptyMap(),
            bandit = ResonanceBandit(),
            discoveryIntensity = 0.20f,
            count = 10,
            random = kotlin.random.Random(42),
            nowMs = now
        ).map { it.song }

        val baselineFeatures = catalogue.map {
            AutoplayTrackFeature(it.stableSongKey, it.artist, it.album, it.genre, it.year, it.isLiked, it.playCount)
        }
        val deck = AutoplayDeckEngine(baselineFeatures, Random(42L))
        val baselineKeys = deck.pickSuggestions(
            seedFeatures = listOf(baselineFeatures.first { it.trackKey == seed.songKey }),
            excludedKeys = setOf(seed.songKey),
            count = 10,
            sessionCoPlayKeys = train.takeLast(5).map { it.songKey }.toSet()
        )
        val byKey = catalogue.associateBy(Song::stableSongKey)
        val baselineRecs = baselineKeys.mapNotNull(byKey::get)

        val resMetrics = metrics(resonanceRecs, testHeldOut)
        val baseMetrics = metrics(baselineRecs, testHeldOut)

        // 5,000-candidate p95 latency benchmark (with precomputed track feature vectors as cached in service)
        val largeCatalog = (0 until 5_000).map { idx ->
            ResonanceTrack.fromSong(
                Song(
                    title = "Bench $idx",
                    artist = "Artist ${idx % 200}",
                    album = "Album ${idx % 400}",
                    durationMs = 210_000L,
                    genre = genres[idx % genres.size],
                    year = 1995 + (idx % 30),
                    catalogueLanguage = languages[idx % languages.size],
                    storedKey = "bench_$idx",
                    isAvailable = true
                )
            )
        }
        val vectors = largeCatalog.associate { it.songKey to ResonanceFeatureSpace.encodeTrack(it) }
        val graph = ResonanceGraph(largeCatalog, emptyMap(), train, now).personalizedProximity(listOf(seed.songKey))
        val transitions = ResonanceTransitionModel(train, now)
        val bandit = ResonanceBandit()
        val latenciesMs = DoubleArray(25)
        for (run in 0 until 25) {
            val t0 = System.nanoTime()
            val out = ResonanceRanker.rank(
                seed = largeCatalog.first(),
                candidates = largeCatalog,
                events = train,
                sessionKeys = listOf(largeCatalog.first().songKey),
                excludedKeys = emptySet(),
                excludedArtists = emptySet(),
                playlistsByTrack = emptyMap(),
                bandit = bandit,
                discoveryIntensity = 0.20f,
                count = 12,
                nowMs = now,
                precomputedVectors = vectors,
                precomputedGraph = graph,
                precomputedTransitions = transitions
            )
            val t1 = System.nanoTime()
            latenciesMs[run] = (t1 - t0) / 1_000_000.0
            assertTrue(out.size == 12)
        }
        val sorted = latenciesMs.sorted()
        val p50 = sorted[sorted.size / 2]
        val p95 = sorted[((sorted.size - 1) * 0.95).toInt()]
        println("EVALUATION resonance=$resMetrics baseline=$baseMetrics bench5k_p50_ms=$p50 bench5k_p95_ms=$p95")

        assertTrue("Resonance Precision@10 (${resMetrics.precisionAt10}) should match or beat baseline (${baseMetrics.precisionAt10})",
            resMetrics.precisionAt10 >= baseMetrics.precisionAt10)
        assertTrue("5k p95 latency ($p95 ms) must stay under 100 ms", p95 < 100.0)
    }

    private data class EvalMetrics(
        val precisionAt10: Double,
        val recallAt10: Double,
        val ndcgAt10: Double,
        val distinctArtists: Int,
        val repeatCount: Int
    )

    private fun metrics(recs: List<Song>, relevant: Set<String>): EvalMetrics {
        val k = recs.size.coerceAtLeast(1)
        val hits = recs.count { it.stableSongKey in relevant }
        val precision = hits.toDouble() / k.toDouble()
        val recall = if (relevant.isEmpty()) 0.0 else hits.toDouble() / relevant.size.toDouble()
        var dcg = 0.0
        var idcg = 0.0
        recs.forEachIndexed { idx, song ->
            val rel = if (song.stableSongKey in relevant) 1.0 else 0.0
            dcg += rel / (ln((idx + 2).toDouble()) / ln(2.0))
            if (idx < relevant.size) idcg += 1.0 / (ln((idx + 2).toDouble()) / ln(2.0))
        }
        val ndcg = if (idcg == 0.0) 0.0 else dcg / idcg
        return EvalMetrics(
            precisionAt10 = precision,
            recallAt10 = recall,
            ndcgAt10 = ndcg,
            distinctArtists = recs.map { it.artist }.distinct().size,
            repeatCount = recs.size - recs.map { it.stableSongKey }.distinct().size
        )
    }
}
