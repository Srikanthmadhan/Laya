package com.example.laya.playback.audiofx

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Horizontal-plane responses from University of York SADIE II subject D1. */
internal class MeasuredHrir private constructor(
    private val sourceRate: Int,
    private val referenceDelay: Int,
    private val directions: List<Direction>
) {
    private data class Direction(val angle: Int, val left: FloatArray, val right: FloatArray)

    fun prepare(sampleRate: Int, angle: Float): BinauralKernel? {
        if (sampleRate !in 44_100..96_000) return null
        val azimuth = angle.coerceIn(15f, 60f)
        val left = interpolate(azimuth)
        val right = interpolate(-azimuth)
        val ll = resample(left.left, sampleRate)
        val lr = resample(right.left, sampleRate)
        val rl = resample(left.right, sampleRate)
        val rr = resample(right.right, sampleRate)
        val gain = 0.82 / maxOf(1.0, sqrt(energy(ll) + energy(lr)), sqrt(energy(rl) + energy(rr)))
        return BinauralKernel(
            ll, lr, rl, rr,
            (referenceDelay.toDouble() * sampleRate / sourceRate).roundToInt(),
            gain
        )
    }

    private fun interpolate(angle: Float): Direction {
        val lower = directions.last { it.angle <= angle }
        val upper = directions.first { it.angle >= angle }
        if (lower == upper) return lower
        val fraction = (angle - lower.angle) / (upper.angle - lower.angle)
        return Direction(
            angle.roundToInt(),
            FloatArray(lower.left.size) { lower.left[it] + fraction * (upper.left[it] - lower.left[it]) },
            FloatArray(lower.right.size) { lower.right[it] + fraction * (upper.right[it] - lower.right[it]) }
        )
    }

    // Windowed sinc interpolation. The cutoff drops for downsampling and
    // scaling the taps by the inverse ratio preserves the response gain.
    private fun resample(response: FloatArray, sampleRate: Int): FloatArray {
        if (sampleRate == sourceRate) return response
        val ratio = sampleRate.toDouble() / sourceRate
        val cutoff = ratio.coerceAtMost(1.0)
        val radius = 16
        return FloatArray((response.size * ratio).roundToInt()) { index ->
            val sourceIndex = index / ratio
            val center = sourceIndex.toInt()
            var sum = 0.0
            for (tap in maxOf(0, center - radius + 1)..minOf(response.lastIndex, center + radius)) {
                val distance = sourceIndex - tap
                val sincArgument = PI * distance * cutoff
                val sinc = if (abs(sincArgument) < 1e-12) 1.0 else sin(sincArgument) / sincArgument
                val window = 0.5 + 0.5 * cos(PI * distance / radius)
                sum += response[tap] * sinc * window * cutoff
            }
            (sum / ratio).toFloat()
        }
    }

    private fun energy(response: FloatArray): Double = response.sumOf { it.toDouble() * it }

    companion object {
        fun read(stream: InputStream): MeasuredHrir = DataInputStream(stream.buffered()).use { data ->
            require(data.readInt() == 0x48524952)
            val rate = data.readInt()
            val length = data.readInt()
            val count = data.readInt()
            val delay = data.readInt()
            require(rate == 48_000 && length == 256 && count == 8 && delay in 0 until length)
            val expectedAngles = listOf(-60, -45, -30, -15, 15, 30, 45, 60)
            val directions = expectedAngles.map { angle ->
                require(data.readInt() == angle)
                fun readEar() = FloatArray(length) {
                    data.readFloat().also { require(it.isFinite() && abs(it) <= 4f) }
                }
                Direction(angle, readEar(), readEar())
            }
            require(data.read() == -1)
            MeasuredHrir(rate, delay, directions)
        }
    }
}

internal class BinauralKernel(
    private val ll: FloatArray,
    private val lr: FloatArray,
    private val rl: FloatArray,
    private val rr: FloatArray,
    private val delayFrames: Int,
    private val gain: Double
) {
    fun create(immersion: Float) = BinauralFir(
        ll, lr, rl, rr, delayFrames, gain, immersion.coerceIn(0f, 1f).toDouble()
    )
}

/** Four FIR paths with duplicated histories for contiguous reads. */
internal class BinauralFir(
    private val ll: FloatArray,
    private val lr: FloatArray,
    private val rl: FloatArray,
    private val rr: FloatArray,
    val delayFrames: Int,
    private val gain: Double,
    private val wet: Double
) {
    private val length = ll.size
    private val left = FloatArray(length * 2)
    private val right = FloatArray(length * 2)
    private var write = 0

    fun process(frame: FloatArray) {
        left[write] = frame[0]
        left[write + length] = frame[0]
        right[write] = frame[1]
        right[write + length] = frame[1]
        val latest = write + length
        var outputLeft = 0.0
        var outputRight = 0.0
        for (tap in 0 until length) {
            val a = left[latest - tap]
            val b = right[latest - tap]
            outputLeft += a * ll[tap] + b * lr[tap]
            outputRight += a * rl[tap] + b * rr[tap]
        }
        frame[0] = (outputLeft * gain * wet + left[latest - delayFrames] * (1.0 - wet)).toFloat()
        frame[1] = (outputRight * gain * wet + right[latest - delayFrames] * (1.0 - wet)).toFloat()
        if (++write == length) write = 0
    }

    fun reset() {
        left.fill(0f)
        right.fill(0f)
        write = 0
    }
}
