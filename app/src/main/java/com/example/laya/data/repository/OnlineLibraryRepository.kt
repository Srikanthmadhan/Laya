package com.example.laya.data.repository

import androidx.room.withTransaction
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.OnlineStateEntity
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.domain.model.Song
import java.time.ZonedDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Serializable
internal data class OnlinePlaylist(
    val id: String,
    val name: String,
    val keys: List<String> = emptyList(),
    val description: String = "",
    val artwork: String? = null,
    val addedAt: Long = 0L,
    val playedAt: Long = 0L
)

@Serializable
internal data class OnlineListening(
    val day: String,
    val key: String,
    val listenedMs: Long = 0,
    val plays: Int = 0,
    val skips: Int = 0,
    val estimatedBytes: Long = 0,
    val completions: Int = 0,
    val sessions: Int = 0,
    val completionPercentTotal: Long = 0,
    val recommendedPlays: Int = 0,
    val recommendedSkips: Int = 0,
    val recommendedCompletions: Int = 0,
    val recommendedFavourites: Int = 0
)

@Serializable
internal data class OnlineLibrary(
    val tracks: Map<String, LayaOnlineTrack> = emptyMap(),
    val favourites: List<String> = emptyList(),
    val playlists: List<OnlinePlaylist> = emptyList(),
    val recentTracks: List<String> = emptyList(),
    val searches: List<String> = emptyList(),
    val listening: List<OnlineListening> = emptyList(),
    val autoplayEnabled: Boolean = false,
    val hidden: Set<String> = emptySet(),
    val favouriteArtists: Set<String> = emptySet(),
    val playlistAdds: Map<String, Int> = emptyMap(),
    @Transient val readFailed: Boolean = false
) {
    fun songs(keys: List<String>): List<Song> = keys.mapNotNull { key ->
        tracks[key]?.toSong()?.copy(isLiked = key in favourites)
    }
}

@Singleton
class OnlineLibraryRepository @Inject constructor(private val database: LayaDatabase) {
    private val storageJson = Json { ignoreUnknownKeys = true }
    private val dao = database.onlineStateDao()
    private val activity = database.onlineActivityDao()
    private val writes = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    init {
        scope.launch {
            for (write in writes) {
                try {
                    write()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w("OnlineLibrary", "Could not save listening activity: ${failure.javaClass.simpleName}")
                }
            }
        }
    }
    internal val catalogue = dao.observeLibrary().distinctUntilChanged().map { payload ->
        try {
            if (payload?.startsWith('!') == true) database.withTransaction { decode(readLibrary()) }
            else decode(payload)
        } catch (_: IllegalArgumentException) {
            OnlineLibrary(readFailed = true)
        }
    }.catch { error ->
        if (error is CancellationException) throw error
        emit(OnlineLibrary(readFailed = true))
    }.flowOn(Dispatchers.Default)

    internal val library = combine(catalogue, activity.observeDaily()) { state, daily ->
        state.copy(listening = state.listening + daily)
    }.flowOn(Dispatchers.Default)
    internal fun hours(first: String, last: String) = activity.observeHours(first, last)
    internal val firstListens = activity.observeFirstListens()

    internal suspend fun settingsSnapshot(): OnlineLibrary = database.withTransaction { decode(readLibrary()) }

    internal suspend fun snapshot(): OnlineLibrary = database.withTransaction {
        val state = decode(readLibrary())
        state.copy(listening = state.listening + activity.daily())
    }

    suspend fun setAutoplay(enabled: Boolean) = edit { it.copy(autoplayEnabled = enabled) }

    suspend fun setNotInterested(key: String, hidden: Boolean, song: Song? = null) = edit { state ->
        val updated = if (hidden && song?.isOnline == true) state.withSong(song) else state
        updated.copy(hidden = if (hidden) state.hidden + key else state.hidden - key)
    }

    suspend fun toggleFavouriteArtist(name: String, songs: List<Song> = emptyList()) = edit { state ->
        val artist = name.trim()
        if (artist.isEmpty()) state else if (artist in state.favouriteArtists) {
            state.copy(favouriteArtists = state.favouriteArtists - artist)
        } else {
            songs.filter(Song::isOnline).take(20).fold(state) { library, song -> library.withSong(song) }
                .copy(favouriteArtists = state.favouriteArtists + artist)
        }
    }

    private fun decode(payload: String?) =
        payload?.let { storageJson.decodeFromString<OnlineLibrary>(it) } ?: OnlineLibrary()

