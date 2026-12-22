package com.example.laya.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.playback.player.PlaybackQueueManager
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Artist
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.LayaDownloadManager
import com.example.laya.playback.download.OnlineDownloadRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryTab {
    PLAYLISTS,
    ALBUMS,
    ARTISTS,
    GENRES,
    FOLDERS,
    SONGS,
    DOWNLOADS,
    FAVOURITES
}

internal enum class LibrarySource { ALL, OFFLINE, ONLINE }

enum class LibrarySort {
    TITLE,
    TITLE_DESC,
    ARTIST,
    DATE_ADDED,
    PLAY_COUNT,
    DURATION
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val onlineRepository: OnlineLibraryRepository,
    private val queue: PlaybackQueueManager,
    private val downloadManager: LayaDownloadManager,
    private val preferences: PreferenceManager,
    savedState: SavedStateHandle
) : ViewModel() {

    val selectedTab = savedState.getMutableStateFlow("libraryTab", LibraryTab.SONGS)
    val sortOrder = savedState.getMutableStateFlow("librarySort", LibrarySort.TITLE)
    val isGridView = savedState.getMutableStateFlow("libraryGrid", false)
    internal val source = savedState.getMutableStateFlow("librarySource", LibrarySource.ALL)
    internal val onlineLibrary = onlineRepository.library.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), OnlineLibrary()
    )

    internal fun playNext(song: Song) = queue.playNext(song)
    internal fun addToQueue(song: Song) = queue.addToQueue(song)
    internal fun toggleOnlineFavourite(song: Song) = viewModelScope.launch {
        onlineRepository.toggleFavourite(song)
    }

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow(0 to 0)
    val scanProgress: StateFlow<Pair<Int, Int>> = _scanProgress.asStateFlow()
    private val _scanIssue = MutableStateFlow<String?>(null)
    val scanIssue = _scanIssue.asStateFlow()

    private val _duplicates = MutableStateFlow<List<Song>>(emptyList())
    val duplicates: StateFlow<List<Song>> = _duplicates.asStateFlow()

    val playlists: StateFlow<List<Playlist>> = playlistRepository.getAllPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<Album>> = musicRepository.getAlbums()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<Artist>> = musicRepository.getArtists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val genres: StateFlow<List<String>> = musicRepository.getGenres()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<String>> = musicRepository.getFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSongs: StateFlow<List<Song>> = combine(
        musicRepository.getAllSongs(),
        sortOrder
    ) { songs, sort ->
        when (sort) {
            LibrarySort.TITLE -> songs.sortedBy { it.title.lowercase() }
            LibrarySort.TITLE_DESC -> songs.sortedByDescending { it.title.lowercase() }
            LibrarySort.ARTIST -> songs.sortedBy { it.artist.lowercase() }
            LibrarySort.DATE_ADDED -> songs.sortedByDescending { it.dateAdded }
            LibrarySort.PLAY_COUNT -> songs.sortedByDescending { it.playCount }
            LibrarySort.DURATION -> songs.sortedByDescending { it.durationMs }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal val onlineDownloads: StateFlow<Map<String, OnlineDownloadRecord>> = downloadManager.downloads
    internal val wifiOnlyDownloads: StateFlow<Boolean> = preferences.preferencesFlow.map { it.wifiOnlyDownloads }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val downloadedSongs: StateFlow<List<Song>> = downloadManager.downloads.map { records ->
        records.values.filter { it.status == com.example.laya.playback.download.OnlineDownloadStatus.COMPLETED }
            .sortedByDescending { it.addedAt }
            .mapNotNull { it.toDomainSong() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal fun cancelDownload(songKey: String) = viewModelScope.launch { downloadManager.cancelDownloadAndWait(songKey) }
    internal fun retryDownload(songKey: String) = viewModelScope.launch { downloadManager.retryDownload(songKey) }
    internal fun deleteDownload(songKey: String) = viewModelScope.launch { downloadManager.deleteDownload(songKey) }
    internal fun deleteDownloads(keys: Set<String>) = viewModelScope.launch { downloadManager.deleteDownloads(keys) }
    internal fun setWifiOnlyDownloads(enabled: Boolean) = viewModelScope.launch { preferences.setWifiOnlyDownloads(enabled) }

    init {
        checkDuplicates()
    }

    fun rescanLibrary() {
        viewModelScope.launch {
            if (_isScanning.value) return@launch
            _isScanning.value = true
            _scanIssue.value = null
            _scanProgress.value = 0 to 0
            try {
                val complete = musicRepository.rescanLibrary { count, total ->
                    _scanProgress.value = count to total
                }
                if (!complete) _scanIssue.value = "Some storage could not be scanned. Check music access and retry."
                checkDuplicates()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: android.database.SQLException) {
                _scanIssue.value = "The library could not be updated. Retry the scan."
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun checkDuplicates() {
        viewModelScope.launch {
            _duplicates.value = musicRepository.getPossibleDuplicates()
        }
    }

    fun hideDuplicate(songKey: String) {
        viewModelScope.launch {
            musicRepository.setHidden(songKey, true)
            checkDuplicates()
        }
    }

    fun toggleGridView() {
        isGridView.value = !isGridView.value
    }
}
