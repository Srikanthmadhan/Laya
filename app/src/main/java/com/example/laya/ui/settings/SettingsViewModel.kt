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
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.local.preferences.StreamingQuality
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.playback.player.PlaybackQueueManager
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
    @ApplicationContext private val context: Context
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = preferenceManager.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    val onlineAutoplay = onlineLibrary.library.map { it.autoplayEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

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
    fun setGestureArtworkSwipe(enabled: Boolean) = viewModelScope.launch { preferenceManager.setGestureArtworkSwipe(enabled) }
    fun setGestureDoubleTapLike(enabled: Boolean) = viewModelScope.launch { preferenceManager.setGestureDoubleTapLike(enabled) }
    fun setMinDurationSec(sec: Int) = viewModelScope.launch { preferenceManager.setMinDurationSec(sec) }
    fun setStreamingQuality(quality: StreamingQuality, mobile: Boolean) = viewModelScope.launch {
        preferenceManager.setStreamingQuality(quality, mobile)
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
