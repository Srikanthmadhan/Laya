package com.example.laya.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.PlaybackQueueManager
import com.example.laya.data.repository.LyricsRepository
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Artist
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.online.OnlineCollection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

enum class SearchResultCategory {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
    LYRICS
}

internal enum class SearchScope { ALL, OFFLINE, ONLINE }
internal enum class LocalSearchStatus { LOADING, READY, FAILED }

internal data class CatalogueResults(
    val query: String = "",
    val songs: List<Song> = emptyList(),
    val nextPage: Int? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val albums: List<com.example.laya.data.remote.LayaAlbum> = emptyList(),
    val artists: List<com.example.laya.data.remote.LayaArtist> = emptyList()
)

@OptIn(kotlinx.coroutines.FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val lyricsRepository: LyricsRepository,
    private val catalogue: LayaMusicRepository,
    private val onlineLibrary: OnlineLibraryRepository,
    private val queue: PlaybackQueueManager,
    private val savedState: SavedStateHandle
) : ViewModel() {

    val searchQuery = savedState.getMutableStateFlow("query", "")
    val categoryFilter = savedState.getMutableStateFlow("category", SearchResultCategory.ALL)
    internal val source = savedState.getMutableStateFlow("source", SearchScope.ALL)
    internal val online = onlineLibrary.catalogue.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), OnlineLibrary()
    )
    private val _remote = MutableStateFlow(CatalogueResults())
    internal val remote = _remote.asStateFlow()
    private var remoteRequest: Job? = null
    private var remoteGeneration = 0
    private val localRetry = MutableStateFlow(0)
    private val _localStatus = MutableStateFlow(LocalSearchStatus.READY)
    internal val localStatus = _localStatus.asStateFlow()

    val genres: StateFlow<List<String>> = musicRepository.getGenres()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<String>> = musicRepository.getFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentSearches: StateFlow<ArrayList<String>> =
        savedState.getStateFlow("recentSearches", arrayListOf())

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
            combine(searchQuery, localRetry) { query, _ -> query }
                .collectLatest { query ->
                    if (query.isNotBlank()) {
                        val term = query.trim()
                        _localStatus.value = LocalSearchStatus.LOADING
                        try {
                            performSearch(term)
                            _localStatus.value = LocalSearchStatus.READY
                            delay(450)
                            recordRecentSearch(term)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            _localStatus.value = LocalSearchStatus.FAILED
                        }
                    } else {
                        clearResults()
                        _localStatus.value = LocalSearchStatus.READY
                    }
                }
        }
        viewModelScope.launch {
            combine(searchQuery, source) { query, scope ->
                query.trim().takeUnless { scope == SearchScope.OFFLINE }.orEmpty()
            }.distinctUntilChanged().collect { query ->
                remoteRequest?.cancel()
                remoteGeneration++
                _remote.value = CatalogueResults(query, nextPage = 1.takeIf { query.isNotEmpty() })
                if (query.isNotEmpty()) loadRemote(debounce = true)
            }
        }
    }

    private suspend fun performSearch(query: String) {
        clearResults()
        val allSongs = musicRepository.getAllSongs().first()
        val allAlbums = musicRepository.getAlbums().first()
        val allArtists = musicRepository.getArtists().first()
        val allPlaylists = playlistRepository.getAllPlaylists().first()
        val matchingKeys = lyricsRepository.searchLyrics(query).toSet()
        val (matchedSongs, matchedAlbums, matchedArtists, matchedPlaylists, matchedLyrics) =
            withContext(Dispatchers.Default) {
                val songs = allSongs.sortedMatches(query) { listOf(it.title, it.artist, it.album) }
                val albums = allAlbums.sortedMatches(query) { listOf(it.title, it.artist) }
                val artists = allArtists.sortedMatches(query) { listOf(it.name) }
                val playlists = allPlaylists.sortedMatches(query) { listOf(it.name) }
                val lyrics = if (matchingKeys.isNotEmpty()) {
                    allSongs.filter { matchingKeys.contains(it.stableSongKey) }
                } else {
                    emptyList()
                }
                SearchMatchBundle(songs, albums, artists, playlists, lyrics)
            }
        _songResults.value = matchedSongs
        _albumResults.value = matchedAlbums
        _artistResults.value = matchedArtists
        _playlistResults.value = matchedPlaylists
        _lyricsMatchSongs.value = matchedLyrics
    }

    private data class SearchMatchBundle(
        val songs: List<Song>,
        val albums: List<Album>,
        val artists: List<Artist>,
        val playlists: List<Playlist>,
        val lyrics: List<Song>
    )

    private fun clearResults() {
        _songResults.value = emptyList()
        _albumResults.value = emptyList()
        _artistResults.value = emptyList()
        _playlistResults.value = emptyList()
        _lyricsMatchSongs.value = emptyList()
    }

    fun clearRecentSearches() {
        savedState["recentSearches"] = arrayListOf<String>()
    }

    fun removeRecentSearch(query: String) {
        savedState["recentSearches"] = ArrayList(recentSearches.value.filter { it != query })
    }

    internal fun recordRecentSearch(query: String) {
        val term = query.trim()
        if (term.isBlank()) return
        val history = recentSearches.value.filterNot { it.equals(term, ignoreCase = true) }
        savedState["recentSearches"] = ArrayList((listOf(term) + history).take(10))
    }

    internal fun retryLocalSearch() {
        localRetry.value++
    }

    internal fun loadRemote(debounce: Boolean = false) {
        val start = _remote.value
        val page = start.nextPage ?: return
        if (start.loading || start.query != searchQuery.value.trim()) return
        val version = ++remoteGeneration
        _remote.value = start.copy(loading = true, failed = false)
        remoteRequest = viewModelScope.launch {
            if (debounce) delay(300)
            val result = catalogue.searchCatalogue(start.query, page)
            ensureActive()
            if (version != remoteGeneration || start.query != searchQuery.value.trim() ||
                source.value == SearchScope.OFFLINE) return@launch
            _remote.value = result.fold(
                onSuccess = { response ->
                    val combined = (start.songs + response.songs).distinctBy(Song::stableSongKey)
                    val albums = (start.albums + response.albums).distinctBy { it.id }
                    val artists = (start.artists + response.artists).distinctBy { it.id }
                    start.copy(
                        songs = combined,
                        albums = albums,
                        artists = artists,
                        nextPage = if (response.albumSearchFailed) page else (page + 1).takeIf { response.hasMore && (combined.size > start.songs.size || albums.size > start.albums.size) },
                        loading = false,
                        failed = response.albumSearchFailed
                    )
                },
                onFailure = { start.copy(loading = false, failed = true) }
            )
        }
    }

    internal suspend fun fetchAlbum(collection: OnlineCollection) = catalogue.albumDetails(collection.albumId, collection.songs.firstOrNull(), collection.seedTrackKey)
    internal suspend fun fetchArtist(collection: OnlineCollection, sort: com.example.laya.data.remote.ArtistSongSort) =
        catalogue.artistProfile(collection.artistId, collection.title, collection.seedTrackKey ?: collection.songs.firstOrNull()?.stableSongKey, sort)
    internal suspend fun loadMoreArtistSongs(profile: com.example.laya.data.remote.LayaArtistProfile) =
        catalogue.loadMoreArtistSongs(profile)
    internal suspend fun fetchCataloguePlaylist(playlistId: String) =
        catalogue.cataloguePlaylistDetails(playlistId)

    internal fun playNext(song: Song) = queue.playNext(song)
    internal fun addToQueue(song: Song) = queue.addToQueue(song)
    internal fun toggleArtist(name: String, songs: List<Song>) = viewModelScope.launch {
        onlineLibrary.toggleFavouriteArtist(name, songs)
    }
}

