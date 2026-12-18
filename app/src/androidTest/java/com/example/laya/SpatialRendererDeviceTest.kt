package com.example.laya

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.SoundStudioSettings
import com.example.laya.playback.audiofx.SpatialMode
import com.example.laya.playback.audiofx.SpatialProfile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpatialRendererDeviceTest {
    @Test
    fun pcmOutputReportsTheActualRouteAndUnderruns() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val rate = 48_000
        val encoding = android.media.AudioFormat.ENCODING_PCM_16BIT
        val channels = android.media.AudioFormat.CHANNEL_OUT_STEREO
        val bufferBytes = maxOf(rate * 4 / 10, android.media.AudioTrack.getMinBufferSize(rate, channels, encoding))
        val track = android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                .build())
            .setAudioFormat(android.media.AudioFormat.Builder()
                .setEncoding(encoding).setChannelMask(channels).setSampleRate(rate).build())
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(android.media.AudioTrack.MODE_STREAM)
            .build()
        try {
            assertTrue(track.state == android.media.AudioTrack.STATE_INITIALIZED)
            assertTrue(track.setVolume(0f) == android.media.AudioTrack.SUCCESS)
            val pcm = ShortArray(bufferBytes / 2)
            assertTrue(track.write(pcm, 0, pcm.size, android.media.AudioTrack.WRITE_NON_BLOCKING) > 0)
            val initialUnderruns = track.underrunCount
            track.play()
            repeat(12) {
                assertTrue(track.write(pcm, 0, pcm.size, android.media.AudioTrack.WRITE_BLOCKING) == pcm.size)
            }
            val device = track.routedDevice
            instrumentation.sendStatus(2, Bundle().apply {
                putString("stream", "\nSilent 48 kHz PCM output: route type ${device?.type}, " +
                    "underruns ${track.underrunCount - initialUnderruns}\n")
            })
            assertTrue("The playing AudioTrack should report its actual routed device", device != null)
        } finally {
            track.release()
        }
    }

    @Test
    fun measuredPcmRenderingBudget() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val processor = LayaAudioProcessor()
        assertTrue(instrumentation.targetContext.assets.open("hrir/sadie-d1.bin").use(processor::loadMeasuredHrir))
        processor.updateSettings(SoundStudioSettings(
            pureMode = false,
            spatialEnabled = true,
            spatialProfile = SpatialProfile.STUDIO,
            spatialMode = SpatialMode.BINAURAL,
            spatialAmbience = 0f,
            spatialImmersion = 1f
        ))
        for (rate in intArrayOf(48_000, 96_000)) {
            processor.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_FLOAT))
            processor.flush()
            val frames = rate / 50
            val input = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
            repeat(frames) { frame ->
                input.putFloat((0.35 * sin(2 * PI * 500 * frame / rate)).toFloat())
                input.putFloat((0.28 * sin(2 * PI * 850 * frame / rate)).toFloat())
            }
            repeat(20) {
                input.flip()
                processor.queueInput(input)
                processor.output.position(input.limit())
            }
            val beforeAllocated = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
            val startedCpu = Debug.threadCpuTimeNanos()
            val startedWall = SystemClock.elapsedRealtimeNanos()
            repeat(100) {
                input.flip()
                processor.queueInput(input)
                processor.output.position(input.limit())
            }
            val wallMs = (SystemClock.elapsedRealtimeNanos() - startedWall) / 1_000_000.0
            val cpuMs = (Debug.threadCpuTimeNanos() - startedCpu) / 1_000_000.0
            val afterAllocated = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
            val allocated = if (beforeAllocated != null && afterAllocated != null) {
                afterAllocated - beforeAllocated
            } else null
            val telemetry = processor.telemetry.value
            instrumentation.sendStatus(2, Bundle().apply {
                putString(
                    "stream",
                    "\n$rate Hz, 2 s PCM: CPU $cpuMs ms, elapsed $wallMs ms, " +
                        "process allocated bytes $allocated, path ${telemetry.activeDspPath}, " +
                        "DSP delay ${telemetry.estimatedDspLatencyMs} ms\n"
                )
            })
            assertTrue(telemetry.sampleRateHz == rate)
            assertTrue(telemetry.activeDspPath.contains("Measured binaural FIR") ||
                telemetry.activeDspPath.contains("processing budget"))
        }
    }
}
