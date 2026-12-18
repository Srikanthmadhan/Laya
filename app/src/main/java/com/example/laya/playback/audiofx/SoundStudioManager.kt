package com.example.laya.playback.audiofx

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.soundStudioDataStore: DataStore<Preferences> by preferencesDataStore(name = "laya_sound_studio")

data class BuiltInSoundPreset(
    val id: String,
    val name: String,
    val description: String,
    val settings: SoundStudioSettings
)

data class CustomSoundPreset(
    val id: String,
    val name: String,
    val settings: SoundStudioSettings
)

data class RouteSoundProfile(
    val route: OutputRoute,
    val presetId: String = BuiltInSoundPresets.PURE_ID,
    val settings: SoundStudioSettings = SoundStudioSettings()
)

data class SoundStudioUiState(
    val capabilities: AudioRouteCapabilities = AudioRouteCapabilities(),
    val selectedRoute: OutputRoute = OutputRoute.SPEAKER,
    val activePresetId: String = BuiltInSoundPresets.PURE_ID,
    val bypassActive: Boolean = false,
    val settings: SoundStudioSettings = SoundStudioSettings(),
    val customPresets: List<CustomSoundPreset> = emptyList(),
    val routeProfiles: Map<OutputRoute, RouteSoundProfile> = OutputRoute.entries.associateWith { RouteSoundProfile(it) },
    val telemetry: AudioTelemetry = AudioTelemetry(),
    val measuredHrirLoaded: Boolean = false,
    val chainSummary: String = "Pure Bypass (bit-exact passthrough)"
)

object BuiltInSoundPresets {
    const val PURE_ID = "pure"
    const val CUSTOM_ID = "custom"

    val all: List<BuiltInSoundPreset> = listOf(
        BuiltInSoundPreset(
            id = PURE_ID,
            name = "Pure",
            description = "Bit-exact bypass with all DSP disabled",
            settings = SoundStudioSettings(pureMode = true)
        ),
        BuiltInSoundPreset(
            id = "reference",
            name = "Reference",
            description = "Neutral EQ with 2 dB of headroom and sample-peak protection",
            settings = SoundStudioSettings(pureMode = false, preampDb = -2f)
        ),
        BuiltInSoundPreset(
            id = "wide",
            name = "Wide",
            description = "Adaptive width with restrained low-frequency processing",
            settings = SoundStudioSettings(
                pureMode = false, spatialEnabled = true, spatialProfile = SpatialProfile.WIDE,
                spatialImmersion = 0.72f, spatialCrossfeed = 0.04f, spatialAmbience = 0f
            )
        ),
        BuiltInSoundPreset(
            id = "concert_hall",
            name = "Concert Hall",
            description = "A larger reflection field with damped ambience",
            settings = SoundStudioSettings(
                pureMode = false, spatialEnabled = true, spatialProfile = SpatialProfile.STUDIO,
                spatialImmersion = 0.78f, spatialAmbience = 0.26f, virtualDistance = 2.2f, roomSize = 1.9f
            )
        ),
        BuiltInSoundPreset(
            id = "studio",
            name = "Studio",
            description = "Balanced reference curve with gentle peak limiting",
            settings = SoundStudioSettings(
                pureMode = false,
                graphicEqEnabled = true,
                graphicBandsDb = listOf(0.5f, 0f, -0.5f, 0f, 0.5f, 1.0f, 1.5f, 2.0f, 1.5f, 1.0f),
                compressorEnabled = true,
                compressorThresholdDb = -18f,
                compressorRatio = 2.0f,
                limiterEnabled = true,
                limiterCeilingDb = -0.5f
            )
        ),
        BuiltInSoundPreset(
            id = "vocal",
            name = "Vocal Focus",
            description = "Presence focus in 1-4 kHz vocal intelligibility region",
            settings = SoundStudioSettings(
                pureMode = false,
                vocalGainDb = 3.5f,
                graphicEqEnabled = true,
                graphicBandsDb = listOf(-1f, -0.5f, 0f, 0.5f, 1.5f, 2.5f, 3.0f, 2.0f, 0.5f, 0f),
                limiterEnabled = true,
                limiterCeilingDb = -0.5f
            )
        ),
        BuiltInSoundPreset(
            id = "deep_bass",
            name = "Deep Bass",
            description = "Controlled sub-bass shelf with peak protection",
            settings = SoundStudioSettings(
                pureMode = false,
                bassGainDb = 4.5f,
                graphicEqEnabled = true,
                graphicBandsDb = listOf(4.0f, 3.5f, 2.0f, 0.5f, 0f, 0f, 0.5f, 1.0f, 1.0f, 0.5f),
                limiterEnabled = true,
                limiterCeilingDb = -0.5f
            )
        ),
        BuiltInSoundPreset(
            id = "immersive",
            name = "Immersive",
            description = "Mid-side widening with headphone crossfeed",
            settings = SoundStudioSettings(
                pureMode = false,
                bassGainDb = 1.5f,
                loudnessGainDb = 1.0f,
                spatialEnabled = true,
                spatialProfile = SpatialProfile.WIDE,
                spatialImmersion = 0.60f,
                spatialMode = SpatialMode.BINAURAL,
                limiterEnabled = true,
                limiterCeilingDb = -0.5f
            )
        ),
        BuiltInSoundPreset(
            id = "cinema",
            name = "Cinema",
            description = "Dynamic cinematic punch and subtle room ambience",
            settings = SoundStudioSettings(
                pureMode = false,
                bassGainDb = 2.5f,
                compressorEnabled = true,
                compressorThresholdDb = -16f,
                compressorRatio = 2.5f,
                spatialEnabled = true,
                spatialProfile = SpatialProfile.CINEMA,
                spatialImmersion = 0.72f,
                limiterEnabled = true,
                limiterCeilingDb = -0.5f
            )
        )
    )

