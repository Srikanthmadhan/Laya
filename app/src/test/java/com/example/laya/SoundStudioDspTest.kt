package com.example.laya

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.example.laya.playback.audiofx.BiquadFilter
import com.example.laya.playback.audiofx.BiquadType
import com.example.laya.playback.audiofx.DynamicsProcessor
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.LayaSpatialProcessor
import com.example.laya.playback.audiofx.MeasuredHrir
import com.example.laya.playback.audiofx.ParametricBandConfig
import com.example.laya.playback.audiofx.SoundStudioSettings
import com.example.laya.playback.audiofx.SpatialProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class SoundStudioDspTest {

    @Test
    fun measuredDirectionalImpulsePreservesEarTimingAndResamples() {
        val asset = java.io.File("src/main/assets/hrir/sadie-d1.bin")
        val measured = asset.inputStream().use(MeasuredHrir::read)
        for (rate in listOf(44_100, 48_000, 88_200, 96_000)) {
            val fir = checkNotNull(measured.prepare(rate, 30f)).create(1f)
            val frame = FloatArray(2)
            val peaks = FloatArray(2)
            val peakFrames = IntArray(2)
            val energy = DoubleArray(2)
            val weightedFrames = DoubleArray(2)
            for (index in 0 until 600) {
                frame[0] = if (index == 0) 1f else 0f
                frame[1] = 0f
                fir.process(frame)
                for (ear in peaks.indices) {
                    val power = frame[ear].toDouble() * frame[ear]
                    energy[ear] += power
                    weightedFrames[ear] += power * index
                    if (abs(frame[ear]) > peaks[ear]) {
                        peaks[ear] = abs(frame[ear])
                        peakFrames[ear] = index
                    }
                }
            }
            assertTrue(peaks[0] > peaks[1])
            if (rate == 48_000) {
                assertEquals(100, peakFrames[0])
                assertEquals(116, peakFrames[1])
            }
            // Resampling can move the largest of adjacent lobes. Compare the
            // time centroid of each ear's energy across sample rates instead.
            val leftTime = weightedFrames[0] / energy[0] / rate
            val rightTime = weightedFrames[1] / energy[1] / rate
            assertEquals(100.775 / 48_000, leftTime, 0.000025)
            assertEquals(115.497 / 48_000, rightTime, 0.000025)
        }
        assertEquals(null, measured.prepare(192_000, 30f))
    }

    @Test
    fun adaptiveWidthProtectsAnAntiPhaseSignal() {
        val spatial = LayaSpatialProcessor()
        spatial.configureSampleRate(48_000)
        spatial.configure(true, SpatialProfile.WIDE, 1f, 1.75f, 0f, 0f)
        val frame = FloatArray(2)
        repeat(1_024) { index ->
            val input = (0.7 * sin(2.0 * PI * 3_000 * index / 48_000)).toFloat()
            frame[0] = input
            frame[1] = -input
            spatial.processStereo(frame)
            assertEquals(input, frame[0], 1e-6f)
            assertEquals(-input, frame[1], 1e-6f)
        }
    }

    @Test
    fun zeroImmersionAndOffProfilePreservePcmAtHighSampleRates() {
        val processor = LayaAudioProcessor()
        val settings = SoundStudioSettings(pureMode = false, spatialEnabled = true)
        val samples = shortArrayOf(Short.MIN_VALUE, 8191, -123, Short.MAX_VALUE)
        for (rate in listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 384_000)) {
            for (mode in listOf(settings, settings.copy(spatialProfile = SpatialProfile.WIDE, spatialImmersion = 0f))) {
                processor.updateSettings(mode)
                processor.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
                processor.flush()
                val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
                samples.forEach { input.putShort(it) }
                input.flip()
                processor.queueInput(input)
                val output = processor.output
                for (sample in samples) assertEquals(sample, output.short)
                assertEquals("Pure Bypass", processor.telemetry.value.activeDspPath)
            }
        }
    }

    @Test
    fun spatialInterauralDelayScalesWithSampleRate() {
        for (rate in listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 384_000)) {
            val processor = LayaSpatialProcessor()
            processor.configureSampleRate(rate)
            processor.configure(true, SpatialProfile.STUDIO, 1f, widthOverride = 1f, ambienceOverride = 0f)
            val stereo = floatArrayOf(0.5f, 0f)
            processor.processStereo(stereo)
            var firstCrossfeedFrame = 0
            for (frame in 1..(rate / 100)) {
                stereo.fill(0f)
                processor.processStereo(stereo)
                if (abs(stereo[1]) > 1e-7f) {
                    firstCrossfeedFrame = frame
                    break
                }
            }
            assertEquals(kotlin.math.round(0.00035 * rate).toInt(), firstCrossfeedFrame)
        }
    }

    @Test
    fun concurrentSettingsPublicationKeepsStereoFramesCoherent() {
        val processor = LayaAudioProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(format)
        processor.flush()
        val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val published = writer.submit {
                repeat(600) { index ->
                    processor.updateSettings(
                        SoundStudioSettings(
                            pureMode = index % 3 == 0,
                            graphicEqEnabled = true,
                            graphicBandsDb = List(10) { (index % 12 - 6).toFloat() }
                        )
                    )
                }
            }
            val input = ByteBuffer.allocateDirect(512).order(ByteOrder.nativeOrder())
            repeat(600) {
                input.clear()
                repeat(64) {
                    input.putFloat(0.125f)
                    input.putFloat(0.125f)
                }
                input.flip()
                processor.queueInput(input)
                val output = processor.output
                assertEquals(512, output.remaining())
                while (output.hasRemaining()) {
                    val left = output.float
                    val right = output.float
                    assertTrue(left.isFinite())
                    assertEquals(left, right, 0f)
                }
            }
            published.get(10, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            writer.shutdownNow()
        }
    }

    @Test
    fun biquadPeakingAndShelfCurvesMatchExpectedFrequencyResponse() {
        val sampleRate = 48_000
        val peak = BiquadFilter().apply {
            configure(BiquadType.PEAKING, 1000f, 6.0f, 1.4f, sampleRate, enabled = true)
        }
        assertEquals(6.0, peak.magnitudeDb(1000.0, sampleRate), 0.15)
        assertTrue(abs(peak.magnitudeDb(31.0, sampleRate)) < 0.25)
        assertTrue(abs(peak.magnitudeDb(16_000.0, sampleRate)) < 0.35)

        val lowShelf = BiquadFilter().apply {
            configure(BiquadType.LOW_SHELF, 105f, 5.0f, 0.75f, sampleRate, enabled = true)
        }
        assertTrue(lowShelf.magnitudeDb(30.0, sampleRate) >= 4.2)
        assertTrue(abs(lowShelf.magnitudeDb(10_000.0, sampleRate)) < 0.25)

        val highShelf = BiquadFilter().apply {
            configure(BiquadType.HIGH_SHELF, 8000f, -6.0f, 0.75f, sampleRate, enabled = true)
        }
        assertTrue(highShelf.magnitudeDb(16_000.0, sampleRate) <= -4.5)
        assertTrue(abs(highShelf.magnitudeDb(100.0, sampleRate)) < 0.25)

        // Near/above Nyquist frequency clamping should remain finite and stable
        val nyquistClamped = BiquadFilter().apply {
            configure(BiquadType.PEAKING, 24_000f, 9.0f, 1.2f, 44_100, enabled = true)
        }
        repeat(512) { i ->
            val out = nyquistClamped.processSample(0, sin(2.0 * PI * 1000.0 * i / 44_100.0))
            assertTrue("Filter sample must remain finite near Nyquist", out.isFinite())
        }
    }

    @Test
    fun pureBypassPreserves16BitAndFloatPcmIdentically() {
        val processor = LayaAudioProcessor()
        processor.updateSettings(SoundStudioSettings(pureMode = true))

        val original = FloatArray(1024) { idx ->
            (0.45 * sin(2.0 * PI * 440.0 * (idx / 2) / 48_000.0)).toFloat()
        }
        val copy = original.copyOf()
        processor.processTestBuffer(copy, channelCount = 2, sampleRateHz = 48_000)
        assertArrayEquals(original, copy, 0f)

        // Verify ByteBuffer pipeline in Pure Mode for both 16-bit and float PCM
        val fmt16 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(fmt16, processor.configure(fmt16))
        processor.flush()
        assertTrue(processor.isActive())

        val input16 = ByteBuffer.allocateDirect(512).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 256) input16.putShort(((i * 131) - 16_000).toShort())
        input16.flip()
        val expected16 = ByteArray(512)
        input16.duplicate().get(expected16)

        processor.queueInput(input16)
        val out16 = processor.output
        val actual16 = ByteArray(out16.remaining())
        out16.get(actual16)
        assertArrayEquals(expected16, actual16)

        val fmtFloat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(fmtFloat, processor.configure(fmtFloat))
        processor.flush()
        val inputFloat = ByteBuffer.allocateDirect(1024).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 256) inputFloat.putFloat(sin(2.0 * PI * 1000.0 * i / 48_000.0).toFloat() * 0.5f)
        inputFloat.flip()
        val expectedFloat = ByteArray(1024)
        inputFloat.duplicate().get(expectedFloat)

        processor.queueInput(inputFloat)
        val outFloat = processor.output
        val actualFloat = ByteArray(outFloat.remaining())
        outFloat.get(actualFloat)
        assertArrayEquals(expectedFloat, actualFloat)
    }

    @Test
    fun dynamicsCompressorAndPeakLimiterEnforceCeilingAndFiniteOutput() {
        val dynamics = DynamicsProcessor()
        dynamics.configureCompressor(
            enabled = true,
            thresholdDb = -20f,
            ratio = 4.0f,
            attackMs = 5f,
            releaseMs = 80f,
            makeupGainDb = 0f
        )
        dynamics.configureLimiter(enabled = true, ceilingDb = -1.0f)

        val ceilingLinear = 10.0.pow(-1.0 / 20.0).toFloat()
        val sampleRate = 48_000
        val frame = FloatArray(2)
        var settledMaxPeak = 0f
        var settledSqSum = 0.0
        var settledCount = 0

        for (i in 0 until 4800) {
            val hot = (1.6 * sin(2.0 * PI * 1000.0 * i / sampleRate)).toFloat()
            frame[0] = hot
            frame[1] = hot
            dynamics.processFrame(frame, 2, sampleRate)
            assertTrue(frame[0].isFinite() && frame[1].isFinite())
            if (i >= 1200) {
                settledMaxPeak = maxOf(settledMaxPeak, abs(frame[0]), abs(frame[1]))
                settledSqSum += frame[0] * frame[0]
                settledCount++
            }
        }
        assertTrue(
            "Peak limiter should clamp hot signal near -1.0 dBFS ($ceilingLinear), observed=$settledMaxPeak",
            settledMaxPeak <= ceilingLinear + 0.03f
        )
        val rms = sqrt(settledSqSum / settledCount)
        assertTrue("Compressor + limiter should attenuate hot RMS ($rms < 0.75)", rms < 0.75)
    }

    @Test
    fun spatialProcessorPreservesMonoAndGeneratesCrossfeedSafely() {
        val spatial = LayaSpatialProcessor().apply {
            configureSampleRate(48_000)
            configure(enabled = true, profile = SpatialProfile.WIDE, immersion = 0.7f)
        }
        val frame = FloatArray(2)
        // Pure mono signal: L == R must remain balanced L == R
        for (i in 0 until 2000) {
            val s = (0.5 * sin(2.0 * PI * 800.0 * i / 48_000.0)).toFloat()
            frame[0] = s
            frame[1] = s
            spatial.processStereo(frame)
            assertTrue(frame[0].isFinite() && frame[1].isFinite())
            assertEquals("Mono signal should preserve center balance", frame[0], frame[1], 1e-3f)
        }

        // Hard-panned left signal should bleed subtly to right via crossfeed
        spatial.reset()
        var rightEnergy = 0.0
        for (i in 0 until 2000) {
            frame[0] = (0.6 * sin(2.0 * PI * 500.0 * i / 48_000.0)).toFloat()
            frame[1] = 0f
            spatial.processStereo(frame)
            assertTrue(frame[0].isFinite() && frame[1].isFinite())
            rightEnergy += frame[1] * frame[1]
        }
        assertTrue("Headphone crossfeed should produce non-zero contralateral cue", rightEnergy > 0.01)
    }

    @Test
    fun fullChainProducesValidAudioAndExceedsRealTimeBudget() {
        val processor = LayaAudioProcessor()
        val settings = SoundStudioSettings(
            pureMode = false,
            preampDb = -1.5f,
            graphicEqEnabled = true,
            graphicBandsDb = listOf(3f, 2f, 0f, -1f, 0f, 1f, 2f, 2.5f, 1.5f, 1f),
            parametricEnabled = true,
            parametricBands = listOf(
                ParametricBandConfig(BiquadType.LOW_SHELF, 90f, 2f, 0.7f, true),
                ParametricBandConfig(BiquadType.PEAKING, 2200f, 1.5f, 1.1f, true),
                ParametricBandConfig(BiquadType.HIGH_SHELF, 9000f, 1f, 0.7f, true)
            ),
            bassGainDb = 2.0f,
            vocalGainDb = 1.5f,
            compressorEnabled = true,
            limiterEnabled = true,
            spatialEnabled = true,
            spatialProfile = SpatialProfile.CINEMA,
            spatialImmersion = 0.65f
        )
        processor.updateSettings(settings)

        // 10 seconds of 48kHz stereo audio (960,000 samples)
        val totalFrames = 48_000 * 10
        val buffer = FloatArray(totalFrames * 2) { idx ->
            val f = idx / 2
            (0.35 * sin(2.0 * PI * 320.0 * f / 48_000.0) +
                0.20 * sin(2.0 * PI * 3200.0 * f / 48_000.0)).toFloat()
        }

        val startNs = System.nanoTime()
        processor.processTestBuffer(buffer, channelCount = 2, sampleRateHz = 48_000)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        assertFalse("Combined transfer curve should reflect active EQ", processor.computeCombinedMagnitudeDb(31.0, 48_000) == 0.0)
        for (sample in buffer) {
            assertTrue("DSP output must be finite", sample.isFinite())
        }
        assertTrue("10s of full DSP chain took ${elapsedMs}ms (must be well below 2500ms)", elapsedMs < 2500.0)
    }
}
