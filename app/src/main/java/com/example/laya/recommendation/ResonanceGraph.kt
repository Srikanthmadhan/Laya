package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Weighted heterogeneous graph across tracks, credited artists, albums, genres,
 * playlists and co-listening sessions. Uses bounded 2-hop personalized propagation
 * with time-decayed edges and degree normalization.
 */
class ResonanceGraph(
    tracks: List<ResonanceTrack>,
    playlistsByTrack: Map<String, Set<String>>,
    events: List<ResonanceEventEntity>,
    nowMs: Long
) {
    private val adj = HashMap<String, MutableList<Pair<String, Float>>>(tracks.size * 2)

    init {
        for (track in tracks) {
            val tNode = "t:${track.songKey}"
            for (artist in track.artistKeys) addBiEdge(tNode, "a:$artist", 1.2f)
            if (track.albumKey.isNotEmpty()) addBiEdge(tNode, "al:${track.albumKey}", 1.0f)
            if (track.genreKey.isNotEmpty()) addBiEdge(tNode, "g:${track.genreKey}", 0.8f)
            if (track.languageKey.isNotEmpty()) addBiEdge(tNode, "l:${track.languageKey}", 0.7f)
            for (pl in playlistsByTrack[track.songKey].orEmpty()) {
                addBiEdge(tNode, "p:$pl", 0.9f)
            }
        }
        // Co-listening session edges with exponential decay
        val bySession = events.filter { it.reward >= 0f && it.activePlaybackMs >= 5_000L && it.outcome !in setOf(PlaybackOutcome.FAILURE.name, PlaybackOutcome.INTERRUPTED.name, PlaybackOutcome.PAUSED.name) && it.sessionId.isNotBlank() }.groupBy { it.sessionId }
        for ((sessionId, sessionEvents) in bySession) {
            val sNode = "s:$sessionId"
            for (ev in sessionEvents) {
                val ageDays = ((nowMs - ev.timestampMs).coerceAtLeast(0L) / 86_400_000.0).toFloat()
                val weight = (0.8f + (ev.reward.coerceAtLeast(0f) * 0.1f)) * exp(-ageDays / 30f)
                addBiEdge("t:${ev.songKey}", sNode, weight)
            }
        }
    }

    private fun addBiEdge(a: String, b: String, weight: Float) {
        adj.getOrPut(a) { ArrayList(4) }.add(b to weight)
        adj.getOrPut(b) { ArrayList(4) }.add(a to weight)
    }

    fun personalizedProximity(seedKeys: List<String>): Map<String, Float> {
        if (seedKeys.isEmpty()) return emptyMap()
        val hop1 = HashMap<String, Float>()
        for ((idx, key) in seedKeys.takeLast(5).withIndex()) {
            val seedWeight = (idx + 1).toFloat() / seedKeys.takeLast(5).size.toFloat()
            val tNode = "t:$key"
            val neighbors = adj[tNode] ?: continue
            val norm = 1f / sqrt(neighbors.size.toFloat().coerceAtLeast(1f))
            for ((nbr, w) in neighbors) {
                hop1[nbr] = (hop1[nbr] ?: 0f) + seedWeight * w * norm
            }
        }
        if (hop1.isEmpty()) return emptyMap()

        val trackScores = HashMap<String, Float>()
        for ((midNode, midScore) in hop1) {
            val neighbors = adj[midNode] ?: continue
            // Cap hub fanout to keep propagation bounded and fast on large libraries
            val cap = 120
            val step = if (neighbors.size > cap) neighbors.size / cap else 1
            val norm = 0.65f / sqrt(neighbors.size.toFloat().coerceAtLeast(1f))
            var i = 0
            while (i < neighbors.size) {
                val (target, w) = neighbors[i]
                if (target.startsWith("t:")) {
                    val key = target.substring(2)
                    trackScores[key] = (trackScores[key] ?: 0f) + midScore * w * norm
                }
                i += step
            }
        }
        val maxScore = trackScores.values.maxOrNull() ?: return emptyMap()
        if (maxScore <= 1e-6f) return emptyMap()
        for ((k, v) in trackScores) {
            trackScores[k] = (v / maxScore).coerceIn(0f, 1f)
        }
        return trackScores
    }
}
