package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import kotlin.math.exp

/**
 * Chronological decayed Markov transition model M(u -> v).
 */
class ResonanceTransitionModel(
    events: List<ResonanceEventEntity>,
    nowMs: Long
) {
    private val transitions = HashMap<String, HashMap<String, Float>>()
    private val outgoingTotals = HashMap<String, Float>()

    init {
        val sorted = events.filter { it.reward >= 0f && it.activePlaybackMs >= 5_000L && it.outcome !in setOf(PlaybackOutcome.FAILURE.name, PlaybackOutcome.INTERRUPTED.name, PlaybackOutcome.PAUSED.name) }
            .sortedBy { it.timestampMs }
        for (i in 0 until sorted.lastIndex) {
            val prev = sorted[i]
            val next = sorted[i + 1]
            if (prev.songKey == next.songKey) continue
            // Only treat consecutive plays within 45 minutes or same session as transitions
            val gapMs = next.timestampMs - prev.timestampMs
            if (gapMs > 45L * 60_000L || prev.sessionId != next.sessionId) continue
            val ageDays = ((nowMs - next.timestampMs).coerceAtLeast(0L) / 86_400_000.0).toFloat()
            val weight = exp(-ageDays / 21f) * (1f + (next.reward.coerceAtLeast(0f) * 0.1f))
            val bucket = transitions.getOrPut(prev.songKey) { HashMap() }
            bucket[next.songKey] = (bucket[next.songKey] ?: 0f) + weight
            outgoingTotals[prev.songKey] = (outgoingTotals[prev.songKey] ?: 0f) + weight
        }
    }

    fun hasTransitions(fromKey: String): Boolean = (outgoingTotals[fromKey] ?: 0f) > 0f

    fun probability(fromKey: String, toKey: String): Float {
        val total = outgoingTotals[fromKey] ?: return 0f
        val count = transitions[fromKey]?.get(toKey) ?: return 0f
        // Laplace-smoothed transition likelihood scaled into [0, 1]
        return ((count + 0.05f) / (total + 0.5f)).coerceIn(0f, 1f)
    }
}
