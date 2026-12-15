package com.example.laya.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.repository.LyricsRepository
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Artist
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchResultCategory {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
    LYRICS
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val lyricsRepository: LyricsRepository
) : ViewModel() {

    val searchQuery = MutableStateFlow("")
    val categoryFilter = MutableStateFlow(SearchResultCategory.ALL)

    val genres: StateFlow<List<String>> = musicRepository.getGenres()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<String>> = musicRepository.getFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _songResults = MutableStateFlow<List<Song>>(emptyList())
    val songResults: StateFlow<List<Song>> = _songResults.asStateFlow()

    private val _albumResults = MutableStateFlow<List<Album>>(emptyList())
    val albumResults: StateFlow<List<Album>> = _albumResults.asStateFlow()

    private val _artistResults = MutableStateFlow<List<Artist>>(emptyList())
    val artistResults: StateFlow<List<Artist>> = _artistResults.asStateFlow()

    private val _playlistResults = MutableStateFlow<List<Playlist>>(emptyList())
    val playlistResults: StateFlow<List<Playlist>> = _playlistResults.asStateFlow()

    private val _lyricsMatchSongs = MutableStateFlow<List<Song>>(emptyList())
    val lyricsMatchSongs: StateFlow<List<Song>> = _lyricsMatchSongs.asStateFlow()

    init {
        viewModelScope.launch {
            searchQuery
                .debounce(300)
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (query.isNotBlank()) {
                        performSearch(query.trim())
                    } else {
                        clearResults()
                    }
                }
        }
    }

    private suspend fun performSearch(query: String) {
        // Record in recent searches
        val current = _recentSearches.value.toMutableList()
        current.remove(query)
        current.add(0, query)
        if (current.size > 10) current.removeAt(current.lastIndex)
        _recentSearches.value = current

        val localSongs = musicRepository.searchSongs(query).first()
        _songResults.value = localSongs

        val allAlbums = musicRepository.getAlbums().first()
        _albumResults.value = allAlbums.filter { it.title.contains(query, ignoreCase = true) }

        val allArtists = musicRepository.getArtists().first()
        _artistResults.value = allArtists.filter { it.name.contains(query, ignoreCase = true) }

        val allPlaylists = playlistRepository.getAllPlaylists().first()
        _playlistResults.value = allPlaylists.filter { it.name.contains(query, ignoreCase = true) }

        // Lyrics FTS search
        val matchingKeys = lyricsRepository.searchLyrics(query).toSet()
        if (matchingKeys.isNotEmpty()) {
            val allSongs = musicRepository.getAllSongs().first()
            _lyricsMatchSongs.value = allSongs.filter { matchingKeys.contains(it.stableSongKey) }
        } else {
            _lyricsMatchSongs.value = emptyList()
        }
    }

    private fun clearResults() {
        _songResults.value = emptyList()
        _albumResults.value = emptyList()
        _artistResults.value = emptyList()
        _playlistResults.value = emptyList()
        _lyricsMatchSongs.value = emptyList()
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
    }

    fun removeRecentSearch(query: String) {
        _recentSearches.value = _recentSearches.value.filter { it != query }
    }
}