    fun find(id: String): BuiltInSoundPreset? = all.firstOrNull { it.id == id }
}

@Singleton
class SoundStudioManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val audioProcessor: LayaAudioProcessor,
    private val routeInspector: AudioRouteInspector
) {
    private val stateKey = stringPreferencesKey("sound_studio_state_v1")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, failure ->
            android.util.Log.w("SoundStudioManager", "Sound Studio persistence error: ${failure.javaClass.simpleName}")
        }
    )

    private val _uiState = MutableStateFlow(SoundStudioUiState())
    val uiState: StateFlow<SoundStudioUiState> = _uiState.asStateFlow()

    private val routeFollowsHardware = MutableStateFlow(true)
    private val restoredStudio = CompletableDeferred<Boolean>()
    private val persistenceRequests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (request in persistenceRequests) {
                delay(120)
                persistenceRequests.tryReceive()
                try {
                    saveLatestState()
                } catch (failure: java.io.IOException) {
                    android.util.Log.w("SoundStudioManager", "Sound Studio settings write failed")
                }
            }
        }
        scope.launch {
            val loaded = runCatching {
                context.assets.open("hrir/sadie-d1.bin").use(audioProcessor::loadMeasuredHrir)
            }.getOrDefault(false)
            _uiState.update { it.copy(measuredHrirLoaded = loaded) }
        }
        scope.launch {
            val loaded = runCatching {
                context.soundStudioDataStore.data.map { prefs -> prefs[stateKey] }.first()
            }.getOrNull()?.let { raw ->
                runCatching { json.decodeFromString<PersistedStudioState>(raw) }.getOrNull()
            }

            if (loaded != null) {
                val restoredProfiles = OutputRoute.entries.associateWith { route ->
                    val dto = loaded.routeProfiles[route.key]
                    if (dto != null) {
                        RouteSoundProfile(route, dto.presetId, dto.settings.toDomain())
                    } else {
                        RouteSoundProfile(route)
                    }
                }
                val restoredCustom = loaded.customPresets.map { it.toDomain() }
                _uiState.update { current ->
                    val capabilities = routeInspector.capabilities.value
                    val selected = if (routeFollowsHardware.value) capabilities.activeRoute else current.selectedRoute
                    val selectedProfile = restoredProfiles.getValue(selected)
                    val hardwareProfile = restoredProfiles.getValue(capabilities.activeRoute)
                    current.copy(
                        selectedRoute = selected,
                        activePresetId = selectedProfile.presetId,
                        settings = selectedProfile.settings,
                        customPresets = restoredCustom,
                        routeProfiles = restoredProfiles,
                        capabilities = capabilities,
                        chainSummary = buildEffectiveSummary(hardwareProfile.settings, current.bypassActive)
                    )
                }
            }
            restoredStudio.complete(loaded != null)
        }

        scope.launch {
            routeInspector.capabilities.collect { caps ->
                _uiState.update { current ->
                    val targetRoute = if (routeFollowsHardware.value) caps.activeRoute else current.selectedRoute
                    val profile = current.routeProfiles.getValue(targetRoute)
                    val hardwareProfile = current.routeProfiles.getValue(caps.activeRoute)
                    current.copy(
                        capabilities = caps,
                        selectedRoute = targetRoute,
                        activePresetId = profile.presetId,
                        settings = profile.settings,
                        chainSummary = buildEffectiveSummary(hardwareProfile.settings, current.bypassActive)
                    )
                }
            }
        }

        scope.launch {
            uiState.map { state ->
                val settings = state.routeProfiles.getValue(state.capabilities.activeRoute).settings
                if (state.bypassActive) settings.copy(pureMode = true)
                else if (state.capabilities.systemSpatializationEligible) settings.copy(spatialEnabled = false)
                else when (state.capabilities.activeRoute) {
                    OutputRoute.SPEAKER -> settings.copy(
                        spatialMode = SpatialMode.ADAPTIVE,
                        spatialWidth = (settings.spatialWidth ?: settings.spatialProfile.width).coerceAtMost(1.15f),
                        spatialCrossfeed = 0f,
                        spatialAmbience = (settings.spatialAmbience ?: settings.spatialProfile.roomMix).coerceAtMost(0.08f)
                    )
                    OutputRoute.BLUETOOTH -> settings.copy(
                        spatialMode = SpatialMode.ADAPTIVE,
                        spatialAmbience = (settings.spatialAmbience ?: settings.spatialProfile.roomMix).coerceAtMost(0.08f)
                    )
                    OutputRoute.WIRED, OutputRoute.USB_DAC -> settings
                }
            }.distinctUntilChanged().collect(audioProcessor::updateSettings)
        }

        scope.launch {
            audioProcessor.telemetry.collect { telemetry ->
                _uiState.update { it.copy(telemetry = telemetry) }
            }
        }
    }

    suspend fun importLegacyEqualizer(bands: List<EqBand>, loudnessGainMb: Int) {
        if (restoredStudio.await() || bands.isEmpty()) return
        val sortedBands = bands.sortedBy { it.centerFreqHz }
        val gains = LayaAudioProcessor.GRAPHIC_BAND_FREQS_HZ.map { hz ->
            val lower = sortedBands.lastOrNull { it.centerFreqHz <= hz } ?: sortedBands.first()
            val upper = sortedBands.firstOrNull { it.centerFreqHz >= hz } ?: sortedBands.last()
            val fraction = if (lower.centerFreqHz == upper.centerFreqHz) 0.0 else {
                val low = kotlin.math.ln(lower.centerFreqHz.coerceAtLeast(1).toDouble())
                val high = kotlin.math.ln(upper.centerFreqHz.toDouble())
                (kotlin.math.ln(hz.toDouble()) - low) / (high - low)
            }
            ((lower.currentLevelMilliBels + fraction * (upper.currentLevelMilliBels - lower.currentLevelMilliBels)) / 100)
                .toFloat().coerceIn(-15f, 15f)
        }
        val imported = SoundStudioSettings(
            pureMode = false,
            graphicEqEnabled = gains.any { kotlin.math.abs(it) >= 0.05f },
            graphicBandsDb = gains,
            loudnessGainDb = (loudnessGainMb / 100f).coerceIn(0f, 12f),
            limiterEnabled = false
        )
        if (!imported.hasAnyActiveProcessing) return
        while (true) {
            val current = _uiState.value
            if (current.customPresets.isNotEmpty() || current.routeProfiles.values.any {
                    it.presetId != BuiltInSoundPresets.PURE_ID || it.settings != SoundStudioSettings()
                }) return
            val next = current.copy(
                activePresetId = BuiltInSoundPresets.CUSTOM_ID,
                settings = imported,
                routeProfiles = current.routeProfiles.mapValues { (_, profile) ->
                    profile.copy(presetId = BuiltInSoundPresets.CUSTOM_ID, settings = imported)
                },
                chainSummary = buildEffectiveSummary(imported, current.bypassActive)
            )
            if (_uiState.compareAndSet(current, next)) break
        }
        persistCurrentState()
    }

    fun observeOutputTrack(track: android.media.AudioTrack) = routeInspector.observeTrack(track)

    fun startRouteMonitoring() {
        routeInspector.startMonitoring()
    }

    fun stopRouteMonitoring() {
        routeInspector.stopMonitoring()
    }

    fun selectRouteForEditing(route: OutputRoute, followHardware: Boolean = false) {
        routeFollowsHardware.value = followHardware
        _uiState.update { current ->
            val profile = current.routeProfiles.getValue(route)
            val hardwareSettings = current.routeProfiles.getValue(current.capabilities.activeRoute).settings
            current.copy(
                selectedRoute = route,
                activePresetId = profile.presetId,
                settings = profile.settings,
                chainSummary = buildEffectiveSummary(hardwareSettings, current.bypassActive)
            )
        }
    }

    fun setBypassActive(bypass: Boolean) {
        _uiState.update { current ->
            val hardwareSettings = current.routeProfiles.getValue(current.capabilities.activeRoute).settings
            current.copy(
                bypassActive = bypass,
                chainSummary = buildEffectiveSummary(hardwareSettings, bypass)
            )
        }
    }

    fun setPureMode(enabled: Boolean) {
        updateSelectedRouteSettings(
            presetIdOverride = if (enabled) BuiltInSoundPresets.PURE_ID else BuiltInSoundPresets.CUSTOM_ID
        ) {
            it.copy(pureMode = enabled)
        }
    }

    fun updateSettings(transform: (SoundStudioSettings) -> SoundStudioSettings) {
        updateSelectedRouteSettings(presetIdOverride = BuiltInSoundPresets.CUSTOM_ID) { current ->
            transform(current).copy(pureMode = false)
        }
    }

    fun applyPreset(presetId: String) {
        val builtIn = BuiltInSoundPresets.find(presetId)
        val custom = _uiState.value.customPresets.firstOrNull { it.id == presetId }
        val targetSettings = builtIn?.settings ?: custom?.settings ?: return
        updateSelectedRouteSettings(presetIdOverride = presetId) { targetSettings }
    }

    fun resetSelectedRouteProfile() {
        updateSelectedRouteSettings(presetIdOverride = BuiltInSoundPresets.PURE_ID) {
            SoundStudioSettings(pureMode = true)
        }
    }

    fun createCustomPreset(name: String): CustomSoundPreset? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val created = CustomSoundPreset(
            id = "custom_${UUID.randomUUID()}",
            name = trimmed,
            settings = _uiState.value.settings.copy(pureMode = false)
        )
        _uiState.update { current ->
            val updatedProfiles = current.routeProfiles.toMutableMap()
            updatedProfiles[current.selectedRoute] = RouteSoundProfile(
                route = current.selectedRoute,
                presetId = created.id,
                settings = created.settings
            )
            current.copy(
                customPresets = current.customPresets + created,
                activePresetId = created.id,
                settings = created.settings,
                routeProfiles = updatedProfiles,
                chainSummary = buildEffectiveSummary(
                    updatedProfiles.getValue(current.capabilities.activeRoute).settings,
                    current.bypassActive
                )
            )
        }
        persistCurrentState()
        return created
    }

    fun renameCustomPreset(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        _uiState.update { current ->
            current.copy(
                customPresets = current.customPresets.map { preset ->
                    if (preset.id == id) preset.copy(name = trimmed) else preset
                }
            )
        }
        persistCurrentState()
    }

    fun deleteCustomPreset(id: String) {
        _uiState.update { current ->
            val updatedCustom = current.customPresets.filterNot { it.id == id }
            val updatedProfiles = current.routeProfiles.mapValues { (_, profile) ->
                if (profile.presetId == id) profile.copy(presetId = BuiltInSoundPresets.CUSTOM_ID) else profile
            }
            val selectedProfile = updatedProfiles.getValue(current.selectedRoute)
            current.copy(
                customPresets = updatedCustom,
                routeProfiles = updatedProfiles,
                activePresetId = selectedProfile.presetId
            )
        }
        persistCurrentState()
    }

    private fun updateSelectedRouteSettings(
        presetIdOverride: String? = null,
        transform: (SoundStudioSettings) -> SoundStudioSettings
    ) {
        _uiState.update { current ->
            val nextSettings = transform(current.settings)
            val nextPresetId = presetIdOverride ?: current.activePresetId
            val updatedProfiles = current.routeProfiles.toMutableMap()
            updatedProfiles[current.selectedRoute] = RouteSoundProfile(
                route = current.selectedRoute,
                presetId = nextPresetId,
                settings = nextSettings
            )
            val activeHardwareSettings = updatedProfiles.getValue(current.capabilities.activeRoute).settings
            current.copy(
                activePresetId = nextPresetId,
                settings = nextSettings,
                routeProfiles = updatedProfiles,
                chainSummary = buildEffectiveSummary(activeHardwareSettings, current.bypassActive)
            )
        }
        persistCurrentState()
    }

    private fun buildEffectiveSummary(settings: SoundStudioSettings, bypass: Boolean): String {
        val effective = if (bypass) settings.copy(pureMode = true) else settings
        return audioProcessor.buildChainDescription(effective)
    }

    private fun persistCurrentState() {
        persistenceRequests.trySend(Unit)
    }

    private suspend fun saveLatestState() {
        val snapshot = _uiState.value
        val persisted = PersistedStudioState(
            routeProfiles = snapshot.routeProfiles.entries.associate { (route, profile) ->
                route.key to PersistedRouteProfile(
                    presetId = profile.presetId,
                    settings = profile.settings.toDto()
                )
            },
            customPresets = snapshot.customPresets.map { it.toDto() }
        )
        val encoded = runCatching { json.encodeToString(persisted) }.getOrNull() ?: return
        context.soundStudioDataStore.edit { prefs ->
            prefs[stateKey] = encoded
        }
    }
}

