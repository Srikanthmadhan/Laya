package com.example.laya.playback.audiofx

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

data class ParametricBandConfig(
    val type: BiquadType,
    val frequencyHz: Float,
    val gainDb: Float,
    val q: Float,
    val enabled: Boolean
)

data class SoundStudioSettings(
    val pureMode: Boolean = true,
    val preampDb: Float = 0f,
    val balance: Float = 0f, // -1 (left) .. +1 (right)
    val graphicEqEnabled: Boolean = false,
    val graphicBandsDb: List<Float> = List(10) { 0f },
    val parametricEnabled: Boolean = false,
    val parametricBands: List<ParametricBandConfig> = listOf(
        ParametricBandConfig(BiquadType.LOW_SHELF, 90f, 0f, 0.7f, false),
        ParametricBandConfig(BiquadType.PEAKING, 1000f, 0f, 1.0f, false),
        ParametricBandConfig(BiquadType.HIGH_SHELF, 8000f, 0f, 0.7f, false)
    ),
    val bassGainDb: Float = 0f,
    val vocalGainDb: Float = 0f,
    val loudnessGainDb: Float = 0f,
    val normalizationEnabled: Boolean = false,
    val normalizationTargetLufs: Float = -14f,
    val compressorEnabled: Boolean = false,
    val compressorThresholdDb: Float = -16f,
    val compressorRatio: Float = 3.0f,
    val compressorAttackMs: Float = 10f,
    val compressorReleaseMs: Float = 120f,
    val compressorMakeupDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val limiterCeilingDb: Float = -0.5f,
    val spatialEnabled: Boolean = false,
    val spatialProfile: SpatialProfile = SpatialProfile.OFF,
    val spatialImmersion: Float = 0.5f,
    val spatialMode: SpatialMode = SpatialMode.ADAPTIVE,
    val spatialWidth: Float? = null,
    val spatialCrossfeed: Float? = null,
    val spatialAmbience: Float? = null,
    val virtualDistance: Float = 1f,
    val roomSize: Float = 1f,
    val centerPreservation: Float = 0.75f,
    val speakerAngle: Float = 30f
) {
    val hasSpatialProcessing: Boolean
        get() = !pureMode && spatialEnabled && spatialProfile != SpatialProfile.OFF && spatialImmersion > 0f

    val hasAnyActiveProcessing: Boolean
        get() = !pureMode && (
            kotlin.math.abs(preampDb) >= 0.05f ||
                kotlin.math.abs(balance) >= 0.02f ||
                (graphicEqEnabled && graphicBandsDb.any { kotlin.math.abs(it) >= 0.05f }) ||
                (parametricEnabled && parametricBands.any { it.enabled && kotlin.math.abs(it.gainDb) >= 0.05f }) ||
                kotlin.math.abs(bassGainDb) >= 0.05f ||
                kotlin.math.abs(vocalGainDb) >= 0.05f ||
                loudnessGainDb >= 0.1f ||
                normalizationEnabled ||
                compressorEnabled ||
                hasSpatialProcessing
            )
}

data class AudioTelemetry(
    val sampleRateHz: Int = 0,
    val channelCount: Int = 0,
    val encoding: Int = C.ENCODING_INVALID,
    val activeDspPath: String = "Pure Bypass",
    val inputPeakDb: Float = -120f,
    val outputPeakDb: Float = -120f,
    val gainReductionDb: Float = 0f,
    val estimatedDspLatencyMs: Float = 0f
)

@OptIn(UnstableApi::class)
@Singleton
class LayaAudioProcessor @Inject constructor() : BaseAudioProcessor() {

    companion object {
        val GRAPHIC_BAND_FREQS_HZ = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    }

    private data class Configuration(
        val version: Long,
        val settings: SoundStudioSettings,
        val normalizationDb: Float,
        val binauralKernels: Map<Int, BinauralKernel> = emptyMap()
    )

    // Publishers prepare a new chain without touching playback state. The
    // atomic handoff transfers exclusive ownership to the audio thread.
    private val pending = AtomicReference<PreparedChain?>()
    @Volatile private var configuration = Configuration(0, SoundStudioSettings(), 0f)
    internal val requiresPcm: Boolean get() = configuration.settings.hasAnyActiveProcessing
    private var measuredHrir: MeasuredHrir? = null
    private var preparationFormat = AudioFormat.NOT_SET
    private var active: PreparedChain? = null
    private var fadingFrom: PreparedChain? = null
    private var fadeRemaining = 0
    private var fadeLength = 1
    private var binauralOverruns = 0
    private val dry = FloatArray(8)
    private var meterCounter = 0
    private var meterInPeak = 0.0
    private var meterOutPeak = 0.0

