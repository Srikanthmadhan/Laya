package com.example.laya

import com.example.laya.domain.model.Song
import com.example.laya.recommendation.RecommendationExposure
import com.example.laya.recommendation.RecommendationObjective
import com.example.laya.recommendation.ResonanceBandit
import com.example.laya.recommendation.ResonanceRanker
import com.example.laya.recommendation.ResonanceTrack
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class AdaptiveResonanceTest {
    private val now = 1_765_000_000_000L
    private fun track(index: Int, plays: Int = 0, artist: String = "Artist ${index % 12}") =
        ResonanceTrack.fromSong(Song(title = "Song $index", artist = artist, album = "Album ${index % 24}",
            genre = "Melody", catalogueLanguage = "Tamil", durationMs = 200_000L + index * 100L,
            playCount = plays, storedKey = "track-$index"))

    @Test
    fun seededRequestsVaryWithoutRepeatingRecordingsAndRespectRejections() {
        val seed = track(0)
        val pool = (1..80).map { track(it, if (it <= 30) 4 else 0) }
        val duplicate = ResonanceTrack.fromSong(pool.first().song.copy(storedKey = "download-alias", isOnline = true))
        val exposures = mutableMapOf<String, RecommendationExposure>()
        val results = (1..8).map { run ->
            val ranked = ResonanceRanker.rank(seed, pool + duplicate, emptyList(), listOf(seed.songKey),
                setOf("track-1"), setOf("artist 3"), emptyMap(), ResonanceBandit(), .2f, 12, now,
                exposures = exposures, random = Random(run))
            assertEquals(12, ranked.size)
            assertEquals(12, ranked.map { it.song.stableSongKey }.distinct().size)
            assertTrue(ranked.none { it.song.stableSongKey in setOf("track-1", "download-alias") })
            assertTrue(ranked.none { it.song.artist == "Artist 3" })
            assertTrue(ranked.any { it.song.playCount == 0 })
            assertTrue(ranked.groupingBy { it.song.artist }.eachCount().values.max() <= 2)
            assertTrue(ranked.all { it.breakdown.propensity > 0f && it.breakdown.propensity <= 1f })
            ranked.forEach { rec ->
                val key = rec.song.stableSongKey
                exposures[key] = RecommendationExposure((exposures[key]?.count ?: 0) + 1, now)
            }
            ranked.map { it.song.stableSongKey }
        }
        assertTrue(results.distinct().size > 1)
        val coverage = results.flatten().distinct().size
        val repeatRate = 1f - coverage / results.flatten().size.toFloat()
        println("ADAPTIVE coverage=$coverage repeatRate=$repeatRate requests=${results.size}")
        assertTrue(coverage > 24)
    }

    @Test
    fun rediscoverUsesObservedHistoryWhileDiscoveryReturnsRelevantUnheardTracks() {
        val seed = track(0)
        val candidates = (1..30).map { track(it, if (it <= 10) 4 else 0) }
        val weights = mapOf("track-5" to 9f, "track-7" to 6f)
        val rediscover = ResonanceRanker.rank(seed, candidates, emptyList(), emptyList(), emptySet(), emptySet(),
            emptyMap(), ResonanceBandit(), .2f, 10, now, objective = RecommendationObjective.REDISCOVER,
            historicalWeights = weights, random = Random(5))
        assertTrue(rediscover.isNotEmpty())
        assertTrue(rediscover.all { it.song.playCount > 0 || it.song.stableSongKey in weights })
        val discovery = ResonanceRanker.rank(seed, candidates, emptyList(), emptyList(), emptySet(), emptySet(),
            emptyMap(), ResonanceBandit(), .4f, 10, now, objective = RecommendationObjective.DISCOVER,
            historicalWeights = weights, random = Random(5))
        assertTrue(discovery.count { it.song.playCount == 0 } >= 5)
    }
}
