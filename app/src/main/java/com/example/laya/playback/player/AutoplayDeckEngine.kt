package com.example.laya.playback.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

data class AutoplayTrackFeature(
    val trackKey: String,
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val year: Int = 0,
    val isLiked: Boolean = false,
    val playCount: Int = 0
)

data class AutoplayWeights(
    val artist: Float = 3f,
    val album: Float = 2f,
    val genre: Float = 1.5f,
    val year: Float = 1f,
    val favorite: Float = 1.5f,
    val familiarity: Float = 0.5f,
    val recentSession: Float = 1.5f,
    val skipped: Float = 2f,
    val discoveryFraction: Float = 0.3f
)

/** Picks from the current library without replacement, then begins a new deck cycle. */
class AutoplayDeckEngine(
    allFeatures: List<AutoplayTrackFeature> = emptyList(),
    private val random: Random = Random(),
    private val weights: AutoplayWeights = AutoplayWeights()
) {
    private var featuresByKey = allFeatures.associateBy { it.trackKey }
    private val unplayedDeck = LinkedHashSet(featuresByKey.keys.shuffled(random))

    fun setLibrary(features: List<AutoplayTrackFeature>) {
        featuresByKey = features.associateBy { it.trackKey }
        resetDeck()
    }

    fun updateLibrary(features: List<AutoplayTrackFeature>) {
        val updated = features.associateBy { it.trackKey }
        unplayedDeck.retainAll(updated.keys)
        unplayedDeck.addAll((updated.keys - featuresByKey.keys).shuffled(random))
        featuresByKey = updated
    }

    fun resetDeck() {
        unplayedDeck.clear()
        unplayedDeck.addAll(featuresByKey.keys.shuffled(random))
    }

    fun getDeckRemainingCount(): Int = unplayedDeck.size

    suspend fun pickSuggestions(
        seedFeatures: List<AutoplayTrackFeature>,
        excludedKeys: Set<String>,
        count: Int,
        skippedKeys: Set<String> = emptySet(),
        sessionCoPlayKeys: Set<String> = emptySet(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        recentRecommendationKeys: Set<String> = emptySet()
    ): List<String> = withContext(dispatcher) {
        if (featuresByKey.isEmpty() || count <= 0) return@withContext emptyList()

        val picked = mutableListOf<String>()
        val artistCounts = mutableMapOf<String, Int>()
        val albumCounts = mutableMapOf<String, Int>()
        val discoveryCount = if (count >= 3) {
            (count * weights.discoveryFraction.coerceIn(0f, 1f)).roundToInt()
        } else {
            0
        }

        // The second pass can reuse the prior cycle after using the remaining unseen tracks.
        repeat(2) { cycle ->
            if (picked.size >= count) return@withContext picked
            if (cycle == 1) resetDeck()
            val excluded = excludedKeys + picked
            val available = unplayedDeck.asSequence().filterNot(excluded::contains).toList()
            val sample = available.filterNot(recentRecommendationKeys::contains).take(400).toMutableList()
            if (sample.size < 400) {
                sample += available.asSequence().filter(recentRecommendationKeys::contains)
                    .take(400 - sample.size).toList()
            }

            val ranked = sample.map { key ->
                val candidate = featuresByKey.getValue(key)
                Candidate(
                    candidate,
                    affinity(candidate, seedFeatures, skippedKeys, sessionCoPlayKeys) + random.nextFloat() * 0.1f,
                    random.nextFloat() - ln(1f + candidate.playCount.coerceAtLeast(0)) * 0.25f
                )
            }.toMutableList()
            while (ranked.isNotEmpty() && picked.size < count) {
                val discovery = picked.size >= count - discoveryCount
                val best = ranked.maxBy { candidate ->
                    val track = candidate.track
                    val artistPenalty = (artistCounts[candidate.artistKey] ?: 0) * 2.5f
                    val albumPenalty = (albumCounts[candidate.albumKey] ?: 0) * 1.1f
                    val recency = if (track.trackKey in recentRecommendationKeys) 10f else 0f
                    val base = if (discovery) candidate.discoveryScore else candidate.affinityScore
                    base - artistPenalty - albumPenalty - recency
                }
                ranked.remove(best)
                val track = best.track
                picked += track.trackKey
                unplayedDeck.remove(track.trackKey)
                if (best.artistKey.isNotBlank()) artistCounts.merge(best.artistKey, 1, Int::plus)
                if (best.albumKey.isNotBlank()) albumCounts.merge(best.albumKey, 1, Int::plus)
            }
        }
        picked
    }

    private fun affinity(
        candidate: AutoplayTrackFeature,
        seeds: List<AutoplayTrackFeature>,
        skippedKeys: Set<String>,
        sessionCoPlayKeys: Set<String>
    ): Float {
        var similarity = 0f
        var totalWeight = 0f
        for ((index, seed) in seeds.withIndex()) {
            val seedWeight = 1f / (index + 1)
            var score = 0f
            if (matches(candidate.artist, seed.artist)) score += weights.artist
            if (matches(candidate.album, seed.album)) score += weights.album
            if (matches(candidate.genre, seed.genre)) score += weights.genre
            if (candidate.year > 0 && seed.year > 0) {
                score += weights.year * (1f - abs(candidate.year - seed.year) / 6f).coerceAtLeast(0f)
            }
            similarity += score * seedWeight
            totalWeight += seedWeight
        }
        var score = if (totalWeight > 0f) similarity / totalWeight else 0f
        if (candidate.isLiked) score += weights.favorite
        score += weights.familiarity * ln(1f + candidate.playCount.coerceIn(0, 50))
        if (candidate.trackKey in sessionCoPlayKeys) score += weights.recentSession
        if (candidate.trackKey in skippedKeys) score -= weights.skipped
        return score
    }

    private fun matches(first: String, second: String): Boolean =
        first.isNotBlank() && !first.equals("Unknown", ignoreCase = true) && first.equals(second, ignoreCase = true)

    private data class Candidate(
        val track: AutoplayTrackFeature,
        val affinityScore: Float,
        val discoveryScore: Float
    ) {
        val artistKey = track.artist.trim().lowercase()
        val albumKey = track.album.trim().lowercase()
    }
}