    // A large imported library can exceed Android's CursorWindow for one TEXT value.
    // Each read is inside a transaction so all chunks come from the same snapshot.
    private suspend fun readLibrary(): String? {
        val length = dao.payloadLength("library") ?: return null
        if (length <= 131_072) return dao.read("library")
        return buildString(length) {
            for (start in 1..length step 131_072) append(checkNotNull(dao.payloadChunk("library", start)))
        }
    }

    private suspend fun edit(transform: (OnlineLibrary) -> OnlineLibrary) = database.withTransaction {
        val current = decode(readLibrary())
        val updated = transform(current)
        if (updated != current) {
            val payload = Json.encodeToString(updated)
            dao.write(OnlineStateEntity("library", payload))
            if (payload.length > 131_072) {
                dao.write(OnlineStateEntity("library-revision", UUID.randomUUID().toString()))
            }
        }
    }

    suspend fun toggleFavourite(song: Song): Boolean {
        if (!song.isOnline) return false
        var liked = false
        database.withTransaction {
            edit { state ->
                val key = song.stableSongKey
                liked = key !in state.favourites
                state.withSong(song).copy(favourites = if (liked) listOf(key) + state.favourites else state.favourites - key)
            }
            if (liked && activity.wasRecommended(song.stableSongKey)) {
                val now = ZonedDateTime.now()
                recordHour(OnlineHour(now.toLocalDate().toString(), now.hour, song.stableSongKey, recommendedFavourites = 1))
            }
        }
        return liked
    }

    suspend fun createPlaylist(name: String, song: Song? = null) =
        savePlaylist(name, listOfNotNull(song))

    internal suspend fun cacheSong(song: Song) = edit { state ->
        if (song.isOnline) state.withSong(song) else state
    }

    suspend fun savePlaylist(name: String, songs: List<Song>, description: String = "", artwork: String? = null) = edit { state ->
        val title = name.trim()
        if (title.isEmpty()) state else {
            val tracks = songs.filter { it.isOnline }.distinctBy(Song::stableSongKey)
            val library = tracks.fold(state) { current, song -> current.withSong(song) }
            val playlist = OnlinePlaylist(UUID.randomUUID().toString(), title, tracks.map(Song::stableSongKey),
                description.trim(), artwork, addedAt = System.currentTimeMillis())
            library.copy(playlists = library.playlists + playlist, playlistAdds = state.trackAdditions(playlist.keys))
        }
    }

    // Imports use their job ID as the stable playlist ID and preserve repeated entries.
    internal suspend fun saveImportedPlaylist(
        id: String, name: String, songs: List<Song>, expectedKeys: List<String>,
        replaceName: Boolean = false
    ): Boolean {
        var saved = false
        edit { state ->
            val previous = state.playlists.firstOrNull { it.id == id }
            if (previous != null && previous.keys != expectedKeys) return@edit state
            val entries = songs.filter(Song::isOnline)
            val tracks = entries.distinctBy(Song::stableSongKey).filterNot { it.stableSongKey in state.tracks }.associate { song ->
                song.stableSongKey to LayaOnlineTrack.fromSong(song)
            }
            val playlist = (previous ?: OnlinePlaylist(id, name, addedAt = System.currentTimeMillis()))
                .copy(name = if (replaceName) name else previous?.name ?: name, keys = entries.map(Song::stableSongKey))
            saved = true
            state.copy(tracks = state.tracks + tracks,
                playlists = if (previous == null) state.playlists + playlist
                    else state.playlists.map { if (it.id == id) playlist else it })
        }
        return saved
    }

    internal suspend fun undoImportedPlaylist(id: String, expectedKeys: List<String>): Boolean {
        var removed = false
        edit { state ->
            val previous = state.playlists.firstOrNull { it.id == id } ?: return@edit state
            if (previous.keys != expectedKeys) return@edit state
            removed = true
            state.copy(playlists = state.playlists.filterNot { it.id == id })
        }
        return removed
    }

    suspend fun editPlaylist(id: String, name: String, description: String, artwork: String?) = edit { state ->
        if (name.isBlank()) state else state.copy(playlists = state.playlists.map {
            if (it.id == id) it.copy(name = name.trim(), description = description.trim(), artwork = artwork) else it
        })
    }

    suspend fun renamePlaylist(id: String, name: String) = edit { state ->
        if (name.isBlank()) state else state.copy(playlists = state.playlists.map {
            if (it.id == id) it.copy(name = name.trim()) else it
        })
    }

    suspend fun markPlaylistPlayed(id: String) = edit { state ->
        state.copy(playlists = state.playlists.map {
            if (it.id == id) it.copy(playedAt = System.currentTimeMillis()) else it
        })
    }

