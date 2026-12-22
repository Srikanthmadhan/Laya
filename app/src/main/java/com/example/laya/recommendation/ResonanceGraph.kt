package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Sparse metadata graph. A bounded, time-decayed behavior overlay can be refreshed
 * independently of the library topology.
 */
class ResonanceGraph(
    tracks: List<ResonanceTrack>,
    playlistsByTrack: Map<String, Set<String>>,
    events: List<ResonanceEventEntity>,
    nowMs: Long
) {
    private val metadata = HashMap<String, MutableMap<String, Float>>(tracks.size * 2)
    private var behavior = HashMap<String, MutableMap<String, Float>>()
    private var behaviorEvents: List<ResonanceEventEntity> = emptyList()
    private var behaviorTimeBucket = Long.MIN_VALUE

    init {
        for (track in tracks) {
            val node = "t:${track.songKey}"
            track.artistKeys.distinct().forEach { addEdge(metadata, node, "a:$it", 1.2f) }
            if (track.albumKey.isNotEmpty()) addEdge(metadata, node, "al:${track.albumKey}", 1f)
            if (track.genreKey.isNotEmpty()) addEdge(metadata, node, "g:${track.genreKey}", .8f)
            if (track.languageKey.isNotEmpty()) addEdge(metadata, node, "l:${track.languageKey}", .7f)
            playlistsByTrack[track.songKey].orEmpty().forEach { addEdge(metadata, node, "p:$it", .9f) }
            val preference = (if (track.isLiked) 1.4f else 0f) + (if (track.inPlaylist) .6f else 0f)
            if (preference > 0f) addEdge(metadata, node, USER, preference)
        }
        updateBehavior(events, nowMs)
    }

    @Synchronized
    fun updateBehavior(events: List<ResonanceEventEntity>, nowMs: Long) {
        val timeBucket = nowMs / 3_600_000L
        if (events == behaviorEvents && timeBucket == behaviorTimeBucket) return
        behaviorEvents = events.toList()
        behaviorTimeBucket = timeBucket
        val next = HashMap<String, MutableMap<String, Float>>()
        val usable = events.filter {
            it.timestampMs <= nowMs && it.reward >= 0f && !it.notInterested &&
                it.outcome !in INVALID_OUTCOMES
        }.sortedBy { it.timestampMs }
        var previous: ResonanceEventEntity? = null
        var sessionStart = 0L
        for (event in usable) {
            val track = "t:${event.songKey}"
            val age = (nowMs - event.timestampMs).coerceAtLeast(0L) / 86_400_000f
            val decay = .7f * exp(-age / 30f) + .3f * exp(-age / 365f)
            if (event.reward > 0f) addEdge(next, track, USER, (.15f * event.reward * decay).coerceAtMost(1.5f))
            if (event.activePlaybackMs < 5_000L || event.sessionId.isBlank()) continue
            val prior = previous
            if (prior == null || prior.sessionId != event.sessionId || event.timestampMs - prior.timestampMs > 45 * 60_000L) {
                sessionStart = event.timestampMs
            } else if (prior.songKey != event.songKey) {
                addEdge(next, "t:${prior.songKey}", track, .55f * decay)
            }
            addEdge(next, track, "s:${event.sessionId}:$sessionStart", (.8f + event.reward * .1f) * decay)
            addEdge(next, track, "h:${hourBucket(event.timestampMs)}", .3f * decay)
            previous = event
        }
        behavior = next
    }

    @Synchronized
    fun personalizedProximity(seedKeys: List<String>, nowMs: Long? = null): Map<String, Float> {
        val seeds = seedKeys.takeLast(5)
        var frontier = HashMap<String, Float>()
        seeds.forEachIndexed { index, key -> frontier["t:$key"] = (index + 1f) / seeds.size }
        if (USER in metadata || USER in behavior) frontier[USER] = if (seeds.isEmpty()) 1f else .25f
        if (nowMs != null) frontier["h:${hourBucket(nowMs)}"] = .12f
        val scores = HashMap<String, Float>()
        repeat(3) { iteration ->
            val next = HashMap<String, Float>()
            // Limit the frontier as well as the fanout of popular metadata hubs.
            frontier.entries.sortedByDescending { it.value }.take(256).forEach { (node, score) ->
                val neighbors = metadata[node].orEmpty()
                val learned = behavior[node].orEmpty()
                val degree = neighbors.size + learned.size
                if (degree == 0) return@forEach
                val norm = .65f / sqrt(degree.toFloat())
                propagate(neighbors, score * norm, next)
                propagate(learned, score * norm, next)
            }
            next.forEach { (node, score) ->
                if (node.startsWith("t:")) {
                    val key = node.substring(2)
                    scores[key] = (scores[key] ?: 0f) + score * if (iteration == 2) .5f else 1f
                }
            }
            frontier = next
        }
        val max = scores.values.maxOrNull()?.takeIf { it > 1e-6f } ?: return emptyMap()
        return scores.mapValues { (_, score) -> (score / max).coerceIn(0f, 1f) }
    }

    private fun propagate(edges: Map<String, Float>, weight: Float, target: MutableMap<String, Float>) {
        val step = ((edges.size + 119) / 120).coerceAtLeast(1)
        var index = 0
        edges.forEach { (node, edgeWeight) ->
            if (index++ % step == 0) target[node] = (target[node] ?: 0f) + edgeWeight * weight
        }
    }

    private fun addEdge(graph: MutableMap<String, MutableMap<String, Float>>, first: String, second: String, weight: Float) {
        if (!weight.isFinite() || weight <= 0f) return
        fun add(from: String, to: String) {
            val neighbors = graph.getOrPut(from) { LinkedHashMap() }
            neighbors[to] = ((neighbors[to] ?: 0f) + weight).coerceAtMost(4f)
        }
        add(first, second)
        add(second, first)
    }

    private companion object {
        const val USER = "user:preferences"
        val INVALID_OUTCOMES = setOf(PlaybackOutcome.FAILURE.name, PlaybackOutcome.INTERRUPTED.name, PlaybackOutcome.PAUSED.name)
        fun hourBucket(timestampMs: Long): Int = Instant.ofEpochMilli(timestampMs)
            .atZone(ZoneId.systemDefault()).hour / 6
    }
}
