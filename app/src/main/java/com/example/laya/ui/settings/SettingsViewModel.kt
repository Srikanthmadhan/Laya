package com.example.laya.ui.settings

import android.net.Uri
import android.content.Context
import com.example.laya.playback.player.LayaDiagnostics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.local.backup.BackupRestoreManager
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.local.preferences.StreamingQuality
import com.example.laya.data.repository.LyricsRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.AudioTelemetry
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.SoundStudioManager
import com.example.laya.playback.audiofx.SoundStudioUiState
import com.example.laya.playback.player.LayaPlayerManager
import com.example.laya.playback.player.PlaybackQueueManager
import com.example.laya.playback.player.SleepTimerMode
import com.example.laya.recommendation.ResonanceRepository
import kotlinx.coroutines.flow.map
import com.example.laya.ui.theme.AccentColor
import com.example.laya.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferenceManager: PreferenceManager,
    private val backupRestoreManager: BackupRestoreManager,
    private val onlineLibrary: OnlineLibraryRepository,
    private val queue: PlaybackQueueManager,
    private val resonance: ResonanceRepository,
    private val lyricsRepository: LyricsRepository,
    private val insightsDao: InsightsDao,
    private val soundStudioManager: SoundStudioManager,
    private val audioProcessor: LayaAudioProcessor,
    private val playerManager: LayaPlayerManager,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    val soundStudioState: StateFlow<SoundStudioUiState> = soundStudioManager.uiState
    val audioTelemetry: StateFlow<AudioTelemetry> = audioProcessor.telemetry
    val sleepTimerMode: StateFlow<SleepTimerMode> = playerManager.sleepTimerManager.mode
    val sleepTimerRemainingSeconds: StateFlow<Int> = playerManager.sleepTimerManager.remainingSeconds
    val currentSong: StateFlow<Song?> = playerManager.currentSong
    val confirmedBitrates: StateFlow<Map<String, Int>> = playerManager.confirmedBitrates

    private val _lyricsStatus = MutableStateFlow<String?>(null)
    val lyricsStatus: StateFlow<String?> = _lyricsStatus.asStateFlow()

    private val _insightsStatus = MutableStateFlow<String?>(null)
    val insightsStatus: StateFlow<String?> = _insightsStatus.asStateFlow()

    val preferences: StateFlow<AppPreferences> = preferenceManager.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    val personalizationEnabled: StateFlow<Boolean> = resonance.personalizationEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val discoveryIntensity: StateFlow<Float> = resonance.discoveryIntensity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.20f)

    private val _resonanceStatus = MutableStateFlow<String?>(null)
    val resonanceStatus: StateFlow<String?> = _resonanceStatus.asStateFlow()

    fun setPersonalizationEnabled(enabled: Boolean) = viewModelScope.launch {
        resonance.setPersonalizationEnabled(enabled)
    }

    fun setDiscoveryIntensity(intensity: Float) = viewModelScope.launch {
        resonance.setDiscoveryIntensity(intensity)
    }

    fun resetPersonalization() = viewModelScope.launch {
        resonance.resetPersonalization()
        _resonanceStatus.value = "Personalization model and exclusions reset."
    }

    val onlineAutoplay = onlineLibrary.library.map { it.autoplayEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setGaplessPlayback(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.setGaplessPlayback(enabled) }
    }

    fun setOnlineAutoplay(enabled: Boolean) = queue.setOnlineAutoplay(enabled)

    private val _streamingStatus = MutableStateFlow<String?>(null)
    val streamingStatus = _streamingStatus.asStateFlow()
    fun exportDiagnostics(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LayaDiagnostics.write(context, uri)
                }
                _streamingStatus.value = "Diagnostic report saved."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _streamingStatus.value = "Couldn't save the diagnostic report."
            }
        }
    }

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { preferenceManager.setThemeMode(mode) }
    fun setAccentColor(accent: AccentColor) = viewModelScope.launch { preferenceManager.setAccentColor(accent) }
    fun setReducedMotion(enabled: Boolean) = viewModelScope.launch { preferenceManager.setReducedMotion(enabled) }
    fun setPlayerLayout(layout: PlayerLayout) = viewModelScope.launch { preferenceManager.setPlayerLayout(layout) }
    fun setAnimatedArtwork(enabled: Boolean) = viewModelScope.launch { preferenceManager.setAnimatedArtwork(enabled) }
    fun setSongListSwipeActions(enabled: Boolean) = viewModelScope.launch { preferenceManager.setSongListSwipeActions(enabled) }
    fun setGestureArtworkSwipe(enabled: Boolean) = viewModelScope.launch { preferenceManager.setGestureArtworkSwipe(enabled) }
    fun setGestureDoubleTapLike(enabled: Boolean) = viewModelScope.launch { preferenceManager.setGestureDoubleTapLike(enabled) }
    fun setMinDurationSec(sec: Int) = viewModelScope.launch { preferenceManager.setMinDurationSec(sec) }
    fun setBackgroundStyle(value: String) = viewModelScope.launch { preferenceManager.setBackgroundStyle(value) }
    fun setEffectsDisabled(value: Boolean) = viewModelScope.launch { preferenceManager.setEffectsDisabled(value) }
    fun setActiveScaling(value: Boolean) = viewModelScope.launch { preferenceManager.setActiveScaling(value) }
    fun setPlayerAccent(value: String) = viewModelScope.launch { preferenceManager.setPlayerAccent(value) }
    fun setProgressStyle(value: String) = viewModelScope.launch { preferenceManager.setProgressStyle(value) }
    fun setProgressThickness(value: Int) = viewModelScope.launch { preferenceManager.setProgressThickness(value) }
    fun setSeekHandle(value: Boolean) = viewModelScope.launch { preferenceManager.setSeekHandle(value) }
    fun setRemainingTime(value: Boolean) = viewModelScope.launch { preferenceManager.setRemainingTime(value) }
    fun setFocusOpacity(position: com.example.laya.data.local.preferences.FocusPosition, value: Float) =
        viewModelScope.launch { preferenceManager.setFocusOpacity(position, value) }
    fun setFocusBlur(position: com.example.laya.data.local.preferences.FocusPosition, value: Float) =
        viewModelScope.launch { preferenceManager.setFocusBlur(position, value) }
    fun resetFocusAppearance() = viewModelScope.launch { preferenceManager.resetFocusAppearance() }
    fun setWaveMotion(value: Boolean) = viewModelScope.launch { preferenceManager.setWaveMotion(value) }
    fun setDepthBlur(value: Boolean) = viewModelScope.launch { preferenceManager.setDepthBlur(value) }
    fun setLyricSize(value: Int) = viewModelScope.launch { preferenceManager.setLyricSize(value) }
    fun setProgressiveLyrics(enabled: Boolean) = viewModelScope.launch { preferenceManager.setProgressiveLyrics(enabled) }
    fun setAutoLyricsEnabled(enabled: Boolean) = viewModelScope.launch {
        preferenceManager.setAutoLyricsEnabled(enabled)
    }

    fun clearRemoteLyricsCache() = viewModelScope.launch {
        val removed = lyricsRepository.clearRemoteLyricsCache()
        _lyricsStatus.value = "Cleared $removed cached remote lyric entries (user-imported lyrics preserved)."
    }

    fun clearListeningHistory() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            insightsDao.clearAllEvents()
            onlineLibrary.clearListeningHistory()
        }
        resonance.resetPersonalization()
        _insightsStatus.value = "Listening history cleared."
    }

    fun startSleepTimerMinutes(minutes: Int) {
        playerManager.sleepTimerManager.startTimerMinutes(minutes, playerManager::pausePlayback)
    }

    fun setSleepTimerEndOfSong() = playerManager.sleepTimerManager.setEndOfSongMode()
    fun setSleepTimerEndOfQueue() = playerManager.sleepTimerManager.setEndOfQueueMode()
    fun cancelSleepTimer() = playerManager.sleepTimerManager.cancel()

    fun recentDiagnosticEvents(): List<String> = LayaDiagnostics.recentRedactedEvents()

    fun setStreamingQuality(quality: StreamingQuality, mobile: Boolean) = viewModelScope.launch {
        preferenceManager.setStreamingQuality(quality, mobile)
    }

    fun setWifiOnlyDownloads(enabled: Boolean) = viewModelScope.launch {
        preferenceManager.setWifiOnlyDownloads(enabled)
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val result = backupRestoreManager.exportBackup(uri)
            _backupStatus.value = if (result.isSuccess) "Backup exported successfully!" else "Failed to export backup."
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = backupRestoreManager.importBackup(uri)
            _backupStatus.value = if (result.isSuccess) "Backup restored successfully!" else "Failed to restore backup."
        }
    }

    fun clearBackupStatus() {
        _backupStatus.value = null
    }
}
