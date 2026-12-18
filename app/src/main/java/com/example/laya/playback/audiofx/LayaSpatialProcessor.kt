package com.example.laya.playback.audiofx

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt

enum class SpatialProfile(val label: String, val width: Float, val crossfeed: Float, val roomMix: Float) {
    OFF("Pure / Off", 1.0f, 0.0f, 0.0f),
    WIDE("Wide", 1.38f, 0.10f, 0.04f),
    STUDIO("Studio", 1.16f, 0.28f, 0.06f),
    CINEMA("Cinema", 1.48f, 0.22f, 0.14f)
}

enum class SpatialMode(val label: String) {
    ADAPTIVE("Adaptive stereo"),
    BINAURAL("Measured binaural")
}

/** Stereo widening, delayed crossfeed and a damped, bounded reflection field. */
class LayaSpatialProcessor {
    private var enabled = false
    private var width = 1.0
    private var crossfeed = 0.0
    private var ambience = 0.0
    private var centerPreservation = 0.75
    private var damping = 0.0
    private var bassCoefficient = 0.0
    private var crossCoefficient = 0.0
    private var energyCoefficient = 0.0
    private var lowSide = 0.0
    private var midEnergy = 0.0
    private var sideEnergy = 0.0
    private var crossLeft = 0.0
    private var crossRight = 0.0
    private var roomLeft = 0.0
    private var roomRight = 0.0
    private var leftHistory = DoubleArray(1)
    private var rightHistory = DoubleArray(1)
    private var write = 0
    private var sampleRate = 48_000
    private var itd = 17
    private val reflectionDelays = IntArray(4)

    fun configureSampleRate(sampleRateHz: Int) {
        if (sampleRateHz > 0) sampleRate = sampleRateHz
        bassCoefficient = 1.0 - exp(-2.0 * PI * 180.0 / sampleRate)
        crossCoefficient = 1.0 - exp(-2.0 * PI * 700.0 / sampleRate)
        damping = 1.0 - exp(-2.0 * PI * 3_200.0 / sampleRate)
        energyCoefficient = 1.0 - exp(-1.0 / (0.025 * sampleRate))
        itd = (0.00035 * sampleRate).roundToInt().coerceAtLeast(1)
    }

    fun configure(
        enabled: Boolean,
        profile: SpatialProfile,
        immersion: Float,
        widthOverride: Float? = null,
        crossfeedOverride: Float? = null,
        ambienceOverride: Float? = null,
        virtualDistance: Float = 1f,
        roomSize: Float = 1f,
        center: Float = 0.75f
    ) {
        val amount = immersion.coerceIn(0f, 1f).toDouble()
        this.enabled = enabled && profile != SpatialProfile.OFF && amount > 0.0
        width = 1.0 + ((widthOverride ?: profile.width).coerceIn(0.5f, 1.75f) - 1.0) * amount
        crossfeed = (crossfeedOverride ?: profile.crossfeed).coerceIn(0f, 0.45f) * amount
        ambience = (ambienceOverride ?: profile.roomMix).coerceIn(0f, 0.30f) * amount
        centerPreservation = center.coerceIn(0f, 1f).toDouble()
        if (!this.enabled) return

        val distance = virtualDistance.coerceIn(0.5f, 3f)
        val room = roomSize.coerceIn(0.5f, 2f)
        ambience *= (0.85 + 0.15 * distance).coerceAtMost(1.2)
        val offsets = doubleArrayOf(0.006, 0.011, 0.019, 0.031)
        for (tap in offsets.indices) {
            reflectionDelays[tap] = ((offsets[tap] * room + (distance - 0.5) * 0.001) * sampleRate)
                .roundToInt().coerceAtLeast(1)
        }
        val historyLength = Integer.highestOneBit(maxOf(itd, reflectionDelays.last())) shl 1
        if (leftHistory.size != historyLength) {
            leftHistory = DoubleArray(historyLength)
            rightHistory = DoubleArray(historyLength)
        }
        reset()
    }

    fun processStereo(samples: FloatArray) {
        if (!enabled || samples.size < 2) return
        val left = samples[0].toDouble()
        val right = samples[1].toDouble()
        val mid = (left + right) * 0.5
        val side = (left - right) * 0.5
        lowSide += (side - lowSide) * bassCoefficient
        midEnergy += (mid * mid - midEnergy) * energyCoefficient
        sideEnergy += (side * side - sideEnergy) * energyCoefficient
        val correlation = (midEnergy - sideEnergy) / (midEnergy + sideEnergy + 1e-12)
        val widthHeadroom = (1.0 + correlation * 1.5).coerceIn(0.0, 1.0)
        val sideGain = if (width > 1.0) (width - 1.0) * widthHeadroom else width - 1.0
        val widenedSide = side + (side - lowSide) * sideGain
        val wideLeft = mid + widenedSide
        val wideRight = mid - widenedSide
        val mask = leftHistory.lastIndex
        leftHistory[write] = wideLeft
        rightHistory[write] = wideRight
        val early = (write - itd) and mask
        val delayedSide = (leftHistory[early] - rightHistory[early]) * 0.5
        val delayedMid = (leftHistory[early] + rightHistory[early]) * 0.5
        crossLeft += (delayedMid - delayedSide - crossLeft) * crossCoefficient
        crossRight += (delayedMid + delayedSide - crossRight) * crossCoefficient

        var reflectedLeft = 0.0
        var reflectedRight = 0.0
        for (tap in reflectionDelays.indices) {
            val read = (write - reflectionDelays[tap]) and mask
            val gain = REFLECTION_GAINS[tap]
            if (tap and 1 == 0) {
                reflectedLeft += leftHistory[read] * gain
                reflectedRight += rightHistory[read] * gain
            } else {
                reflectedLeft += rightHistory[read] * gain
                reflectedRight += leftHistory[read] * gain
            }
        }
        roomLeft += (reflectedLeft - roomLeft) * damping
        roomRight += (reflectedRight - roomRight) * damping
        write = (write + 1) and mask

        val centerWet = 1.0 - centerPreservation
        val crossNorm = 1.0 / (1.0 + crossfeed)
        val roomNorm = 1.0 / (1.0 + ambience * centerWet)
        val crossMid = (crossLeft + crossRight) * 0.5
        val roomMid = (roomLeft + roomRight) * 0.5
        val wetMid = (mid + crossfeed * crossMid * centerWet) / (1.0 + crossfeed * centerWet)
        val wetSide = (widenedSide + crossfeed * (crossLeft - crossRight) * 0.5) * crossNorm
        val diffuseSide = (roomLeft - roomRight) * 0.5
        val outputMid = (wetMid + ambience * roomMid * centerWet) * roomNorm
        samples[0] = (outputMid + wetSide + diffuseSide * ambience).toFloat()
        samples[1] = (outputMid - wetSide - diffuseSide * ambience).toFloat()
    }

    fun reset() {
        lowSide = 0.0
        midEnergy = 0.0
        sideEnergy = 0.0
        crossLeft = 0.0
        crossRight = 0.0
        roomLeft = 0.0
        roomRight = 0.0
        leftHistory.fill(0.0)
        rightHistory.fill(0.0)
        write = 0
    }

    companion object {
        private val REFLECTION_GAINS = doubleArrayOf(0.38, 0.27, 0.20, 0.15)
    }
}
