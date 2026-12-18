package com.example.laya.playback.audiofx

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Stereo-linked feed-forward dynamics compressor and sample-peak limiter.
 * Zero per-sample allocations. All levels in linear amplitude / dBFS.
 */
class DynamicsProcessor {
    private var envLevel = 0.0
    private var limiterGain = 1.0
    private var coefficientSampleRate = 0
    private var attackCoeff = 0.0
    private var releaseCoeff = 0.0
    private var limiterReleaseCoeff = 0.0
    private var makeupLinear = 1.0
    private var ceilingLinear = 1.0

    @Volatile var compressorEnabled = false
    @Volatile var thresholdDb = -16f
    @Volatile var ratio = 3.0f
    @Volatile var attackMs = 10f
    @Volatile var releaseMs = 120f
    @Volatile var makeupGainDb = 0f

    @Volatile var limiterEnabled = true
    @Volatile var limiterCeilingDb = -0.5f

    @Volatile var lastGainReductionDb = 0f
        private set

    fun configureCompressor(
        enabled: Boolean,
        thresholdDb: Float,
        ratio: Float,
        attackMs: Float,
        releaseMs: Float,
        makeupGainDb: Float
    ) {
        this.compressorEnabled = enabled
        this.thresholdDb = thresholdDb.coerceIn(-40f, 0f)
        this.ratio = ratio.coerceIn(1f, 12f)
        this.attackMs = attackMs.coerceIn(1f, 100f)
        this.releaseMs = releaseMs.coerceIn(20f, 1000f)
        this.makeupGainDb = makeupGainDb.coerceIn(0f, 12f)
        coefficientSampleRate = 0
    }

    fun configureLimiter(enabled: Boolean, ceilingDb: Float) {
        this.limiterEnabled = enabled
        this.limiterCeilingDb = ceilingDb.coerceIn(-6f, -0.1f)
        coefficientSampleRate = 0
    }

    fun prepareSampleRate(sampleRateHz: Int) {
        coefficientSampleRate = sampleRateHz
        attackCoeff = exp(-1.0 / ((attackMs * 0.001) * sampleRateHz).coerceAtLeast(1.0))
        releaseCoeff = exp(-1.0 / ((releaseMs * 0.001) * sampleRateHz).coerceAtLeast(1.0))
        limiterReleaseCoeff = exp(-1.0 / (0.050 * sampleRateHz).coerceAtLeast(1.0))
        makeupLinear = dbToLinear(makeupGainDb)
        ceilingLinear = dbToLinear(limiterCeilingDb)
    }

    fun processFrame(channels: FloatArray, channelCount: Int, sampleRateHz: Int) {
        if (coefficientSampleRate != sampleRateHz) prepareSampleRate(sampleRateHz)
        var peak = 0.0
        for (c in 0 until channelCount) {
            peak = max(peak, abs(channels[c].toDouble()))
        }

        var totalGain = 1.0
        var grDb = 0.0

        if (compressorEnabled && sampleRateHz > 0) {
            val coeff = if (peak > envLevel) attackCoeff else releaseCoeff
            envLevel = coeff * envLevel + (1.0 - coeff) * peak

            val envDb = if (envLevel > 1e-6) 20.0 * log10(envLevel) else -120.0
            val overDb = envDb - thresholdDb
            if (overDb > 0.0 && ratio > 1.0f) {
                val compressedDb = overDb * (1.0 - 1.0 / ratio)
                grDb = -compressedDb
                totalGain *= 10.0.pow(grDb / 20.0)
            }
            if (makeupGainDb > 0f) {
                totalGain *= makeupLinear
            }
        }

        if (limiterEnabled && sampleRateHz > 0) {
            val predictedPeak = peak * totalGain
            val targetLimiterGain = if (predictedPeak > ceilingLinear && predictedPeak > 1e-9) {
                ceilingLinear / predictedPeak
            } else {
                1.0
            }
            limiterGain = if (targetLimiterGain < limiterGain) {
                // Instant attack to catch peak overshoot
                targetLimiterGain
            } else {
                limiterReleaseCoeff * limiterGain + (1.0 - limiterReleaseCoeff) * targetLimiterGain
            }
            totalGain *= limiterGain
            // Hard safety clamp against numerical rounding overshoot
            val postPeak = peak * totalGain
            if (postPeak > ceilingLinear && postPeak > 1e-9) {
                totalGain *= (ceilingLinear / postPeak)
            }
        }

        for (c in 0 until channelCount) {
            val sample = (channels[c] * totalGain).toFloat()
            channels[c] = if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
        }
        lastGainReductionDb = grDb.toFloat()
    }

    fun reset() {
        envLevel = 0.0
        limiterGain = 1.0
        lastGainReductionDb = 0f
    }

    companion object {
        fun dbToLinear(db: Float): Double = 10.0.pow(db.toDouble() / 20.0)
        fun linearToDb(linear: Double): Float =
            if (linear > 1e-6) (20.0 * ln(linear) / ln(10.0)).toFloat() else -120f
    }
}
