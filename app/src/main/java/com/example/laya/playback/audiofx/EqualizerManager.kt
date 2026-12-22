package com.example.laya.playback.audiofx

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class EqBand(
    val bandIndex: Short,
    val centerFreqHz: Int,
    val minLevelMilliBels: Short,
    val maxLevelMilliBels: Short,
    val currentLevelMilliBels: Short
)

@Singleton
class EqualizerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferenceManager: PreferenceManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, failure ->
        android.util.Log.w("LayaAudioEffects", "Could not save effects preferences: ${failure.javaClass.simpleName}")
    })
    private val _session = MutableStateFlow(0)
    val session = _session.asStateFlow()

    private var nativeEffectsSuppressed = false
    private var requestedEnabled = false

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private val _bands = MutableStateFlow<List<EqBand>>(emptyList())
    val bands: StateFlow<List<EqBand>> = _bands.asStateFlow()

    private val _presets = MutableStateFlow<List<String>>(emptyList())
    val presets: StateFlow<List<String>> = _presets.asStateFlow()

    private val _currentPreset = MutableStateFlow("Normal")
    val currentPreset: StateFlow<String> = _currentPreset.asStateFlow()

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _bassBoostStrength = MutableStateFlow(0)
    val bassBoostStrength: StateFlow<Int> = _bassBoostStrength.asStateFlow()

    private val _loudnessGainMb = MutableStateFlow(0)
    val loudnessGainMb: StateFlow<Int> = _loudnessGainMb.asStateFlow()

    fun bindAudioSession(audioSessionId: Int) {
        if (_session.value == audioSessionId) return
        release()
        if (audioSessionId <= 0) return
        _session.value = audioSessionId
        val equalizerSupported = try {
            android.media.audiofx.AudioEffect.queryEffects()
                ?.any { it.type == android.media.audiofx.AudioEffect.EFFECT_TYPE_EQUALIZER } == true
        } catch (_: Throwable) {
            false
        }
        if (!equalizerSupported) return

        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq

            val bandCount = eq.numberOfBands
            val range = try { eq.bandLevelRange } catch (t: Throwable) { shortArrayOf(-1500, 1500) }
            val minLevel = range?.getOrNull(0) ?: (-1500).toShort()
            val maxLevel = range?.getOrNull(1) ?: 1500.toShort()
            val bandList = mutableListOf<EqBand>()

            for (i in 0 until bandCount) {
                val band = i.toShort()
                val freq = try { eq.getCenterFreq(band) / 1000 } catch (t: Throwable) { 1000 }
                val level = try { eq.getBandLevel(band) } catch (t: Throwable) { 0.toShort() }
                bandList.add(
                    EqBand(
                        bandIndex = band,
                        centerFreqHz = freq,
                        minLevelMilliBels = minLevel,
                        maxLevelMilliBels = maxLevel,
                        currentLevelMilliBels = level
                    )
                )
            }
            _bands.value = bandList

            // Presets
            val presetList = mutableListOf<String>()
            val numPresets = try { eq.numberOfPresets.toInt() } catch (t: Throwable) { 0 }
            for (p in 0 until numPresets) {
                try {
                    presetList.add(eq.getPresetName(p.toShort()))
                } catch (t: Throwable) {
                    // Ignore preset naming error
                }
            }
            _presets.value = presetList

            // Bass boost
            try {
                bassBoost = BassBoost(0, audioSessionId).apply {
                    if (strengthSupported) {
                        setStrength(_bassBoostStrength.value.toShort())
                    }
                }
            } catch (t: Throwable) {
                bassBoost = null
            }

            // Loudness enhancer
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                try {
                    loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                        setTargetGain(_loudnessGainMb.value)
                    }
                } catch (t: Throwable) {
                    loudnessEnhancer = null
                }
            }

            applyPreset(_currentPreset.value)
            applyEnabled(requestedEnabled)

        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    fun restore(prefs: AppPreferences) {
        _currentPreset.value = prefs.eqPresetName
        _bassBoostStrength.value = prefs.bassBoostStrength
        _loudnessGainMb.value = prefs.loudnessGainMb
        applyPreset(prefs.eqPresetName)
        if (bassBoost?.strengthSupported == true) {
            runCatching { bassBoost?.setStrength(prefs.bassBoostStrength.coerceIn(0, 1000).toShort()) }
        }
        runCatching { loudnessEnhancer?.setTargetGain(prefs.loudnessGainMb) }
        requestedEnabled = prefs.eqEnabled
        applyEnabled(requestedEnabled)
    }

    fun setEnabled(enabled: Boolean) {
        requestedEnabled = enabled
        applyEnabled(enabled)
        scope.launch { preferenceManager.setEqEnabled(enabled) }
    }

    fun suppressNativeEffects(suppress: Boolean) {
        nativeEffectsSuppressed = suppress
        applyEnabled(requestedEnabled)
    }

    private fun applyEnabled(requested: Boolean) {
        val enabled = requested && !nativeEffectsSuppressed
        val eq = equalizer
        val applied = if (eq == null) false else runCatching {
            eq.enabled = enabled
            eq.enabled
        }.getOrDefault(false)
        _isEnabled.value = applied
        runCatching { bassBoost?.enabled = applied }
        runCatching { loudnessEnhancer?.enabled = applied }
    }

    fun setBandLevel(band: Short, level: Short) {
        try {
            equalizer?.setBandLevel(band, level)
            _bands.value = _bands.value.map {
                if (it.bandIndex == band) it.copy(currentLevelMilliBels = level) else it
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun usePreset(presetName: String) {
        if (applyPreset(presetName)) scope.launch { preferenceManager.setEqPresetName(presetName) }
    }

    private fun applyPreset(presetName: String): Boolean {
        val eq = equalizer ?: return false
        return runCatching {
            val index = (0 until eq.numberOfPresets).firstOrNull {
                eq.getPresetName(it.toShort()) == presetName
            } ?: return false
            eq.usePreset(index.toShort())
            _currentPreset.value = presetName
            _bands.value = _bands.value.map { it.copy(currentLevelMilliBels = eq.getBandLevel(it.bandIndex)) }
            true
        }.getOrDefault(false)
    }

    fun setBassBoost(strength: Int) {
        _bassBoostStrength.value = strength
        try {
            bassBoost?.setStrength(strength.coerceIn(0, 1000).toShort())
            scope.launch { preferenceManager.setBassBoostStrength(strength) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setLoudnessGain(gainMb: Int) {
        _loudnessGainMb.value = gainMb
        try {
            loudnessEnhancer?.setTargetGain(gainMb)
            scope.launch { preferenceManager.setLoudnessGainMb(gainMb) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun release() {
        _session.value = 0
        _bands.value = emptyList()
        _presets.value = emptyList()
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        loudnessEnhancer = null
    }
}
