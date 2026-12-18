package com.example.laya.ui.soundstudio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.laya.playback.audiofx.BiquadType
import com.example.laya.playback.audiofx.BuiltInSoundPresets
import com.example.laya.playback.audiofx.CustomSoundPreset
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.OutputRoute
import com.example.laya.playback.audiofx.ParametricBandConfig
import com.example.laya.playback.audiofx.SoundStudioManager
import com.example.laya.playback.audiofx.SoundStudioSettings
import com.example.laya.playback.audiofx.SpatialMode
import com.example.laya.playback.audiofx.SpatialProfile
import com.example.laya.ui.player.PlaybackWaveform
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SoundStudioScreen(
    soundStudioManager: SoundStudioManager,
    audioProcessor: LayaAudioProcessor,
    audioSessionId: Int,
    onBackClick: () -> Unit
) {
    val state by soundStudioManager.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    val telemetry = state.telemetry
    val capabilities = state.capabilities
    val context = LocalContext.current

    var showCreatePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var renamingPreset by remember { mutableStateOf<CustomSoundPreset?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showWaveform by remember { mutableStateOf(false) }
    var micPermissionDenied by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionDenied = !granted
        if (granted) showWaveform = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Sound Studio", fontWeight = FontWeight.Bold)
                        Text(
                            text = "${capabilities.activeRoute.label} (${capabilities.deviceName})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("sound-studio-back")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    FilterChip(
                        selected = state.bypassActive,
                        onClick = { soundStudioManager.setBypassActive(!state.bypassActive) },
                        label = { Text(if (state.bypassActive) "Bypassed" else "A/B Bypass") },
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .testTag("sound-studio-bypass")
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Active signal path + Pure mode card
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio effects",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (telemetry.sampleRateHz > 0) "PCM processing" else "Configured processing",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (telemetry.sampleRateHz > 0) telemetry.activeDspPath else state.chainSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val formatBadge = if (telemetry.sampleRateHz > 0) {
                            val delay = String.format(Locale.US, "%.2f", telemetry.estimatedDspLatencyMs)
                            "${telemetry.sampleRateHz} Hz / ${telemetry.channelCount} input channels / ~${delay} ms DSP delay"
                        } else {
                            "Waiting for PCM input"
                        }
                        Text(
                            text = formatBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.pureMode,
                        onCheckedChange = { soundStudioManager.setPureMode(it) },
                        modifier = Modifier.testTag("sound-studio-pure")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    text = "Output Route Profiles (per-route saved state)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutputRoute.entries.forEach { route ->
                        val isPhysical = route == capabilities.activeRoute
                        val label = if (isPhysical) "${route.label} • Profile in use" else route.label
                        FilterChip(
                            selected = state.selectedRoute == route,
                            onClick = {
                                soundStudioManager.selectRouteForEditing(
                                    route = route,
                                    followHardware = isPhysical
                                )
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("route-chip-${route.key}")
                        )
                    }
                }
            }

            // Combined Frequency Response Curve
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Frequency Response Curve",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "20 Hz – 20 kHz • ±15 dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                FrequencyResponseGraph(
                    settings = if (state.bypassActive) settings.copy(pureMode = true) else settings,
                    sampleRateHz = telemetry.sampleRateHz.takeIf { it > 0 } ?: 48_000,
                    audioProcessor = audioProcessor
                )
            }

            // Built-in & Custom Presets
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Presets (${state.selectedRoute.label})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { soundStudioManager.resetSelectedRouteProfile() },
                            modifier = Modifier.testTag("reset-route-profile")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reset")
                        }
                        TextButton(
                            onClick = {
                                newPresetName = ""
                                showCreatePresetDialog = true
                            },
                            modifier = Modifier.testTag("create-custom-preset")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save")
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BuiltInSoundPresets.all.forEach { preset ->
                        FilterChip(
                            selected = state.activePresetId == preset.id,
                            onClick = { soundStudioManager.applyPreset(preset.id) },
                            label = { Text(preset.name) },
                            modifier = Modifier.testTag("preset-${preset.id}")
                        )
                    }
                    state.customPresets.forEach { custom ->
                        FilterChip(
                            selected = state.activePresetId == custom.id,
                            onClick = { soundStudioManager.applyPreset(custom.id) },
                            label = { Text(custom.name) },
                            trailingIcon = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            renamingPreset = custom
                                            renameText = custom.name
                                        },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Rename preset", modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(
                                        onClick = { soundStudioManager.deleteCustomPreset(custom.id) },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete preset", modifier = Modifier.size(14.dp))
                                    }
                                }
                            },
                            modifier = Modifier.testTag("custom-preset-${custom.name}")
                        )
                    }
                }
            }

            // 10-Band Graphic Equalizer
            StudioCard {
                SectionSwitchHeader(
                    title = "10-Band Graphic EQ",
                    subtitle = "31 Hz – 16 kHz peaking filters (-12 to +12 dB)",
                    checked = !settings.pureMode && settings.graphicEqEnabled,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { it.copy(graphicEqEnabled = enabled) }
                    },
                    testTag = "toggle-graphic-eq"
                )
                Spacer(Modifier.height(6.dp))
                LayaAudioProcessor.GRAPHIC_BAND_FREQS_HZ.forEachIndexed { index, freqHz ->
                    val bandDb = settings.graphicBandsDb.getOrElse(index) { 0f }
                    val freqLabel = if (freqHz >= 1000) "${freqHz / 1000} kHz" else "$freqHz Hz"
                    LabeledSlider(
                        label = freqLabel,
                        valueText = formatDb(bandDb),
                        value = bandDb,
                        valueRange = -12f..12f,
                        onValueChange = { nextDb ->
                            soundStudioManager.updateSettings { prev ->
                                val nextBands = prev.graphicBandsDb.toMutableList()
                                while (nextBands.size < 10) nextBands.add(0f)
                                nextBands[index] = (nextDb * 2f).roundToInt() / 2f
                                prev.copy(graphicEqEnabled = true, graphicBandsDb = nextBands)
                            }
                        }
                    )
                }
            }

            // 3-Band Parametric EQ
            StudioCard {
                SectionSwitchHeader(
                    title = "3-Band Parametric EQ",
                    subtitle = "Adjustable Low Shelf, Peaking & High Shelf bands",
                    checked = !settings.pureMode && settings.parametricEnabled,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { it.copy(parametricEnabled = enabled) }
                    },
                    testTag = "toggle-parametric-eq"
                )
                Spacer(Modifier.height(8.dp))
                settings.parametricBands.forEachIndexed { idx, band ->
                    ParametricBandEditor(
                        index = idx,
                        band = band,
                        onBandChange = { updated ->
                            soundStudioManager.updateSettings { prev ->
                                val list = prev.parametricBands.toMutableList()
                                list[idx] = updated
                                prev.copy(parametricEnabled = true, parametricBands = list)
                            }
                        }
                    )
                    if (idx < settings.parametricBands.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    }
                }
            }

            // Tone, Preamp, Balance, Normalization
            StudioCard {
                Text(
                    text = "Preamp, Balance & Tone",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                LabeledSlider(
                    label = "Preamp",
                    valueText = formatDb(settings.preampDb),
                    value = settings.preampDb,
                    valueRange = -12f..6f,
                    onValueChange = { v -> soundStudioManager.updateSettings { it.copy(preampDb = v) } }
                )
                LabeledSlider(
                    label = "L / R Balance",
                    valueText = when {
                        settings.balance < -0.04f -> "L ${(kotlin.math.abs(settings.balance) * 100).roundToInt()}%"
                        settings.balance > 0.04f -> "R ${(settings.balance * 100).roundToInt()}%"
                        else -> "Center"
                    },
                    value = settings.balance,
                    valueRange = -1f..1f,
                    onValueChange = { v -> soundStudioManager.updateSettings { it.copy(balance = v) } }
                )
                LabeledSlider(
                    label = "Bass Shelf (105 Hz)",
                    valueText = formatDb(settings.bassGainDb),
                    value = settings.bassGainDb,
                    valueRange = 0f..9f,
                    onValueChange = { v -> soundStudioManager.updateSettings { it.copy(bassGainDb = v) } }
                )
                LabeledSlider(
                    label = "Vocal Presence (2.4 kHz)",
                    valueText = formatDb(settings.vocalGainDb),
                    value = settings.vocalGainDb,
                    valueRange = -3f..6f,
                    onValueChange = { v -> soundStudioManager.updateSettings { it.copy(vocalGainDb = v) } }
                )
                LabeledSlider(
                    label = "Loudness Trim",
                    valueText = formatDb(settings.loudnessGainDb),
                    value = settings.loudnessGainDb,
                    valueRange = 0f..6f,
                    onValueChange = { v -> soundStudioManager.updateSettings { it.copy(loudnessGainDb = v) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SectionSwitchHeader(
                    title = "Track Normalization Target",
                    subtitle = "Applies measured track gain when ReplayGain/LUFS metadata is available",
                    checked = !settings.pureMode && settings.normalizationEnabled,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { it.copy(normalizationEnabled = enabled) }
                    },
                    testTag = "toggle-normalization"
                )
                if (settings.normalizationEnabled) {
                    LabeledSlider(
                        label = "Target Loudness",
                        valueText = "${settings.normalizationTargetLufs.roundToInt()} LUFS",
                        value = settings.normalizationTargetLufs,
                        valueRange = -18f..-10f,
                        onValueChange = { v ->
                            soundStudioManager.updateSettings {
                                it.copy(normalizationEnabled = true, normalizationTargetLufs = v)
                            }
                        }
                    )
                }
            }

            // Dynamics: Compressor + Limiter
            StudioCard {
                SectionSwitchHeader(
                    title = "Dynamics Compressor",
                    subtitle = "Stereo-linked RMS/peak envelope control",
                    checked = !settings.pureMode && settings.compressorEnabled,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { it.copy(compressorEnabled = enabled) }
                    },
                    testTag = "toggle-compressor"
                )
                LabeledSlider(
                    label = "Threshold",
                    valueText = "${settings.compressorThresholdDb.roundToInt()} dBFS",
                    value = settings.compressorThresholdDb,
                    valueRange = -36f..-4f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { it.copy(compressorEnabled = true, compressorThresholdDb = v) }
                    }
                )
                LabeledSlider(
                    label = "Ratio",
                    valueText = String.format(Locale.US, "%.1f:1", settings.compressorRatio),
                    value = settings.compressorRatio,
                    valueRange = 1.2f..8f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { it.copy(compressorEnabled = true, compressorRatio = v) }
                    }
                )
                LabeledSlider(
                    label = "Attack / Release",
                    valueText = "${settings.compressorAttackMs.roundToInt()} ms / ${settings.compressorReleaseMs.roundToInt()} ms",
                    value = settings.compressorAttackMs,
                    valueRange = 2f..60f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { it.copy(compressorEnabled = true, compressorAttackMs = v) }
                    }
                )
                LabeledSlider(
                    label = "Makeup Gain",
                    valueText = formatDb(settings.compressorMakeupDb),
                    value = settings.compressorMakeupDb,
                    valueRange = 0f..9f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { it.copy(compressorEnabled = true, compressorMakeupDb = v) }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SectionSwitchHeader(
                    title = "Peak Safety Limiter",
                    subtitle = "Prevents digital clipping when EQ boosts are applied",
                    checked = !settings.pureMode && settings.limiterEnabled,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { it.copy(limiterEnabled = enabled) }
                    },
                    testTag = "toggle-limiter"
                )
                LabeledSlider(
                    label = "Limiter Ceiling",
                    valueText = String.format(Locale.US, "%.1f dBFS", settings.limiterCeilingDb),
                    value = settings.limiterCeilingDb,
                    valueRange = -6f..-0.1f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { it.copy(limiterEnabled = true, limiterCeilingDb = v) }
                    }
                )
            }

            // Laya Spatial & Native Capability Report
            StudioCard {
                SectionSwitchHeader(
                    title = "Laya Spatial",
                    subtitle = "Stereo processing and virtual room reflections",
                    checked = !settings.pureMode && settings.spatialEnabled && settings.spatialProfile != SpatialProfile.OFF,
                    onCheckedChange = { enabled ->
                        soundStudioManager.updateSettings { prev ->
                            val nextProfile = if (enabled && prev.spatialProfile == SpatialProfile.OFF) {
                                SpatialProfile.WIDE
                            } else {
                                prev.spatialProfile
                            }
                            prev.copy(spatialEnabled = enabled, spatialProfile = nextProfile)
                        }
                    },
                    testTag = "toggle-spatial"
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpatialProfile.entries.forEach { profile ->
                        FilterChip(
                            selected = settings.spatialProfile == profile,
                            onClick = {
                                soundStudioManager.updateSettings { prev ->
                                    prev.copy(
                                        spatialEnabled = profile != SpatialProfile.OFF,
                                        spatialProfile = profile
                                    )
                                }
                            },
                            label = { Text(profile.label) },
                            modifier = Modifier.testTag("spatial-profile-${profile.name.lowercase()}")
                        )
                    }
                }
                LabeledSlider(
                    label = "Immersion",
                    valueText = "${(settings.spatialImmersion * 100).roundToInt()}%",
                    value = settings.spatialImmersion,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        soundStudioManager.updateSettings { prev ->
                            val profile = if (prev.spatialProfile == SpatialProfile.OFF) SpatialProfile.WIDE else prev.spatialProfile
                            prev.copy(spatialEnabled = true, spatialProfile = profile, spatialImmersion = v)
                        }
                    }
                )
                if (settings.spatialEnabled && settings.spatialProfile != SpatialProfile.OFF) {
                    val headphoneProfile = state.selectedRoute == OutputRoute.WIRED || state.selectedRoute == OutputRoute.USB_DAC
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpatialMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.spatialMode == mode,
                                enabled = mode == SpatialMode.ADAPTIVE || headphoneProfile && state.measuredHrirLoaded,
                                onClick = { soundStudioManager.updateSettings { it.copy(spatialMode = mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    val width = settings.spatialWidth ?: settings.spatialProfile.width
                    val crossfeed = settings.spatialCrossfeed ?: settings.spatialProfile.crossfeed
                    val ambience = settings.spatialAmbience ?: settings.spatialProfile.roomMix
                    LabeledSlider("Stereo width", "${(width * 100).roundToInt()}%", width, 0.5f..1.75f) { value ->
                        soundStudioManager.updateSettings { it.copy(spatialWidth = value) }
                    }
                    if (headphoneProfile && settings.spatialMode == SpatialMode.BINAURAL) {
                        LabeledSlider("Virtual speaker angle", "${settings.speakerAngle.roundToInt()} degrees", settings.speakerAngle, 15f..60f) { value ->
                            soundStudioManager.updateSettings { it.copy(speakerAngle = value) }
                        }
                    } else if (state.selectedRoute != OutputRoute.SPEAKER) {
                        LabeledSlider("Crossfeed", "${(crossfeed * 100).roundToInt()}%", crossfeed, 0f..0.45f) { value ->
                            soundStudioManager.updateSettings { it.copy(spatialCrossfeed = value) }
                        }
                    }
                    LabeledSlider("Room ambience", "${(ambience * 100).roundToInt()}%", ambience, 0f..0.30f) { value ->
                        soundStudioManager.updateSettings { it.copy(spatialAmbience = value) }
                    }
                    LabeledSlider("Room size", "${(settings.roomSize * 100).roundToInt()}%", settings.roomSize, 0.5f..2f) { value ->
                        soundStudioManager.updateSettings { it.copy(roomSize = value) }
                    }
                    LabeledSlider("Virtual distance", String.format(Locale.US, "%.1f m", settings.virtualDistance), settings.virtualDistance, 0.5f..3f) { value ->
                        soundStudioManager.updateSettings { it.copy(virtualDistance = value) }
                    }
                    LabeledSlider("Center preservation", "${(settings.centerPreservation * 100).roundToInt()}%", settings.centerPreservation, 0f..1f) { value ->
                        soundStudioManager.updateSettings { it.copy(centerPreservation = value) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                IllustrativeSoundstageDiagram(
                    profile = if (settings.pureMode || !settings.spatialEnabled || state.bypassActive) SpatialProfile.OFF else settings.spatialProfile,
                    immersion = settings.spatialImmersion,
                    angle = settings.speakerAngle,
                    distance = settings.virtualDistance,
                    roomSize = settings.roomSize
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "Device Spatializer: ${if (capabilities.spatializerAvailable) "Available (${capabilities.spatializerImmersiveLevel})" else "Unavailable"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (capabilities.systemSpatializationEligible) {
                        "Android spatialization is enabled for this output format. Laya spatial processing is paused."
                    } else capabilities.spatializerReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (state.measuredHrirLoaded) {
                        "Experimental HRTF Binaural: SADIE II D1, wired and USB profiles at 44.1 to 96 kHz"
                    } else "Experimental HRTF Binaural: measured responses unavailable",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Live Meters & Opt-in Real Visualizer Waveform
            StudioCard {
                Text(
                    text = "Output Telemetry & Waveform",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "In: %.1f dBFS  •  Out: %.1f dBFS  •  Limiter GR: %.1f dB",
                        telemetry.inputPeakDb,
                        telemetry.outputPeakDb,
                        telemetry.gainReductionDb
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (audioSessionId > 0) {
                    OutlinedButton(
                        onClick = {
                            if (showWaveform) {
                                showWaveform = false
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    showWaveform = true
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        }
                    ) {
                        Text(if (showWaveform) "Hide Live Waveform" else "Show Live Waveform (Visualizer)")
                    }
                    if (micPermissionDenied) {
                        Text(
                            text = "Microphone/audio-capture permission is needed only to render the Android Visualizer waveform.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (showWaveform) {
                        Spacer(Modifier.height(8.dp))
                        PlaybackWaveform(session = audioSessionId)
                    }
                } else {
                    Text(
                        text = "Start playback to attach the real-time Android Visualizer waveform.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (showCreatePresetDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePresetDialog = false },
            title = { Text("Save Custom Preset") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.testTag("custom-preset-name-input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        soundStudioManager.createCustomPreset(newPresetName)
                        showCreatePresetDialog = false
                    },
                    enabled = newPresetName.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePresetDialog = false }) { Text("Cancel") }
            }
        )
    }

    renamingPreset?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingPreset = null },
            title = { Text("Rename Preset") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Preset name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        soundStudioManager.renameCustomPreset(target.id, renameText)
                        renamingPreset = null
                    },
                    enabled = renameText.isNotBlank()
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renamingPreset = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StudioCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            content = content
        )
    }
}

@Composable
private fun SectionSwitchHeader(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
private fun ParametricBandEditor(
    index: Int,
    band: ParametricBandConfig,
    onBandChange: (ParametricBandConfig) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Band ${index + 1}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf(BiquadType.LOW_SHELF to "Low Shelf", BiquadType.PEAKING to "Peak", BiquadType.HIGH_SHELF to "High Shelf").forEach { (type, label) ->
                    FilterChip(
                        selected = band.type == type,
                        onClick = { onBandChange(band.copy(type = type, enabled = true)) },
                        label = { Text(label) }
                    )
                }
                Switch(
                    checked = band.enabled,
                    onCheckedChange = { onBandChange(band.copy(enabled = it)) }
                )
            }
        }
        val logMin = ln(30.0).toFloat()
        val logMax = ln(16000.0).toFloat()
        val normFreq = ((ln(band.frequencyHz.toDouble().coerceIn(30.0, 16000.0)).toFloat() - logMin) / (logMax - logMin)).coerceIn(0f, 1f)
        LabeledSlider(
            label = "Frequency",
            valueText = if (band.frequencyHz >= 1000f) String.format(Locale.US, "%.1f kHz", band.frequencyHz / 1000f) else "${band.frequencyHz.roundToInt()} Hz",
            value = normFreq,
            valueRange = 0f..1f,
            onValueChange = { norm ->
                val hz = kotlin.math.exp((logMin + norm * (logMax - logMin)).toDouble()).toFloat()
                onBandChange(band.copy(frequencyHz = hz.coerceIn(30f, 16000f), enabled = true))
            }
        )
        LabeledSlider(
            label = "Gain",
            valueText = formatDb(band.gainDb),
            value = band.gainDb,
            valueRange = -12f..12f,
            onValueChange = { onBandChange(band.copy(gainDb = (it * 2f).roundToInt() / 2f, enabled = true)) }
        )
        LabeledSlider(
            label = "Q Factor",
            valueText = String.format(Locale.US, "%.2f", band.q),
            value = band.q,
            valueRange = 0.4f..4.0f,
            onValueChange = { onBandChange(band.copy(q = it, enabled = true)) }
        )
    }
}

@Composable
private fun FrequencyResponseGraph(
    settings: SoundStudioSettings,
    sampleRateHz: Int,
    audioProcessor: LayaAudioProcessor
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val zeroLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val points = remember(settings, sampleRateHz) {
        val count = 72
        val minLog = ln(20.0)
        val maxLog = ln(20_000.0)
        val freqs = DoubleArray(count) { idx ->
            val t = idx.toDouble() / (count - 1)
            kotlin.math.exp(minLog + t * (maxLog - minLog))
        }
        val magnitudes = audioProcessor.computeFrequencyCurveDb(freqs, sampleRateHz, settings)
        List(count) { idx ->
            val t = idx.toFloat() / (count - 1)
            t to magnitudes[idx].coerceIn(-15f, 15f)
        }
    }

    Box(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun dbToY(db: Float): Float = ((15f - db) / 30f) * h

            listOf(12f, 6f, 0f, -6f, -12f).forEach { db ->
                val y = dbToY(db)
                drawLine(
                    color = if (db == 0f) zeroLineColor else gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (db == 0f) 2f else 1f
                )
            }

            val minLog = ln(20.0)
            val maxLog = ln(20_000.0)
            listOf(31.0, 125.0, 500.0, 2000.0, 8000.0, 16000.0).forEach { freq ->
                val x = ((ln(freq) - minLog) / (maxLog - minLog)).toFloat() * w
                drawLine(color = gridColor, start = Offset(x, 0f), end = Offset(x, h), strokeWidth = 1f)
            }

            val path = Path()
            val fillPath = Path()
            points.forEachIndexed { idx, (tx, db) ->
                val x = tx * w
                val y = dbToY(db)
                if (idx == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, dbToY(0f))
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, dbToY(0f))
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent)
                )
            )
            drawPath(path = path, color = lineColor, style = Stroke(width = 4f))
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        listOf("31", "125", "500", "2k", "8k", "16k").forEach { label ->
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun IllustrativeSoundstageDiagram(
    profile: SpatialProfile,
    immersion: Float,
    angle: Float,
    distance: Float,
    roomSize: Float
) {
    val accent = MaterialTheme.colorScheme.primary
    val baseColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    val widthFactor = when (profile) {
        SpatialProfile.OFF -> 0.28f
        SpatialProfile.STUDIO -> 0.45f + 0.15f * immersion
        SpatialProfile.WIDE -> 0.55f + 0.32f * immersion
        SpatialProfile.CINEMA -> 0.60f + 0.35f * immersion
    }

    val stageWidth by animateFloatAsState(widthFactor, tween(200), label = "Stage width")
    val stageAngle by animateFloatAsState(angle, tween(200), label = "Speaker angle")
    val stageDistance by animateFloatAsState(distance, tween(200), label = "Listener distance")
    val stageRoomSize by animateFloatAsState(roomSize, tween(200), label = "Room size")

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(modifier = Modifier.fillMaxWidth().height(112.dp).clipToBounds()) {
            val span = minOf(size.width, size.height)
            val marker = span * 0.045f
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val radius = span * 0.46f * stageWidth * (stageRoomSize / 1.2f).coerceIn(0.45f, 1.1f)
            val speakerOffset = span * 0.42f * (stageAngle / 60f).coerceIn(0.25f, 1f)
            val speakerY = cy - span * (0.14f + 0.08f * stageDistance.coerceIn(0.5f, 3f))
            val listenerY = cy + span * 0.28f
            drawCircle(
                color = accent.copy(alpha = if (profile == SpatialProfile.OFF) 0.20f else 0.35f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                )
            )
            if (profile != SpatialProfile.OFF) {
                drawCircle(color = accent, radius = marker, center = Offset(cx - speakerOffset, speakerY))
                drawCircle(color = accent, radius = marker, center = Offset(cx + speakerOffset, speakerY))
            }
            drawCircle(color = baseColor, radius = marker, center = Offset(cx, listenerY))
        }
        Text(
            text = "Illustrative virtual speaker and listening positions",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatDb(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return if (rounded > 0f) {
        String.format(Locale.US, "+%.1f dB", rounded)
    } else {
        String.format(Locale.US, "%.1f dB", rounded)
    }
}
