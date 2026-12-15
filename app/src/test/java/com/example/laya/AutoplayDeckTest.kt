package com.example.laya

import com.example.laya.playback.player.AutoplayDeckEngine
import com.example.laya.playback.player.AutoplayTrackFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class AutoplayDeckTest {

    @Test
    fun diversityAndFreshnessPreferEligibleAlternatives() = runBlocking {
        val seed = AutoplayTrackFeature("seed", artist = "Seed artist", album = "Seed album")
        val sameArtist = (1..20).map { seed.copy(trackKey = "similar-$it") }
        val alternative = (1..8).map { AutoplayTrackFeature("different-$it", artist = "Other $it") }
        val engine = AutoplayDeckEngine(sameArtist + alternative, random = Random(42))
        val chosen = engine.pickSuggestions(
            seedFeatures = listOf(seed),
            excludedKeys = setOf("similar-1"),
            count = 8,
            recentRecommendationKeys = setOf("similar-2")
        )
        assertEquals(8, chosen.distinct().size)
        assertTrue(chosen.count { it.startsWith("different-") } >= 4)
        assertFalse("similar-1" in chosen)
        assertFalse("similar-2" in chosen)
    }

    @Test
    fun addingTracksToLibraryKeepsCurrentDeckAndUsesLastUnseenOnWrap() = runBlocking {
        val a = AutoplayTrackFeature("a", isLiked = true)
        val b = AutoplayTrackFeature("b")
        val c = AutoplayTrackFeature("c")
        val engine = AutoplayDeckEngine(listOf(a, b), random = Random(7))
        assertEquals(listOf("a"), engine.pickSuggestions(emptyList(), emptySet(), 1))
        engine.updateLibrary(listOf(a, b, c))
        assertEquals(setOf("b", "c"), engine.pickSuggestions(emptyList(), emptySet(), 2).toSet())
        assertEquals(listOf("b"), engine.pickSuggestions(emptyList(), setOf("a", "c"), 1))
    }

    private fun generateSyntheticLibrary(trackCount: Int): List<AutoplayTrackFeature> {
        val artists = (1..50).map { "Artist_$it" }
        val genres = listOf("Rock", "Pop", "Jazz", "Electronic", "Classical", "Hip-Hop", "R&B", "Metal", "Folk", "Indie")
        val random = Random(42)

        return (1..trackCount).map { i ->
            val artist = artists[i % artists.size]
            val album = "Album_${artist}_${(i % 5)}"
            val genre = genres[i % genres.size]
            val year = 1975 + (i % 50)
            val isLiked = (i % 7 == 0)
            val playCount = (i % 30)

            AutoplayTrackFeature(
                trackKey = "track_$i",
                artist = artist,
                album = album,
                genre = genre,
                year = year,
                isLiked = isLiked,
                playCount = playCount
            )
        }
    }

    @Test
    fun testFiveThousandTrackSimulationNoDuplicatesUntilDeckExhausted() = runBlocking {
        // T3 Simulation: 5,000 tracks picked without replacement
        val library = generateSyntheticLibrary(5000)
        val engine = AutoplayDeckEngine(random = Random(123))
        engine.setLibrary(library)

        assertEquals(5000, engine.getDeckRemainingCount())

        val seed = listOf(
            AutoplayTrackFeature(
                trackKey = "seed_1",
                artist = "Artist_1",
                album = "Album_Artist_1_0",
                genre = "Rock",
                year = 2020
            )
        )

        val pickedAll = mutableSetOf<String>()
        val batchSize = 10
        val totalBatches = 500 // 500 * 10 = 5,000 tracks

        for (b in 1..totalBatches) {
            val batch = engine.pickSuggestions(
                seedFeatures = seed,
                excludedKeys = emptySet(),
                count = batchSize,
                dispatcher = Dispatchers.Unconfined
            )
            assertEquals(batchSize, batch.size)

            // Verify no duplicates across the entire cycle of 5,000 tracks
            for (track in batch) {
                assertFalse("Track $track was picked twice before deck exhausted!", track in pickedAll)
                pickedAll.add(track)
            }
        }

        assertEquals(5000, pickedAll.size)
        assertEquals(0, engine.getDeckRemainingCount())
    }

    @Test
    fun testSimilarityWeightingFavorsSameArtistAndAlbum() = runBlocking {
        val library = listOf(
            AutoplayTrackFeature("cand_same_artist", artist = "Drake", album = "Album A", genre = "Hip-Hop", year = 2020),
            AutoplayTrackFeature("cand_same_album", artist = "Drake", album = "Certified", genre = "Hip-Hop", year = 2021),
            AutoplayTrackFeature("cand_different", artist = "Miles Davis", album = "Kind of Blue", genre = "Jazz", year = 1959),
            AutoplayTrackFeature("cand_different_2", artist = "Bach", album = "Concertos", genre = "Classical", year = 1720)
        )

        val engine = AutoplayDeckEngine()
        engine.setLibrary(library)

        val seed = listOf(
            AutoplayTrackFeature("current_seed", artist = "Drake", album = "Certified", genre = "Hip-Hop", year = 2021)
        )

        // Request 1 similarity pick (count=1 -> discoveryCount=0)
        val picked = engine.pickSuggestions(
            seedFeatures = seed,
            excludedKeys = emptySet(),
            count = 1,
            dispatcher = Dispatchers.Unconfined
        )

        assertEquals(1, picked.size)
        // Certified (same artist + same album + same genre + same year) must score highest
        assertEquals("cand_same_album", picked[0])
    }

    @Test
    fun testQuickSkipPenaltyPenalizesTrack() = runBlocking {
        val library = listOf(
            AutoplayTrackFeature("cand_skipped", artist = "Artist_A", genre = "Pop", year = 2020),
            AutoplayTrackFeature("cand_unskipped", artist = "Artist_A", genre = "Pop", year = 2020)
        )

        val engine = AutoplayDeckEngine()
        engine.setLibrary(library)

        val seed = listOf(
            AutoplayTrackFeature("seed", artist = "Artist_A", genre = "Pop", year = 2020)
        )

        val picked = engine.pickSuggestions(
            seedFeatures = seed,
            excludedKeys = emptySet(),
            count = 1,
            skippedKeys = setOf("cand_skipped"),
            dispatcher = Dispatchers.Unconfined
        )

        assertEquals(1, picked.size)
        assertEquals("cand_unskipped", picked[0])
    }

    @Test
    fun testScoringPerformanceBenchmarkOnFourHundredCandidates() = runBlocking {
        val library = generateSyntheticLibrary(5000)
        val engine = AutoplayDeckEngine()
        engine.setLibrary(library)

        val seed = listOf(
            AutoplayTrackFeature("seed1", artist = "Artist_5", album = "Album_Artist_5_0", genre = "Rock", year = 2018),
            AutoplayTrackFeature("seed2", artist = "Artist_5", album = "Album_Artist_5_1", genre = "Rock", year = 2016)
        )

        val startTime = System.currentTimeMillis()
        val picked = engine.pickSuggestions(
            seedFeatures = seed,
            excludedKeys = emptySet(),
            count = 10,
            dispatcher = Dispatchers.Default
        )
        val duration = System.currentTimeMillis() - startTime

        assertEquals(10, picked.size)
        assertTrue("Scoring 400 sampled tracks took ${duration}ms, expected < 100ms", duration < 100)
    }
}
