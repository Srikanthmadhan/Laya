package com.example.laya.ui.detail

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

sealed class DetailType {
    data class AlbumDetail(val albumKey: String) : DetailType()
    data class ArtistDetail(val artistKey: String) : DetailType()
    data class PlaylistDetail(val playlistId: Long) : DetailType()
    data class GenreDetail(val genreName: String) : DetailType()
    data class FolderDetail(val folderPath: String) : DetailType()
}

@HiltViewModel
class DetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferenceManager: PreferenceManager
) : ViewModel() {

    private val _detailTitle = MutableStateFlow("")
    val detailTitle: StateFlow<String> = _detailTitle.asStateFlow()

    private val _detailSubtitle = MutableStateFlow("")
    val detailSubtitle: StateFlow<String> = _detailSubtitle.asStateFlow()

    private val _artworkUri = MutableStateFlow<String?>(null)
    val artworkUri: StateFlow<String?> = _artworkUri.asStateFlow()

    private val _tracks = MutableStateFlow<List<Song>>(emptyList())
    val tracks: StateFlow<List<Song>> = _tracks.asStateFlow()

    private val _isSaved = MutableStateFlow(false)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    private val _year = MutableStateFlow(0)
    val year: StateFlow<Int> = _year.asStateFlow()

    private val _similarAlbums = MutableStateFlow<List<Album>>(emptyList())
    val similarAlbums: StateFlow<List<Album>> = _similarAlbums.asStateFlow()

    private val _moreByArtist = MutableStateFlow<List<Album>>(emptyList())
    val moreByArtist: StateFlow<List<Album>> = _moreByArtist.asStateFlow()

    private val _popularTracks = MutableStateFlow<List<Song>>(emptyList())
    val popularTracks: StateFlow<List<Song>> = _popularTracks.asStateFlow()

    private val _artistAlbums = MutableStateFlow<List<Album>>(emptyList())
    val artistAlbums: StateFlow<List<Album>> = _artistAlbums.asStateFlow()

    private val _appearsOnTracks = MutableStateFlow<List<Song>>(emptyList())
    val appearsOnTracks: StateFlow<List<Song>> = _appearsOnTracks.asStateFlow()

    private val _albumCount = MutableStateFlow(0)
    val albumCount: StateFlow<Int> = _albumCount.asStateFlow()

    private var currentType: DetailType? = null
    private var loadJob: Job? = null

    fun load(type: DetailType) {
        if (currentType == type && loadJob?.isActive == true) return
        currentType = type
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            coroutineScope {
                launch {
                    when (type) {
                        is DetailType.AlbumDetail -> {
                            musicRepository.getAlbumByKey(type.albumKey).collect { album ->
                                if (album != null) {
                                    _detailTitle.value = album.title
                                    _detailSubtitle.value = album.artist
                                    _artworkUri.value = album.artworkUri
                                    _year.value = album.year
                                }
                            }
                        }
                        is DetailType.ArtistDetail -> {
                            musicRepository.getArtistByKey(type.artistKey).collect { artist ->
                                if (artist != null) {
                                    _detailTitle.value = artist.name
                                    _detailSubtitle.value = "${artist.songCount} songs • ${artist.albumCount} albums"
                                    _albumCount.value = artist.albumCount
                                    _artworkUri.value = artist.artworkUri
                                }
                            }
                        }
                        is DetailType.PlaylistDetail -> {
                            playlistRepository.getPlaylistById(type.playlistId).collect { pl ->
                                if (pl != null) {
                                    _detailTitle.value = pl.name
                                    _detailSubtitle.value = "Playlist"
                                    _artworkUri.value = pl.customCoverUri
                                }
                            }
                        }
                        is DetailType.GenreDetail -> {
                            _detailTitle.value = type.genreName
                            _detailSubtitle.value = "Genre"
                        }
                        is DetailType.FolderDetail -> {
                            _detailTitle.value = type.folderPath.substringAfterLast(File.separatorChar).substringAfterLast('/')
                            _detailSubtitle.value = "Folder"
                        }
                    }
                }

                // Collect tracks
                launch {
                    when (type) {
                        is DetailType.AlbumDetail -> {
                            musicRepository.getSongsByAlbumKey(type.albumKey).collect { songs ->
                                _tracks.value = songs
                                if (_artworkUri.value == null && songs.isNotEmpty()) {
                                    _artworkUri.value = songs.first().artworkUri
                                }
                            }
                        }
                        is DetailType.ArtistDetail -> {
                            musicRepository.getSongsByArtistKey(type.artistKey).collect { songs ->
                                _tracks.value = songs
                            }
                        }
                        is DetailType.PlaylistDetail -> {
                            playlistRepository.getPlaylistSongs(type.playlistId).collect { songs ->
                                _tracks.value = songs
                                if (_artworkUri.value == null && songs.isNotEmpty()) {
                                    _artworkUri.value = songs.first().artworkUri
                                }
                            }
                        }
                        is DetailType.GenreDetail -> {
                            musicRepository.getSongsByGenre(type.genreName).collect { songs ->
                                _tracks.value = songs
                            }
                        }
                        is DetailType.FolderDetail -> {
                            musicRepository.getSongsByFolder(type.folderPath).collect { songs ->
                                _tracks.value = songs
                            }
                        }
                    }
                }

                // Collect Similar Albums and More by Artist
                if (type is DetailType.AlbumDetail) {
                    launch {
                        musicRepository.getSimilarAlbums(type.albumKey).collect {
                            _similarAlbums.value = it
                        }
                    }
                    launch {
                        val album = musicRepository.getAlbumByKey(type.albumKey).first()
                        if (album != null) {
                            musicRepository.getMoreByArtist(album.artist, type.albumKey).collect {
                                _moreByArtist.value = it
                            }
                        }
                    }
                }

                // Collect Artist Shelves (Popular, Albums, Appears On)
                if (type is DetailType.ArtistDetail) {
                    launch {
                        musicRepository.getPopularSongsByArtist(type.artistKey, limit = 5).collect {
                            _popularTracks.value = it
                        }
                    }
                    launch {
                        musicRepository.getAlbumsByArtist(type.artistKey).collect {
                            _artistAlbums.value = it
                        }
                    }
                    launch {
                        musicRepository.getAppearsOnByArtist(type.artistKey).collect {
                            _appearsOnTracks.value = it
                        }
                    }
                }
            }
        }
    }

    fun toggleSave() {
        _isSaved.value = !_isSaved.value
    }

    fun removeSongFromPlaylist(songKey: String) {
        val type = currentType
        if (type is DetailType.PlaylistDetail) {
            viewModelScope.launch {
                playlistRepository.removeSongFromPlaylist(type.playlistId, songKey)
            }
        }
    }

    fun renamePlaylist(newName: String) {
        val type = currentType
        if (type is DetailType.PlaylistDetail) {
            viewModelScope.launch {
                playlistRepository.renamePlaylist(type.playlistId, newName)
                _detailTitle.value = newName
            }
        }
    }

    fun deletePlaylist(onComplete: () -> Unit) {
        val type = currentType
        if (type is DetailType.PlaylistDetail) {
            viewModelScope.launch {
                playlistRepository.deletePlaylist(type.playlistId)
                onComplete()
            }
        }
    }
}
