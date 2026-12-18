package com.example.laya.playback.audiofx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class BiquadType {
    PEAKING,
    LOW_SHELF,
    HIGH_SHELF
}

/**
 * Double-precision Direct Form II Transposed biquad filter with zero per-sample allocations
 * and exact transfer-function frequency response evaluation.
 */
class BiquadFilter(maxChannels: Int = 8) {
    private val z1 = DoubleArray(maxChannels)
    private val z2 = DoubleArray(maxChannels)

    @Volatile private var b0 = 1.0
    @Volatile private var b1 = 0.0
    @Volatile private var b2 = 0.0
    @Volatile private var a1 = 0.0
    @Volatile private var a2 = 0.0
    @Volatile var bypassed: Boolean = true
        private set

    fun configure(
        type: BiquadType,
        frequencyHz: Float,
        gainDb: Float,
        q: Float,
        sampleRateHz: Int,
        enabled: Boolean = true
    ) {
        if (!enabled || kotlin.math.abs(gainDb) < 0.05f || sampleRateHz <= 0) {
            b0 = 1.0
            b1 = 0.0
            b2 = 0.0
            a1 = 0.0
            a2 = 0.0
            bypassed = true
            return
        }
        val sr = sampleRateHz.toDouble()
        val f0 = frequencyHz.toDouble().coerceIn(20.0, sr * 0.45)
        val clampedGain = gainDb.toDouble().coerceIn(-15.0, 15.0)
        val clampedQ = q.toDouble().coerceIn(0.3, 12.0)

        val aAmp = 10.0.pow(clampedGain / 40.0)
        val omega = 2.0 * PI * f0 / sr
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * clampedQ)

        val rawB0: Double
        val rawB1: Double
        val rawB2: Double
        val rawA0: Double
        val rawA1: Double
        val rawA2: Double

        when (type) {
            BiquadType.PEAKING -> {
                rawB0 = 1.0 + alpha * aAmp
                rawB1 = -2.0 * cosW
                rawB2 = 1.0 - alpha * aAmp
                rawA0 = 1.0 + alpha / aAmp
                rawA1 = -2.0 * cosW
                rawA2 = 1.0 - alpha / aAmp
            }
            BiquadType.LOW_SHELF -> {
                val shelfAlpha = sinW / 2.0 * sqrt((aAmp + 1.0 / aAmp) * (1.0 / clampedQ.coerceIn(0.4, 2.0) - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * shelfAlpha
                rawB0 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW + twoSqrtAAlpha)
                rawB1 = 2.0 * aAmp * ((aAmp - 1.0) - (aAmp + 1.0) * cosW)
                rawB2 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW - twoSqrtAAlpha)
                rawA0 = (aAmp + 1.0) + (aAmp - 1.0) * cosW + twoSqrtAAlpha
                rawA1 = -2.0 * ((aAmp - 1.0) + (aAmp + 1.0) * cosW)
                rawA2 = (aAmp + 1.0) + (aAmp - 1.0) * cosW - twoSqrtAAlpha
            }
            BiquadType.HIGH_SHELF -> {
                val shelfAlpha = sinW / 2.0 * sqrt((aAmp + 1.0 / aAmp) * (1.0 / clampedQ.coerceIn(0.4, 2.0) - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * shelfAlpha
                rawB0 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW + twoSqrtAAlpha)
                rawB1 = -2.0 * aAmp * ((aAmp - 1.0) + (aAmp + 1.0) * cosW)
                rawB2 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW - twoSqrtAAlpha)
                rawA0 = (aAmp + 1.0) - (aAmp - 1.0) * cosW + twoSqrtAAlpha
                rawA1 = 2.0 * ((aAmp - 1.0) - (aAmp + 1.0) * cosW)
                rawA2 = (aAmp + 1.0) - (aAmp - 1.0) * cosW - twoSqrtAAlpha
            }
        }

        val invA0 = 1.0 / rawA0
        b0 = rawB0 * invA0
        b1 = rawB1 * invA0
        b2 = rawB2 * invA0
        a1 = rawA1 * invA0
        a2 = rawA2 * invA0
        bypassed = false
    }

    fun processSample(channel: Int, input: Double): Double {
        if (bypassed || channel >= z1.size) return input
        val out = b0 * input + z1[channel]
        z1[channel] = b1 * input - a1 * out + z2[channel]
        z2[channel] = b2 * input - a2 * out
        return out
    }

    fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }

    fun magnitudeDb(freqHz: Double, sampleRateHz: Int): Double {
        if (bypassed || sampleRateHz <= 0 || freqHz <= 0.0 || freqHz >= sampleRateHz * 0.5) return 0.0
        val w = 2.0 * PI * freqHz / sampleRateHz.toDouble()
        val cos1 = cos(w)
        val sin1 = sin(w)
        val cos2 = cos(2.0 * w)
        val sin2 = sin(2.0 * w)

        val numRe = b0 + b1 * cos1 + b2 * cos2
        val numIm = -b1 * sin1 - b2 * sin2
        val denRe = 1.0 + a1 * cos1 + a2 * cos2
        val denIm = -a1 * sin1 - a2 * sin2

        val numSq = numRe * numRe + numIm * numIm
        val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        return 10.0 * log10((numSq / denSq).coerceAtLeast(1e-12))
    }
}
