package com.example.laya.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Song
import com.example.laya.recommendation.ResonanceRepository
import com.example.laya.recommendation.ResonanceShelf
import com.example.laya.recommendation.ResonanceSignalBreakdown
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    playlistRepository: PlaylistRepository,
    private val resonanceRepository: ResonanceRepository,
    recommendationPreferences: com.example.laya.data.local.preferences.RecommendationPreferences
) : ViewModel() {

    private val refreshTrigger = MutableStateFlow(0)

    val artists = musicRepository.getArtists().map { it.take(12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val folders = musicRepository.getFolders().map { it.take(12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlists = playlistRepository.getAllPlaylists().map { it.take(12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedAlbums: StateFlow<List<Album>> = musicRepository.getRecentlyPlayedAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedAlbums: StateFlow<List<Album>> = musicRepository.getRecentlyAddedAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedAlbums: StateFlow<List<Album>> = musicRepository.getMostPlayedAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteAlbums: StateFlow<List<Album>> = musicRepository.getFavoriteAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val madeForYouAlbums: StateFlow<List<Album>> = musicRepository.getMadeForYouAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val generatedShelves: StateFlow<List<ResonanceShelf>> = combine(
        musicRepository.getAllSongs(),
        resonanceRepository.resetVersion,
        resonanceRepository.personalizationEnabled,
        resonanceRepository.discoveryIntensity,
        refreshTrigger
    ) { songs, _, enabled, _, _ ->
        songs.size to enabled
    }.mapLatest { (_, enabled) ->
        if (!enabled) emptyList() else try {
            resonanceRepository.generateOfflineShelves()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val resonanceShelves = combine(generatedShelves, recommendationPreferences.excludedTrackKeys) { shelves, hidden ->
        shelves.map { shelf -> shelf.copy(songs = shelf.songs.filterNot { it.stableSongKey in hidden }) }
            .filter { it.songs.isNotEmpty() }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun refreshShelves() {
        refreshTrigger.value++
    }

    fun explainSong(songKey: String): ResonanceSignalBreakdown? = resonanceRepository.explainTrack(songKey)

    fun markNotInterested(song: Song) {
        viewModelScope.launch {
            resonanceRepository.recordExplicitFeedback(song, notInterested = true)
            refreshTrigger.value++
        }
    }

    fun rescan() {
        viewModelScope.launch {
            musicRepository.rescanLibrary()
        }
    }
}