@Serializable
private data class PersistedStudioState(
    val routeProfiles: Map<String, PersistedRouteProfile> = emptyMap(),
    val customPresets: List<PersistedCustomPreset> = emptyList()
)

@Serializable
private data class PersistedRouteProfile(
    val presetId: String = BuiltInSoundPresets.PURE_ID,
    val settings: PersistedSoundStudioSettings = PersistedSoundStudioSettings()
)

@Serializable
private data class PersistedCustomPreset(
    val id: String,
    val name: String,
    val settings: PersistedSoundStudioSettings
) {
    fun toDomain(): CustomSoundPreset = CustomSoundPreset(id = id, name = name, settings = settings.toDomain())
}

@Serializable
private data class PersistedParametricBand(
    val type: String,
    val frequencyHz: Float,
    val gainDb: Float,
    val q: Float,
    val enabled: Boolean
) {
    fun toDomain(): ParametricBandConfig = ParametricBandConfig(
        type = runCatching { BiquadType.valueOf(type) }.getOrDefault(BiquadType.PEAKING),
        frequencyHz = frequencyHz,
        gainDb = gainDb,
        q = q,
        enabled = enabled
    )
}

@Serializable
private data class PersistedSoundStudioSettings(
    val pureMode: Boolean = true,
    val preampDb: Float = 0f,
    val balance: Float = 0f,
    val graphicEqEnabled: Boolean = false,
    val graphicBandsDb: List<Float> = List(10) { 0f },
    val parametricEnabled: Boolean = false,
    val parametricBands: List<PersistedParametricBand> = emptyList(),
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
    val spatialProfile: String = SpatialProfile.OFF.name,
    val spatialImmersion: Float = 0.5f,
    val spatialMode: String = SpatialMode.ADAPTIVE.name,
    val spatialWidth: Float? = null,
    val spatialCrossfeed: Float? = null,
    val spatialAmbience: Float? = null,
    val virtualDistance: Float = 1f,
    val roomSize: Float = 1f,
    val centerPreservation: Float = 0.75f,
    val speakerAngle: Float = 30f
) {
    fun toDomain(): SoundStudioSettings {
        val defaultParametric = SoundStudioSettings().parametricBands
        val restoredParametric = if (parametricBands.size == 3) {
            parametricBands.map { it.toDomain() }
        } else {
            defaultParametric
        }
        val restoredGraphic = if (graphicBandsDb.size == 10) graphicBandsDb else List(10) { 0f }
        return SoundStudioSettings(
            pureMode = pureMode,
            preampDb = preampDb,
            balance = balance,
            graphicEqEnabled = graphicEqEnabled,
            graphicBandsDb = restoredGraphic,
            parametricEnabled = parametricEnabled,
            parametricBands = restoredParametric,
            bassGainDb = bassGainDb,
            vocalGainDb = vocalGainDb,
            loudnessGainDb = loudnessGainDb,
            normalizationEnabled = normalizationEnabled,
            normalizationTargetLufs = normalizationTargetLufs,
            compressorEnabled = compressorEnabled,
            compressorThresholdDb = compressorThresholdDb,
            compressorRatio = compressorRatio,
            compressorAttackMs = compressorAttackMs,
            compressorReleaseMs = compressorReleaseMs,
            compressorMakeupDb = compressorMakeupDb,
            limiterEnabled = limiterEnabled,
            limiterCeilingDb = limiterCeilingDb,
            spatialEnabled = spatialEnabled,
            spatialProfile = runCatching { SpatialProfile.valueOf(spatialProfile) }.getOrDefault(SpatialProfile.OFF),
            spatialImmersion = spatialImmersion,
            spatialMode = runCatching { SpatialMode.valueOf(spatialMode) }.getOrDefault(SpatialMode.ADAPTIVE),
            spatialWidth = spatialWidth,
            spatialCrossfeed = spatialCrossfeed,
            spatialAmbience = spatialAmbience,
            virtualDistance = virtualDistance,
            roomSize = roomSize,
            centerPreservation = centerPreservation,
            speakerAngle = speakerAngle
        )
    }
}

