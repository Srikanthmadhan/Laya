package com.example.laya.ui.player

import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.laya.playback.audiofx.EqualizerManager

@Composable
internal fun AudioEffectsDialog(equalizer: EqualizerManager, dismiss: () -> Unit) {
    val bands by equalizer.bands.collectAsStateWithLifecycle()
    val enabled by equalizer.isEnabled.collectAsStateWithLifecycle()
    val session by equalizer.session.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showWave by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        showWave = granted
        permissionDenied = !granted
    }

    AlertDialog(onDismissRequest = dismiss, title = { Text("Audio effects") }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (bands.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Equalizer", Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = equalizer::setEnabled)
                }
                if (enabled) bands.forEach { band ->
                    if (band.maxLevelMilliBels > band.minLevelMilliBels) {
                        Text("${band.centerFreqHz} Hz", style = MaterialTheme.typography.labelMedium)
                        Slider(value = band.currentLevelMilliBels.toFloat().coerceIn(
                            band.minLevelMilliBels.toFloat(), band.maxLevelMilliBels.toFloat()
                        ), onValueChange = { equalizer.setBandLevel(band.bandIndex, it.toInt().toShort()) },
                            valueRange = band.minLevelMilliBels.toFloat()..band.maxLevelMilliBels.toFloat())
                    }
                }
            }
            if (session > 0) {
                TextButton(onClick = {
                    if (showWave) showWave = false
                    else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        permissionDenied = false
                        showWave = true
                    } else permission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(if (showWave) "Hide waveform" else "Show waveform") }
                if (permissionDenied) Text("Android needs audio permission to draw the current playback waveform.")
                if (showWave) PlaybackWaveform(session)
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("Done") } })
}

@Composable
internal fun PlaybackWaveform(session: Int) {
    val samples = remember(session) { mutableStateOf(ByteArray(0)) }
    var available by remember(session) { mutableStateOf(true) }
    LifecycleStartEffect(session) {
        var effect: Visualizer? = null
        try {
            val visualizer = Visualizer(session)
            effect = visualizer
            val captureRange = Visualizer.getCaptureSizeRange()
            visualizer.captureSize = 256.coerceIn(captureRange.first(), captureRange.last())
            val result = visualizer.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(instance: Visualizer, waveform: ByteArray, samplingRate: Int) {
                    if (effect === instance) samples.value = waveform.copyOf()
                }

                override fun onFftDataCapture(instance: Visualizer, fft: ByteArray, samplingRate: Int) = Unit
            }, minOf(10_000, Visualizer.getMaxCaptureRate()), true, false)
            if (result != Visualizer.SUCCESS || visualizer.setEnabled(true) != Visualizer.SUCCESS) {
                available = false
            } else available = true
        } catch (_: RuntimeException) {
            available = false
        }
        if (!available) {
            runCatching { effect?.release() }
            effect = null
        }
        onStopOrDispose {
            val old = effect
            effect = null
            runCatching { old?.release() }
            samples.value = ByteArray(0)
        }
    }
    if (!available) {
        Text("Waveform capture is unavailable for this audio output.")
        return
    }
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(62.dp)) {
        val waveform = samples.value
        val center = size.height / 2
        if (waveform.size < 2) {
            drawLine(ink.copy(alpha = 0.3f), Offset(0f, center), Offset(size.width, center))
        } else {
            val step = size.width / (waveform.size - 1)
            fun point(index: Int) = Offset(index * step, center + ((waveform[index].toInt() and 255) - 128) * center / 128)
            for (index in 1 until waveform.size) drawLine(ink, point(index - 1), point(index), 1.5.dp.toPx())
        }
    }
}