    private val _telemetry = MutableStateFlow(AudioTelemetry())
    val telemetry = _telemetry.asStateFlow()

    @Synchronized
    fun updateSettings(settings: SoundStudioSettings) {
        val stable = settings.copy(
            graphicBandsDb = settings.graphicBandsDb.toList(),
            parametricBands = settings.parametricBands.toList()
        )
        if (configuration.settings != stable) {
            val useBinaural = stable.hasSpatialProcessing && stable.spatialMode == SpatialMode.BINAURAL
            val kernels = when {
                !useBinaural -> emptyMap()
                configuration.binauralKernels.isNotEmpty() &&
                    configuration.settings.speakerAngle == stable.speakerAngle -> configuration.binauralKernels
                else -> prepareKernels(stable.speakerAngle)
            }
            publish(configuration.copy(version = configuration.version + 1, settings = stable, binauralKernels = kernels))
        }
    }

    internal fun loadMeasuredHrir(stream: InputStream): Boolean {
        val parsed = runCatching { MeasuredHrir.read(stream) }.getOrNull() ?: return false
        val snapshotSettings = configuration.settings
        val preparedKernels = if (snapshotSettings.hasSpatialProcessing && snapshotSettings.spatialMode == SpatialMode.BINAURAL) {
            prepareKernels(parsed, snapshotSettings.speakerAngle)
        } else {
            emptyMap()
        }
        synchronized(this) {
            measuredHrir = parsed
            val settings = configuration.settings
            if (settings.hasSpatialProcessing && settings.spatialMode == SpatialMode.BINAURAL) {
                val kernels = if (settings.speakerAngle == snapshotSettings.speakerAngle && preparedKernels.isNotEmpty()) {
                    preparedKernels
                } else {
                    prepareKernels(parsed, settings.speakerAngle)
                }
                publish(configuration.copy(
                    version = configuration.version + 1,
                    binauralKernels = kernels
                ))
            }
        }
        return true
    }

    private fun prepareKernels(angle: Float): Map<Int, BinauralKernel> =
        measuredHrir?.let { prepareKernels(it, angle) } ?: emptyMap()

    private fun prepareKernels(dataset: MeasuredHrir, angle: Float): Map<Int, BinauralKernel> =
        listOf(44_100, 48_000, 88_200, 96_000).mapNotNull { rate ->
            dataset.prepare(rate, angle)?.let { rate to it }
        }.toMap()

    @Synchronized
    fun setTrackNormalizationGainDb(gainDb: Float) {
        val gain = gainDb.coerceIn(-12f, 6f)
        if (configuration.normalizationDb != gain) {
            publish(configuration.copy(version = configuration.version + 1, normalizationDb = gain))
        }
    }

    private fun publish(next: Configuration) {
        configuration = next
        if (preparationFormat != AudioFormat.NOT_SET) pending.set(prepare(next, preparationFormat))
    }

    private fun prepare(config: Configuration, format: AudioFormat): PreparedChain {
        val settings = if (format.channelCount == 2) config.settings else config.settings.copy(spatialEnabled = false)
        val binaural = if (settings.hasSpatialProcessing && settings.spatialMode == SpatialMode.BINAURAL) {
            config.binauralKernels[format.sampleRate]?.create(settings.spatialImmersion)
        } else null
        val spatialBackend = when {
            binaural != null -> "Measured binaural FIR"
            settings.spatialMode == SpatialMode.BINAURAL -> "Adaptive stereo fallback"
            else -> "Adaptive stereo"
        }
        return PreparedChain(config, format, settings, buildChainDescription(settings, spatialBackend), binaural)
    }