private fun CustomSoundPreset.toDto(): PersistedCustomPreset =
    PersistedCustomPreset(id = id, name = name, settings = settings.toDto())

private fun SoundStudioSettings.toDto(): PersistedSoundStudioSettings = PersistedSoundStudioSettings(
    pureMode = pureMode,
    preampDb = preampDb,
    balance = balance,
    graphicEqEnabled = graphicEqEnabled,
    graphicBandsDb = graphicBandsDb,
    parametricEnabled = parametricEnabled,
    parametricBands = parametricBands.map {
        PersistedParametricBand(
            type = it.type.name,
            frequencyHz = it.frequencyHz,
            gainDb = it.gainDb,
            q = it.q,
            enabled = it.enabled
        )
    },
    bassGainDb = bassGainDb,
    vocalGainDb = vocalGainDb,
    loudnessGainDb = loudnessGainDb,
    normalizationEnabled = normalizationEnabled,
    normalizationTargetLufs = normalizationTargetLufs,
    compressorEnabled = compressorEnabled,
    compressorThresholdDb = compressorThresholdDb,
    compressorRatio = compressorRatio,
    compressorAttackMs = compressorAttackMs,
    compressorReleaseMs = compressorReleaseMs,
    compressorMakeupDb = compressorMakeupDb,
    limiterEnabled = limiterEnabled,
    limiterCeilingDb = limiterCeilingDb,
    spatialEnabled = spatialEnabled,
    spatialProfile = spatialProfile.name,
    spatialImmersion = spatialImmersion,
    spatialMode = spatialMode.name,
    spatialWidth = spatialWidth,
    spatialCrossfeed = spatialCrossfeed,
    spatialAmbience = spatialAmbience,
    virtualDistance = virtualDistance,
    roomSize = roomSize,
    centerPreservation = centerPreservation,
    speakerAngle = speakerAngle
)
