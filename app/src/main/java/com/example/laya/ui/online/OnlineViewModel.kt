package com.example.laya.ui.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.StreamingConnectionException
import com.example.laya.domain.model.Song
import com.example.laya.data.repository.InsightPeriod
import com.example.laya.data.repository.InsightRange
import com.example.laya.data.repository.calculateOnlineInsights
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.data.repository.OnlineDiscovery
import com.example.laya.data.repository.DiscoveryShelf
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.relevanceToQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import com.example.laya.playback.player.LayaPlayerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OnlineSearchState(
    val query: String = "",
    val songs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val offline: Boolean = false,
    val nextPage: Int? = null,
    val localSongs: List<Song> = emptyList(),
    val localLoading: Boolean = false,
    val localFailed: Boolean = false,
    val connectionMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OnlineViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: LayaMusicRepository,
    private val libraryRepository: OnlineLibraryRepository,
    private val musicRepository: MusicRepository,
    private val discovery: OnlineDiscovery,
    private val savedState: SavedStateHandle,
    private val player: LayaPlayerManager
) : ViewModel() {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(OnlineSearchState(offline = !hasNetwork()))
    val state = _state.asStateFlow()
    val currentSong = player.currentSong
    val isPlaying = player.isPlaying
    internal val library = libraryRepository.library.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnlineLibrary())
    internal val discoveryShelves = combine(library, state.map { it.offline }.distinctUntilChanged()) { data, offline ->
        data to offline
    }.distinctUntilChangedBy { (data, offline) ->
        listOf(data.recentTracks.firstOrNull(), data.favourites.take(3), data.hidden, offline)
    }.mapLatest { (data, offline) ->
        if (offline) emptyList<DiscoveryShelf>() else discovery.shelves(data)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal fun insights(period: InsightPeriod, custom: InsightRange?) = kotlinx.coroutines.flow.flow {
        val today = LocalDate.now()
        val range = period.range(today, null, custom)
        val first = if (period == InsightPeriod.ALL) "0000-01-01" else range.previous().start.toString()
        val data = combine(libraryRepository.catalogue, libraryRepository.hours(first, range.end.toString()),
            libraryRepository.firstListens) { library, hours, firstListens ->
            if (library.readFailed) InsightsState.Failed
            else {
                val firstDates = firstListens.mapNotNull { value ->
                    runCatching { LocalDate.parse(value.day) }.getOrNull()?.let { value.trackKey to it }
                }.toMap()
                val keys = (firstDates.keys + library.listening.map { it.key } + hours.map { it.trackKey }).toList()
                val songs = library.songs(keys).associateBy(Song::stableSongKey)
                InsightsState.Ready(calculateOnlineInsights(library.listening, hours, songs, period, today, custom, firstDates))
            }
        }
        data.collect { emit(it) }
    }.catch {
        if (it is CancellationException) throw it
        emit(InsightsState.Failed)
    }.flowOn(Dispatchers.Default)

    private val _playlistSuggestions = MutableStateFlow<List<Song>>(emptyList())
    val playlistSuggestions = _playlistSuggestions.asStateFlow()

    internal suspend fun recommendForPlaylist(tracks: List<Song>) {
        _playlistSuggestions.value = emptyList()
        val seed = tracks.firstOrNull() ?: return
        _playlistSuggestions.value = discovery.recommend(seed, tracks.mapTo(mutableSetOf(), Song::stableSongKey))
    }

    internal val queue = player.queueManager.onlineQueue
    internal fun queuedSong(key: String) = player.queueManager.onlineSong(key)
    internal fun resumeQueue() = player.resumeMode(online = true)
    internal fun favourite(song: Song) = write {
        if (song.isOnline) libraryRepository.toggleFavourite(song)
        else musicRepository.toggleLike(song.stableSongKey)
    }
    internal fun favouriteArtist(name: String, songs: List<Song>) = write { libraryRepository.toggleFavouriteArtist(name, songs) }
    internal fun hide(song: Song) = player.queueManager.hideOnlineTrack(song)
    internal fun unhide(key: String) = write { libraryRepository.setNotInterested(key, false) }
    internal fun radio(songs: List<Song>, title: String) = player.startOnlineRadio(songs, title)
    internal fun savePlaylist(name: String, songs: List<Song>, description: String = "", artwork: String? = null) =
        write { libraryRepository.savePlaylist(name, songs, description, artwork) }
    internal fun editPlaylist(id: String, name: String, description: String, artwork: String?) =
        write { libraryRepository.editPlaylist(id, name, description, artwork) }
    internal fun addSongsToPlaylist(id: String, tracks: List<Song>) = write {
        val added = libraryRepository.appendAll(id, tracks)
        _message.value = if (added == 0) "Those tracks are already in the playlist" else "$added tracks added"
    }
    internal fun removeSongs(id: String, keys: Set<String>) = write { libraryRepository.removeAll(id, keys) }
    internal fun reorderPlaylist(id: String, keys: List<String>) = write { libraryRepository.reorder(id, keys) }
    internal fun markPlaylistPlayed(id: String) = write { libraryRepository.markPlaylistPlayed(id) }
    internal fun enqueuePlaylist(tracks: List<Song>) = player.queueManager.addOnlinePlaylistToQueue(tracks)
    internal fun addToPlaylist(playlist: String, song: Song) = write { libraryRepository.append(playlist, song) }
    internal fun createPlaylist(name: String, song: Song? = null) = write { libraryRepository.createPlaylist(name, song) }
    internal fun renamePlaylist(id: String, name: String) = write { libraryRepository.renamePlaylist(id, name) }
    internal fun removePlaylist(id: String) = write { libraryRepository.deletePlaylist(id) }
    internal fun removeFromPlaylist(id: String, song: Song) = write { libraryRepository.remove(id, song.stableSongKey) }
    internal fun moveInPlaylist(id: String, song: Song, offset: Int) = write {
        libraryRepository.move(id, song.stableSongKey, offset)
    }
    internal fun clearSearches() = write { libraryRepository.clearSearches() }
    private var request: Job? = null
    private var generation = 0L
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun dismissMessage() { _message.value = null }

    private fun write(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _message.value = "Couldn't save the online library. Try again."
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateNetwork()
        override fun onLost(network: Network) = updateNetwork()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = updateNetwork()
    }

    private val observingNetwork = try {
        connectivity.registerDefaultNetworkCallback(networkCallback)
        true
    } catch (_: RuntimeException) {
        false
    }

    init {
        viewModelScope.launch {
            state.map { it.query.trim() }.distinctUntilChanged().collectLatest { term ->
                if (term.isBlank()) return@collectLatest
                try {
                    musicRepository.getAllSongs().collectLatest { songs ->
                        val local = withContext(Dispatchers.Default) {
                            songs.asSequence().filterNot { it.isOnline }.map { it to relevanceToQuery(it, term) }
                                .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.toList()
                        }
                        if (_state.value.query.trim() == term) _state.value = _state.value.copy(
                            localSongs = local, localLoading = false, localFailed = false
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (_state.value.query.trim() == term) _state.value = _state.value.copy(
                        localFailed = true, localLoading = false
                    )
                }
            }
        }
        savedState.get<String>("onlineQuery")?.takeIf(String::isNotBlank)?.let(::setQuery)
    }

    private fun hasNetwork(): Boolean =
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun updateNetwork() {
        viewModelScope.launch {
            val old = _state.value
            val offline = !hasNetwork()
            if (old.offline == offline) return@launch
            if (offline) {
                generation++
                request?.cancel()
            }
            _state.value = old.copy(offline = offline, loading = false)
            if (!offline && old.nextPage != null) retry()
        }
    }

    fun setQuery(value: String) {
        if (_state.value.query == value) return
        generation++
        request?.cancel()
        savedState["onlineQuery"] = value
        val page = 1.takeIf { value.isNotBlank() }
        _state.value = OnlineSearchState(query = value, offline = !hasNetwork(), nextPage = page,
            localSongs = _state.value.localSongs.takeIf { _state.value.query.trim() == value.trim() }.orEmpty(),
            localLoading = value.isNotBlank() && _state.value.query.trim() != value.trim())
        if (page != null) load(page, debounce = true)
    }

    fun retry() {
        val current = _state.value
        if (current.loading) return
        val offline = !hasNetwork()
        _state.value = current.copy(offline = offline)
        if (!offline) current.nextPage?.let { load(it) }
    }

    fun loadNext() {
        val current = _state.value
        if (!current.failed && !current.offline && !current.loading && current.nextPage != 1) {
            current.nextPage?.let { load(it) }
        }
    }

    private fun load(page: Int, debounce: Boolean = false) {
        val initial = _state.value
        if (initial.offline) return
        _state.value = initial.copy(loading = true, failed = false, connectionMessage = null)
        val version = ++generation
        request = viewModelScope.launch {
            if (debounce) delay(400)
            val result = repository.searchSongs(initial.query.trim(), page)
            ensureActive()
            if (version != generation) return@launch
            val current = _state.value
            if (page == 1 && result.isSuccess) write { libraryRepository.rememberSearch(initial.query.trim()) }
            _state.value = result.fold(
                onSuccess = { response ->
                    val songs = (current.songs + response.songs).distinctBy(Song::stableSongKey)
                    current.copy(
                        songs = songs,
                        loading = false,
                        nextPage = (page + 1).takeIf { response.hasMore && songs.size > current.songs.size }
                    )
                },
                onFailure = {
                    val issue = (it as? StreamingConnectionException)?.issue
                    current.copy(loading = false, failed = true, offline = !hasNetwork(),
                        connectionMessage = issue?.message)
                }
            )
        }
    }

    fun playNext(song: Song) = player.queueManager.playNext(song)
    fun addToQueue(song: Song) = player.queueManager.addToQueue(song)

    override fun onCleared() {
        if (observingNetwork) connectivity.unregisterNetworkCallback(networkCallback)
    }
}