    private class PreparedChain(
        val config: Configuration,
        val format: AudioFormat,
        val settings: SoundStudioSettings,
        val description: String,
        private val binaural: BinauralFir?
    ) {
        private val graphicFilters = Array(10) { BiquadFilter() }
        private val parametricFilters = Array(3) { BiquadFilter() }
        private val bassShelf = BiquadFilter()
        private val vocalPeak = BiquadFilter()
        private val spatial = LayaSpatialProcessor()
        private val dynamics = DynamicsProcessor()

        private var gainLeft = 1.0
        private var gainRight = 1.0
        val output = FloatArray(format.channelCount)
        val enabled = settings.hasAnyActiveProcessing
        val gainReductionDb: Float get() = dynamics.lastGainReductionDb
        private var binauralFade = -1
        val runsBinaural: Boolean get() = binaural != null && binauralFade != 0
        val latencyMs: Float get() = if (runsBinaural) (binaural?.delayFrames ?: 0) * 1000f / format.sampleRate else 0f
        val activeDescription: String get() = if (binaural != null && !runsBinaural) {
            description.replace("Measured binaural FIR", "Adaptive stereo fallback (processing budget)")
        } else description

        fun fallBackFromBinaural() {
            if (binaural != null && binauralFade < 0) binauralFade = (format.sampleRate / 100).coerceAtLeast(1)
        }

        init { if (enabled) configure(settings, format.sampleRate) }

        private fun configure(s: SoundStudioSettings, sampleRateHz: Int) {
            val eqActive = !s.pureMode && s.graphicEqEnabled
            for (i in 0 until 10) {
                val gain = s.graphicBandsDb.getOrElse(i) { 0f }
                graphicFilters[i].configure(BiquadType.PEAKING, GRAPHIC_BAND_FREQS_HZ[i].toFloat(), gain, 1.4f, sampleRateHz, eqActive)
            }
            val paramActive = !s.pureMode && s.parametricEnabled
            for (i in 0 until 3) {
                val band = s.parametricBands.getOrNull(i)
                if (band != null) {
                    parametricFilters[i].configure(band.type, band.frequencyHz, band.gainDb, band.q, sampleRateHz, paramActive && band.enabled)
                } else {
                    parametricFilters[i].configure(BiquadType.PEAKING, 1000f, 0f, 1f, sampleRateHz, false)
                }
            }
            bassShelf.configure(BiquadType.LOW_SHELF, 105f, s.bassGainDb, 0.75f, sampleRateHz, !s.pureMode && kotlin.math.abs(s.bassGainDb) >= 0.05f)
            vocalPeak.configure(BiquadType.PEAKING, 2400f, s.vocalGainDb, 0.85f, sampleRateHz, !s.pureMode && kotlin.math.abs(s.vocalGainDb) >= 0.05f)

            spatial.configureSampleRate(sampleRateHz)
            spatial.configure(
                enabled = s.hasSpatialProcessing,
                profile = s.spatialProfile,
                immersion = s.spatialImmersion,
                widthOverride = s.spatialWidth,
                crossfeedOverride = if (binaural != null) 0f else s.spatialCrossfeed,
                ambienceOverride = s.spatialAmbience,
                virtualDistance = s.virtualDistance,
                roomSize = s.roomSize,
                center = s.centerPreservation
            )

            dynamics.configureCompressor(
                enabled = !s.pureMode && s.compressorEnabled,
                thresholdDb = s.compressorThresholdDb,
                ratio = s.compressorRatio,
                attackMs = s.compressorAttackMs,
                releaseMs = s.compressorReleaseMs,
                makeupGainDb = s.compressorMakeupDb
            )
            dynamics.configureLimiter(enabled = !s.pureMode && s.limiterEnabled, ceilingDb = s.limiterCeilingDb)
            dynamics.prepareSampleRate(sampleRateHz)

            val normDb = if (!s.pureMode && s.normalizationEnabled) {
                val offset = (s.normalizationTargetLufs - (-14f)).coerceIn(-6f, 4f)
                (config.normalizationDb + offset).coerceIn(-12f, 4f)
            } else 0f
            val baseDb = if (s.pureMode) 0f else (s.preampDb + s.loudnessGainDb + normDb).coerceIn(-18f, 12f)
            val baseLin = 10.0.pow(baseDb.toDouble() / 20.0)
            val bal = if (s.pureMode) 0f else s.balance.coerceIn(-1f, 1f)
            gainLeft = baseLin * (if (bal > 0f) (1.0 - bal) else 1.0)
            gainRight = baseLin * (if (bal < 0f) (1.0 + bal) else 1.0)

        }

        fun process(input: FloatArray): FloatArray {
            if (!enabled) return input
            for (channel in output.indices) {
                val gain = when (channel) {
                    0 -> gainLeft
                    1 -> gainRight
                    else -> (gainLeft + gainRight) * 0.5
                }
                var sample = input[channel] * gain
                for (filter in graphicFilters) sample = filter.processSample(channel, sample)
                for (filter in parametricFilters) sample = filter.processSample(channel, sample)
                sample = bassShelf.processSample(channel, sample)
                sample = vocalPeak.processSample(channel, sample)
                output[channel] = if (sample.isFinite()) sample.toFloat() else 0f
            }
            if (output.size == 2) {
                spatial.processStereo(output)
                if (binaural != null && binauralFade != 0) {
                    val directLeft = output[0]
                    val directRight = output[1]
                    binaural.process(output)
                    if (binauralFade > 0) {
                        val weight = binauralFade.toFloat() / (format.sampleRate / 100).coerceAtLeast(1)
                        output[0] = directLeft + (output[0] - directLeft) * weight
                        output[1] = directRight + (output[1] - directRight) * weight
                        binauralFade--
                    }
                }
            }
            dynamics.processFrame(output, output.size, format.sampleRate)
            return output
        }

        fun reset() {
            for (filter in graphicFilters) filter.reset()
            for (filter in parametricFilters) filter.reset()
            bassShelf.reset()
            vocalPeak.reset()
            spatial.reset()
            binaural?.reset()
            dynamics.reset()
        }
    }