internal fun <T> List<T>.sortedMatches(query: String, fields: (T) -> List<String>): List<T> {
    val term = catalogText(query)
    if (term.isBlank()) return emptyList()
    val words = term.split(' ')
    return mapNotNull { item ->
        val values = fields(item).map(::catalogText)
        val score = when {
            term in values -> 4
            values.any { it.startsWith(term) } -> 3
            values.any { term in it } -> 2
            words.all { word -> values.any { word in it } } -> 1
            words.all { word -> values.any { field ->
                field.split(' ').any { candidate -> withinOneEdit(word, candidate) }
            } } -> 1
            else -> 0
        }
        (item to score).takeIf { score > 0 }
    }.sortedByDescending { it.second }.map { it.first }
}

private fun withinOneEdit(query: String, candidate: String): Boolean {
    if (query == candidate) return true
    if (query.length < 4 || kotlin.math.abs(query.length - candidate.length) > 1) return false
    val firstDifference = query.commonPrefixWith(candidate).length
    return when {
        query.length == candidate.length ->
            query.substring(firstDifference + 1) == candidate.substring(firstDifference + 1)
        query.length < candidate.length ->
            query.substring(firstDifference) == candidate.substring(firstDifference + 1)
        else -> query.substring(firstDifference + 1) == candidate.substring(firstDifference)
    }
}

internal fun crossSourceMatches(offline: List<Song>, online: List<Song>): List<Pair<Song, Song>> {
    fun identity(song: Song) = catalogText(song.title) to catalogText(song.artist)
    val local = offline.groupBy(::identity)
    val remote = online.groupBy(::identity)
    return local.mapNotNull { (key, localCopies) ->
        val first = localCopies.singleOrNull() ?: return@mapNotNull null
        val second = remote[key]?.singleOrNull() ?: return@mapNotNull null
        if (key.first.isBlank() || key.second.isBlank() || first.durationMs <= 0 || second.durationMs <= 0 ||
            kotlin.math.abs(first.durationMs - second.durationMs) > 3_000) return@mapNotNull null
        first to second
    }
}

internal fun creditedArtistCollections(songs: List<Song>): List<OnlineCollection> =
    songs.distinctBy(Song::stableSongKey).flatMap { song ->
        ArtistCreditParser.parse(song.artist, song.title).mapNotNull { credit ->
            catalogText(credit.name).takeIf(String::isNotEmpty)?.let { key ->
                key to (credit.name to song)
            }
        }
    }.groupBy({ it.first }, { it.second }).map { (key, credits) ->
        val tracks = credits.map { it.second }.distinctBy(Song::stableSongKey)
        OnlineCollection(
            key = key,
            title = credits.first().first,
            subtitle = "",
            artwork = tracks.firstNotNullOfOrNull(Song::artworkUri),
            songs = tracks,
            kind = CollectionKind.ARTIST,
            listenedMs = 0
        )
    }
