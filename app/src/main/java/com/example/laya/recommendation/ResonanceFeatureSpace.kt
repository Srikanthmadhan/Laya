package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.playback.player.catalogText
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

object ResonanceFeatureSpace {
    const val DIMENSION = 128
    private const val HASH_SLOTS = 112

    fun encodeTrack(track: ResonanceTrack): FloatArray {
        val vec = FloatArray(DIMENSION)
        for (artist in track.artistKeys) {
            addHashed(vec, "artist:$artist", 2.2f)
        }
        if (track.albumKey.isNotEmpty()) {
            addHashed(vec, "album:${track.albumKey}", 1.4f)
        }
        if (track.genreKey.isNotEmpty()) {
            addHashed(vec, "genre:${track.genreKey}", 1.6f)
        }
        if (track.languageKey.isNotEmpty()) {
            addHashed(vec, "lang:${track.languageKey}", 1.8f)
        }
        if (track.year in 1900..2100) {
            val era = (track.year / 5) * 5
            addHashed(vec, "era:$era", 1.0f)
            val normYear = ((track.year - 1950).coerceIn(0, 80) / 80.0 * Math.PI).toFloat()
            vec[112] = cos(normYear) * 0.6f
            vec[113] = sin(normYear) * 0.6f
        }
        val titleTokens = catalogText(track.song.title).split(' ')
            .filter { it.length >= 3 && it !in STOP_TOKENS }
            .take(5)
        for (token in titleTokens) {
            addHashed(vec, "tok:$token", 0.55f)
        }

        // Behaviour & structural metadata dims (only when actually present)
        if (track.durationMs > 0L) {
            val mins = (track.durationMs / 60_000f).coerceIn(0f, 12f) / 12f
            vec[114] = mins * 0.5f
            vec[115] = if (track.durationMs >= 240_000L) 0.35f else 0.15f
        }
        if (track.playCount > 0) {
            vec[116] = (ln(1f + track.playCount.coerceAtMost(100)) / ln(101f)) * 0.7f
        }
        if (track.isLiked) vec[117] = 0.8f
        if (track.inPlaylist) vec[118] = 0.65f
        vec[119] = if (track.isOnline) 0.25f else -0.25f

        return normalize(vec)
    }

    fun buildUserTasteVector(
        events: List<ResonanceEventEntity>,
        trackVectors: Map<String, FloatArray>,
        nowMs: Long,
        historicalWeights: Map<String, Float> = emptyMap()
    ): FloatArray? {
        val acc = FloatArray(DIMENSION)
        val perTrackWeight = HashMap(historicalWeights.mapValues { it.value.coerceIn(-10f, 12f) })
        for (event in events) {
            if (event.outcome in setOf(PlaybackOutcome.FAILURE.name, PlaybackOutcome.INTERRUPTED.name, PlaybackOutcome.PAUSED.name)) continue
            val ageDays = ((nowMs - event.timestampMs).coerceAtLeast(0L) / 86_400_000.0).toFloat()
            val decay = .50f * exp(-ageDays / 7f) + .30f * exp(-ageDays / 90f) +
                .20f * exp(-ageDays / 730f)
            val signal = event.reward + (event.activePlaybackMs / 60_000f).coerceAtMost(3f) * 0.4f
            if (signal == 0f) continue
            val w = signal * decay
            perTrackWeight[event.songKey] = ((perTrackWeight[event.songKey] ?: 0f) + w).coerceIn(-10f, 12f)
        }
        var hasPositiveMass = false
        for ((key, weight) in perTrackWeight) {
            val tv = trackVectors[key] ?: continue
            if (weight > 0f) hasPositiveMass = true
            for (i in 0 until DIMENSION) {
                acc[i] += tv[i] * weight
            }
        }
        if (!hasPositiveMass) return null
        val norm = l2Norm(acc)
        return if (norm > 1e-5f) scale(acc, 1f / norm) else null
    }

    fun buildSessionVector(
        sessionKeys: List<String>,
        trackVectors: Map<String, FloatArray>
    ): FloatArray? {
        if (sessionKeys.isEmpty()) return null
        val acc = FloatArray(DIMENSION)
        var count = 0
        val recent = sessionKeys.takeLast(8)
        for ((idx, key) in recent.withIndex()) {
            val tv = trackVectors[key] ?: continue
            val recencyWeight = (idx + 1).toFloat() / recent.size.toFloat()
            for (i in 0 until DIMENSION) {
                acc[i] += tv[i] * recencyWeight
            }
            count++
        }
        if (count == 0) return null
        val norm = l2Norm(acc)
        return if (norm > 1e-5f) scale(acc, 1f / norm) else null
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in 0 until DIMENSION) sum += a[i] * b[i]
        return sum.coerceIn(-1f, 1f)
    }

    private fun addHashed(vec: FloatArray, feature: String, weight: Float) {
        val h = fnv1a32(feature)
        val bucket = ((h ushr 1) % HASH_SLOTS).coerceIn(0, HASH_SLOTS - 1)
        val sign = if ((h and 1) == 0) 1f else -1f
        vec[bucket] += sign * weight
    }

    private fun fnv1a32(text: String): Int {
        var hash = -0x7ee3623b // 0x811c9dc5
        for (i in text.indices) {
            hash = hash xor text[i].code
            hash *= 0x01000193
        }
        return hash
    }

    private fun normalize(vec: FloatArray): FloatArray {
        val norm = l2Norm(vec)
        if (norm <= 1e-6f) return vec
        return scale(vec, 1f / norm)
    }

    private fun scale(vec: FloatArray, factor: Float): FloatArray =
        FloatArray(DIMENSION) { vec[it] * factor }

    private fun l2Norm(vec: FloatArray): Float {
        var sum = 0f
        for (v in vec) sum += v * v
        return sqrt(sum)
    }

    private val STOP_TOKENS = setOf(
        "the", "and", "from", "with", "feat", "version", "remix", "live", "mix", "song", "audio"
    )
}