    fun buildChainDescription(s: SoundStudioSettings, spatialBackend: String = s.spatialMode.label): String {
        if (!s.hasAnyActiveProcessing) return "Pure Bypass"
        return buildList {
            add("Input")
            if (kotlin.math.abs(s.preampDb) >= 0.05f || kotlin.math.abs(s.balance) >= 0.02f) add("Preamp/Bal")
            if (s.graphicEqEnabled || s.parametricEnabled || kotlin.math.abs(s.bassGainDb) >= 0.05f || kotlin.math.abs(s.vocalGainDb) >= 0.05f) add("EQ")
            if (s.hasSpatialProcessing) add(spatialBackend)
            if (s.compressorEnabled || s.loudnessGainDb >= 0.1f || s.normalizationEnabled) add("Dynamics")
            if (s.limiterEnabled) add("Limiter")
            add("Output")
        }.joinToString(" -> ")
    }

    fun computeCombinedMagnitudeDb(freqHz: Double, sampleRateHz: Int = 48_000): Double =
        computeFrequencyCurveDb(doubleArrayOf(freqHz), sampleRateHz, configuration.settings)[0].toDouble()

    fun computeFrequencyCurveDb(
        frequenciesHz: DoubleArray,
        sampleRateHz: Int = 48_000,
        settings: SoundStudioSettings
    ): FloatArray {
        val out = FloatArray(frequenciesHz.size)
        if (settings.pureMode) return out
        val sr = sampleRateHz.coerceAtLeast(8_000)
        val gFilters = Array(10) { idx ->
            BiquadFilter().apply {
                configure(
                    BiquadType.PEAKING,
                    GRAPHIC_BAND_FREQS_HZ[idx].toFloat(),
                    settings.graphicBandsDb.getOrElse(idx) { 0f },
                    1.4f,
                    sr,
                    settings.graphicEqEnabled
                )
            }
        }
        val pFilters = Array(3) { idx ->
            val band = settings.parametricBands.getOrNull(idx)
            BiquadFilter().apply {
                if (band != null) {
                    configure(band.type, band.frequencyHz, band.gainDb, band.q, sr, settings.parametricEnabled && band.enabled)
                }
            }
        }
        val bFilter = BiquadFilter().apply {
            configure(BiquadType.LOW_SHELF, 105f, settings.bassGainDb, 0.75f, sr, kotlin.math.abs(settings.bassGainDb) >= 0.05f)
        }
        val vFilter = BiquadFilter().apply {
            configure(BiquadType.PEAKING, 2400f, settings.vocalGainDb, 0.85f, sr, kotlin.math.abs(settings.vocalGainDb) >= 0.05f)
        }
        for (i in frequenciesHz.indices) {
            val f = frequenciesHz[i]
            var db = 0.0
            for (g in gFilters) db += g.magnitudeDb(f, sr)
            for (p in pFilters) db += p.magnitudeDb(f, sr)
            db += bFilter.magnitudeDb(f, sr)
            db += vFilter.magnitudeDb(f, sr)
            out[i] = db.toFloat()
        }
        return out
    }

