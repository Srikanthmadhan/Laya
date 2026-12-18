package com.example.laya.recommendation

import kotlin.math.sqrt

/**
 * Contextual LinUCB bandit with exact Sherman-Morrison inverse updates on a 16-dim
 * normalized context-candidate feature vector.
 *
 * Updates are applied strictly from observed recommendation impressions/outcomes,
 * never from manual user picks.
 */
class ResonanceBandit(
    invA: DoubleArray? = null,
    b: DoubleArray? = null,
    var updatesCount: Int = 0
) {
    private val invA: DoubleArray = invA?.takeIf { it.size == DIM * DIM }?.copyOf() ?: identityMatrix()
    private val b: DoubleArray = b?.takeIf { it.size == DIM }?.copyOf() ?: DoubleArray(DIM)

    private var theta: DoubleArray = computeTheta()

    private fun computeTheta(): DoubleArray {
        val out = DoubleArray(DIM)
        for (i in 0 until DIM) {
            var sum = 0.0
            val row = i * DIM
            for (j in 0 until DIM) {
                sum += invA[row + j] * b[j]
            }
            out[i] = sum
        }
        return out
    }

    /**
     * Sherman-Morrison exact update:
     * A^{-1}_{new} = A^{-1} - (A^{-1} x x^T A^{-1}) / (1 + x^T A^{-1} x)
     * b_{new} = b + r * x
     */
    @Synchronized
    fun update(context: FloatArray, reward: Float) {
        if (context.size != DIM || !reward.isFinite()) return
        val ax = DoubleArray(DIM)
        var denom = 1.0
        for (i in 0 until DIM) {
            var sum = 0.0
            val row = i * DIM
            for (j in 0 until DIM) {
                sum += invA[row + j] * context[j]
            }
            ax[i] = sum
            denom += context[i] * sum
        }
        if (denom <= 1e-9) return
        val invDenom = 1.0 / denom
        for (i in 0 until DIM) {
            val row = i * DIM
            val axi = ax[i] * invDenom
            for (j in 0 until DIM) {
                invA[row + j] -= axi * ax[j]
            }
            b[i] += reward * context[i]
        }
        updatesCount++
        theta = computeTheta()
    }

    /** Returns Pair(exploitationMean, uncertaintyWidth). */
    fun scoreComponents(context: FloatArray): Pair<Float, Float> {
        if (context.size != DIM) return 0f to 0f
        var mean = 0.0
        var variance = 0.0
        for (i in 0 until DIM) {
            val xi = context[i].toDouble()
            mean += theta[i] * xi
            val row = i * DIM
            var rowSum = 0.0
            for (j in 0 until DIM) {
                rowSum += invA[row + j] * context[j]
            }
            variance += xi * rowSum
        }
        val std = sqrt(variance.coerceAtLeast(0.0)).toFloat()
        return mean.toFloat() to std
    }

    fun explorationBonus(
        context: FloatArray,
        discoveryIntensity: Float,
        baseRelevance: Float
    ): Float {
        if (discoveryIntensity <= 0.01f || baseRelevance < RELEVANCE_GATE) return 0f
        val (mean, std) = scoreComponents(context)
        val alpha = 0.15f + 1.15f * discoveryIntensity.coerceIn(0f, 1f)
        val raw = (mean * 0.10f) + (alpha * std * 0.18f)
        return raw.coerceIn(-0.15f, 0.35f)
    }

    fun serializeInvA(): String = invA.joinToString(",")
    fun serializeB(): String = b.joinToString(",")

    companion object {
        const val DIM = 16
        const val RELEVANCE_GATE = 0.12f

        fun fromSerialized(invAString: String?, bString: String?, updatesCount: Int): ResonanceBandit {
            val parsedInvA = invAString?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.toDoubleArray()
            val parsedB = bString?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.toDoubleArray()
            return ResonanceBandit(parsedInvA, parsedB, updatesCount)
        }

        private fun identityMatrix(): DoubleArray = DoubleArray(DIM * DIM).apply {
            for (i in 0 until DIM) this[i * DIM + i] = 1.0
        }
    }
}