    suspend fun deletePlaylist(id: String) = edit { state ->
        state.copy(playlists = state.playlists.filterNot { it.id == id })
    }

    suspend fun append(id: String, song: Song) = appendAll(id, listOf(song))

    suspend fun appendAll(id: String, songs: List<Song>): Int {
        var count = 0
        edit { state ->
            val target = state.playlists.firstOrNull { it.id == id } ?: return@edit state
            val existing = target.keys.toMutableSet()
            val additions = songs.filter { it.isOnline && existing.add(it.stableSongKey) }
            count = additions.size
            val keys = additions.map(Song::stableSongKey)
            additions.fold(state) { library, song -> library.withSong(song) }.copy(
                playlists = state.playlists.map { if (it.id == id) it.copy(keys = it.keys + keys) else it },
                playlistAdds = state.trackAdditions(keys)
            )
        }
        return count
    }

    suspend fun removeAll(id: String, keys: Set<String>) = edit { state ->
        state.copy(playlists = state.playlists.map { if (it.id == id) it.copy(keys = it.keys.filterNot(keys::contains)) else it })
    }

    suspend fun reorder(id: String, keys: List<String>) = edit { state ->
        state.copy(playlists = state.playlists.map { list ->
            if (list.id == id && keys.size == list.keys.size && keys.toSet() == list.keys.toSet()) list.copy(keys = keys)
            else list
        })
    }

    suspend fun remove(id: String, key: String) = edit { state ->
        state.copy(playlists = state.playlists.map { if (it.id == id) it.copy(keys = it.keys - key) else it })
    }

    suspend fun move(id: String, key: String, offset: Int) = edit { state ->
        state.copy(playlists = state.playlists.map { playlist ->
            val index = playlist.keys.indexOf(key)
            val target = index + offset
            if (playlist.id != id || index < 0 || target !in playlist.keys.indices) playlist
            else playlist.copy(keys = playlist.keys.toMutableList().apply { add(target, removeAt(index)) })
        })
    }

    suspend fun rememberSearch(query: String) = edit { state ->
        state.copy(searches = (listOf(query) + state.searches.filterNot { it.equals(query, ignoreCase = true) }).take(20))
    }

    suspend fun clearSearches() = edit { it.copy(searches = emptyList()) }

    suspend fun clearListeningHistory() = database.withTransaction {
        activity.clearAllHours()
        edit { it.copy(recentTracks = emptyList(), listening = emptyList()) }
    }

    fun record(
        song: Song, elapsedMs: Long, estimatedBytes: Long, played: Boolean, skipped: Boolean,
        completed: Boolean = false, completionPercent: Int? = null
    ) {
        val now = ZonedDateTime.now()
        recordHours(song, listOf(OnlineHour(now.toLocalDate().toString(), now.hour, song.stableSongKey,
            listenedMs = elapsedMs, estimatedBytes = estimatedBytes, plays = if (played) 1 else 0,
            skips = if (skipped) 1 else 0, completions = if (completed) 1 else 0,
            sessions = if (completionPercent == null) 0 else 1, completionPercentTotal = completionPercent?.toLong() ?: 0)))
    }

    internal fun recordHours(song: Song, hours: List<OnlineHour>) {
        if (!song.isOnline || hours.isEmpty()) return
        writes.trySend {
            database.withTransaction { hours.forEach { recordHour(it) } }
            edit { state ->
                val key = song.stableSongKey
                val recent = if (hours.any { it.plays > 0 } && state.recentTracks.firstOrNull() != key) {
                    (listOf(key) + (state.recentTracks - key)).take(120)
                } else state.recentTracks
                state.withSong(song).copy(recentTracks = recent)
            }
        }
    }

    private suspend fun recordHour(delta: OnlineHour) {
        val previous = activity.get(delta.day, delta.hour, delta.trackKey)
        activity.upsert(previous?.plus(delta) ?: delta)
    }

    private fun OnlineLibrary.trackAdditions(keys: List<String>): Map<String, Int> =
        playlistAdds.toMutableMap().apply { keys.forEach { key -> this[key] = (this[key] ?: 0) + 1 } }

    private fun OnlineLibrary.withSong(song: Song): OnlineLibrary {
        val key = song.stableSongKey
        val previous = tracks[key]
        val updated = LayaOnlineTrack.fromSong(song).let { track ->
            track.copy(
                traits = JsonObject(previous?.traits.orEmpty() + track.traits.orEmpty()),
                image = track.image ?: previous?.image,
                catalogueAlbumId = track.catalogueAlbumId ?: previous?.catalogueAlbumId
            )
        }
        return if (updated == previous) this else copy(tracks = tracks + (key to updated))
    }
}