    @Synchronized
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) ||
            inputAudioFormat.channelCount !in 1..8 || inputAudioFormat.sampleRate <= 0
        ) throw UnhandledAudioFormatException(inputAudioFormat)
        preparationFormat = inputAudioFormat
        pending.set(prepare(configuration, inputAudioFormat))
        return inputAudioFormat
    }

    private fun applyPending(crossfade: Boolean) {
        if (fadeRemaining > 0) return
        val next = pending.get() ?: return
        if (next.format != inputAudioFormat || !pending.compareAndSet(next, null)) return
        val old = active
        active = next
        binauralOverruns = 0
        if (crossfade && old != null && old.format == next.format && (old.enabled || next.enabled)) {
            fadingFrom = old
            fadeLength = (next.format.sampleRate / 100).coerceAtLeast(1)
            fadeRemaining = fadeLength
        }
        clearMeters()
        _telemetry.value = AudioTelemetry(
            sampleRateHz = next.format.sampleRate,
            channelCount = next.format.channelCount,
            encoding = next.format.encoding,
            activeDspPath = if (fadeRemaining > 0) "DSP transition" else next.description,
            estimatedDspLatencyMs = next.latencyMs
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val channels = format.channelCount
        val isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        val frameSize = format.bytesPerFrame
        val frames = inputBuffer.remaining() / frameSize
        if (frames <= 0) return

        applyPending(crossfade = true)
        val current = active?.takeIf { it.format == format }
        val wasTransitioning = fadeRemaining > 0
        val output = replaceOutputBuffer(frames * frameSize)
        val timedBinaural = current?.runsBinaural == true
        val startedNs = if (timedBinaural) System.nanoTime() else 0L
        for (frame in 0 until frames) {
            if (current == null || !current.enabled && fadeRemaining == 0) {
                val limit = inputBuffer.limit()
                inputBuffer.limit(inputBuffer.position() + (frames - frame) * frameSize)
                output.put(inputBuffer)
                inputBuffer.limit(limit)
                break
            }
            for (channel in 0 until channels) {
                val sample = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
                dry[channel] = sample
                meterInPeak = max(meterInPeak, abs(sample.toDouble()))
            }
            val target = current.process(dry)
            val source = fadingFrom?.process(dry) ?: target
            val oldWeight = fadeRemaining.toFloat() / fadeLength
            for (channel in 0 until channels) {
                val sample = target[channel] + (source[channel] - target[channel]) * oldWeight
                meterOutPeak = max(meterOutPeak, abs(sample.toDouble()))
                if (isFloat) {
                    output.putFloat(sample)
                } else {
                    val pcm = kotlin.math.round(sample * 32768f).toInt().coerceIn(-32768, 32767)
                    output.putShort(pcm.toShort())
                }
            }
            if (fadeRemaining > 0 && --fadeRemaining == 0) fadingFrom = null
            meterCounter++
        }
        if (timedBinaural && current != null) {
            val audioDurationNs = frames * 1_000_000_000L / format.sampleRate
            if (frames >= 128 && System.nanoTime() - startedNs > audioDurationNs * 0.85) {
                if (++binauralOverruns == 6) current.fallBackFromBinaural()
            } else {
                binauralOverruns = 0
            }
        }
        if (current != null && (wasTransitioning && fadeRemaining == 0 || timedBinaural && !current.runsBinaural)) {
            _telemetry.value = _telemetry.value.copy(
                activeDspPath = current.activeDescription,
                estimatedDspLatencyMs = current.latencyMs
            )
        }
        if (current?.enabled != true && fadeRemaining == 0) {
            clearMeters()
        } else if (meterCounter >= format.sampleRate / 15) {
            _telemetry.value = _telemetry.value.copy(
                inputPeakDb = DynamicsProcessor.linearToDb(meterInPeak),
                outputPeakDb = DynamicsProcessor.linearToDb(meterOutPeak),
                gainReductionDb = current?.gainReductionDb ?: 0f
            )
            clearMeters()
        }
        output.flip()
    }

    fun processTestBuffer(samples: FloatArray, channelCount: Int, sampleRateHz: Int) {
        val prepared = prepare(configuration, AudioFormat(sampleRateHz, channelCount, C.ENCODING_PCM_FLOAT))
        if (!prepared.enabled) return
        val input = FloatArray(channelCount)
        for (offset in 0..samples.size - channelCount step channelCount) {
            samples.copyInto(input, 0, offset, offset + channelCount)
            prepared.process(input).copyInto(samples, offset)
        }
    }

    private fun clearMeters() {
        meterInPeak = 0.0
        meterOutPeak = 0.0
        meterCounter = 0
    }

    override fun onFlush() {
        fadingFrom = null
        fadeRemaining = 0
        applyPending(crossfade = false)
        active?.reset()
        clearMeters()
        active?.let { prepared ->
            _telemetry.value = AudioTelemetry(
                sampleRateHz = prepared.format.sampleRate,
                channelCount = prepared.format.channelCount,
                encoding = prepared.format.encoding,
                activeDspPath = prepared.activeDescription,
                estimatedDspLatencyMs = prepared.latencyMs
            )
        }
    }

    @Synchronized
    override fun onReset() {
        preparationFormat = AudioFormat.NOT_SET
        pending.set(null)
        active = null
        fadingFrom = null
        fadeRemaining = 0
        clearMeters()
        _telemetry.value = AudioTelemetry()
    }
}
