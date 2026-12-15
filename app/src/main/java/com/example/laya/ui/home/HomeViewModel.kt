package com.example.laya.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.repository.MusicRepository
import com.example.laya.domain.model.Album
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val musicRepository: MusicRepository
) : ViewModel() {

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

    fun rescan() {
        viewModelScope.launch {
            musicRepository.rescanLibrary()
        }
    }
}
