package com.example.laya.data.repository

import androidx.room.withTransaction
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.local.db.entity.SongEntity
import com.example.laya.data.local.mediastore.MediaStoreScanner
import com.example.laya.data.local.mediastore.reconcileLibrary
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Artist
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.LayaDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepository @Inject constructor(
    private val songDao: SongDao,
    private val mediaStoreScanner: MediaStoreScanner,
    private val preferenceManager: PreferenceManager,
    private val database: LayaDatabase
) {
    private val scanMutex = Mutex()

    internal fun libraryChanges() = mediaStoreScanner.changes()

    fun getAllSongs(): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { list -> list.map { it.toDomain() } }.flowOn(Dispatchers.Default)

    fun getSongByKey(key: String): Flow<Song?> =
        songDao.getSongByKeyFlow(key).map { it?.toDomain() }

    fun isSongLiked(songKey: String): Flow<Boolean> =
        songDao.isSongLikedFlow(songKey).map { it ?: false }

    suspend fun getSongByKeyDirect(key: String): Song? =
        songDao.getSongByKey(key)?.toDomain()

    suspend fun getSongsByKeys(keys: List<String>): Map<String, Song> =
        keys.distinct().chunked(500)
            .flatMap { songDao.getSongsByKeys(it) }
            .associate { it.stableSongKey to it.toDomain() }

    fun getLikedSongs(): Flow<List<Song>> =
        songDao.getLikedSongsFlow().map { list -> list.map { it.toDomain() } }

    /**
     * Resolves albums grouped by albumId or by (normalized album title + album artist).
     * Resolves artwork per album: first track with non-empty artwork, else first track's artwork.
     */
    fun getAlbums(): Flow<List<Album>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.groupBy { entity ->
                Album.generateKey(entity.albumId, entity.album, entity.artist)
            }.map { (key, songList) ->
                val firstWithArt = songList.firstOrNull { !it.artworkUri.isNullOrBlank() } ?: songList.first()
                Album(
                    id = firstWithArt.albumId,
                    title = firstWithArt.album.ifBlank { "Unknown Album" },
                    artist = firstWithArt.artist.ifBlank { "Unknown Artist" },
                    artistId = firstWithArt.artistId,
                    songCount = songList.size,
                    artworkUri = firstWithArt.artworkUri,
                    year = songList.maxOfOrNull { it.year } ?: 0,
                    key = key
                )
            }.sortedBy { it.title.lowercase() }
        }.flowOn(Dispatchers.Default)

    fun getRecentlyPlayedAlbums(limit: Int = 20): Flow<List<Album>> =
        songDao.getRecentlyPlayed(100).map { songs ->
            val seenKeys = mutableSetOf<String>()
            val result = mutableListOf<Album>()
            for (entity in songs) {
                val key = Album.generateKey(entity.albumId, entity.album, entity.artist)
                if (seenKeys.add(key)) {
                    result.add(
                        Album(
                            id = entity.albumId,
                            title = entity.album.ifBlank { "Unknown Album" },
                            artist = entity.artist.ifBlank { "Unknown Artist" },
                            artistId = entity.artistId,
                            artworkUri = entity.artworkUri,
                            year = entity.year,
                            key = key
                        )
                    )
                    if (result.size >= limit) break
                }
            }
            result
        }.flowOn(Dispatchers.Default)

    fun getRecentlyAddedAlbums(limit: Int = 20): Flow<List<Album>> =
        songDao.getRecentlyAdded(100).map { songs ->
            val seenKeys = mutableSetOf<String>()
            val result = mutableListOf<Album>()
            for (entity in songs) {
                val key = Album.generateKey(entity.albumId, entity.album, entity.artist)
                if (seenKeys.add(key)) {
                    result.add(
                        Album(
                            id = entity.albumId,
                            title = entity.album.ifBlank { "Unknown Album" },
                            artist = entity.artist.ifBlank { "Unknown Artist" },
                            artistId = entity.artistId,
                            artworkUri = entity.artworkUri,
                            year = entity.year,
                            key = key
                        )
                    )
                    if (result.size >= limit) break
                }
            }
            result
        }.flowOn(Dispatchers.Default)

    fun getMostPlayedAlbums(limit: Int = 20): Flow<List<Album>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.groupBy { entity ->
                Album.generateKey(entity.albumId, entity.album, entity.artist)
            }.map { (key, songList) ->
                val firstWithArt = songList.firstOrNull { !it.artworkUri.isNullOrBlank() } ?: songList.first()
                val totalPlayCount = songList.sumOf { it.playCount }
                Pair(
                    totalPlayCount,
                    Album(
                        id = firstWithArt.albumId,
                        title = firstWithArt.album.ifBlank { "Unknown Album" },
                        artist = firstWithArt.artist.ifBlank { "Unknown Artist" },
                        artistId = firstWithArt.artistId,
                        songCount = songList.size,
                        artworkUri = firstWithArt.artworkUri,
                        year = songList.maxOfOrNull { it.year } ?: 0,
                        key = key
                    )
                )
            }.filter { it.first > 0 }
                .sortedByDescending { it.first }
                .map { it.second }
                .take(limit)
        }.flowOn(Dispatchers.Default)

    fun getFavoriteAlbums(limit: Int = 20): Flow<List<Album>> =
        songDao.getLikedSongsFlow().map { songs ->
            val seenKeys = mutableSetOf<String>()
            val result = mutableListOf<Album>()
            for (entity in songs) {
                val key = Album.generateKey(entity.albumId, entity.album, entity.artist)
                if (seenKeys.add(key)) {
                    result.add(
                        Album(
                            id = entity.albumId,
                            title = entity.album.ifBlank { "Unknown Album" },
                            artist = entity.artist.ifBlank { "Unknown Artist" },
                            artistId = entity.artistId,
                            artworkUri = entity.artworkUri,
                            year = entity.year,
                            key = key
                        )
                    )
                    if (result.size >= limit) break
                }
            }
            result
        }.flowOn(Dispatchers.Default)

    fun getMadeForYouAlbums(limit: Int = 20): Flow<List<Album>> =
        getAlbums().map { albums ->
            albums.shuffled().take(limit)
        }.flowOn(Dispatchers.Default)

    fun getAlbumByKey(key: String): Flow<Album?> =
        songDao.getAllSongsFlow().map { songs ->
            val matching = songs.filter {
                Album.generateKey(it.albumId, it.album, it.artist) == key
            }
            if (matching.isEmpty()) null
            else {
                val firstWithArt = matching.firstOrNull { !it.artworkUri.isNullOrBlank() } ?: matching.first()
                Album(
                    id = firstWithArt.albumId,
                    title = firstWithArt.album.ifBlank { "Unknown Album" },
                    artist = firstWithArt.artist.ifBlank { "Unknown Artist" },
                    artistId = firstWithArt.artistId,
                    songCount = matching.size,
                    artworkUri = firstWithArt.artworkUri,
                    year = matching.maxOfOrNull { it.year } ?: 0,
                    key = key
                )
            }
        }.flowOn(Dispatchers.Default)

    fun getSongsByAlbumKey(key: String): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.filter {
                Album.generateKey(it.albumId, it.album, it.artist) == key
            }.sortedWith(compareBy({ it.trackNumber }, { it.title }))
                .map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    fun getSimilarAlbums(albumKey: String): Flow<List<Album>> =
        getAlbums().map { allAlbums ->
            val current = allAlbums.find { it.key == albumKey }
            if (current == null) allAlbums.take(6)
            else {
                allAlbums.filter { it.key != albumKey }
                    .sortedByDescending { it.artist.equals(current.artist, ignoreCase = true) }
                    .take(6)
            }
        }

    fun getMoreByArtist(artistName: String, excludeAlbumKey: String): Flow<List<Album>> =
        getAlbums().map { allAlbums ->
            allAlbums.filter {
                it.key != excludeAlbumKey && it.artist.equals(artistName, ignoreCase = true)
            }
        }

    fun getArtists(): Flow<List<Artist>> =
        songDao.getAllSongsFlow().map { songs ->
            val artistMap = mutableMapOf<String, MutableList<SongEntity>>()
            val artistCanonicalNames = mutableMapOf<String, String>()

            for (song in songs) {
                val parsed = ArtistCreditParser.parse(song.artist, song.title)
                for (p in parsed) {
                    val list = artistMap.getOrPut(p.key) { mutableListOf() }
                    list.add(song)
                    if (!artistCanonicalNames.containsKey(p.key) || p.name.any { it.isUpperCase() }) {
                        artistCanonicalNames[p.key] = p.name
                    }
                }
            }

            artistMap.map { (key, songList) ->
                val name = artistCanonicalNames[key] ?: songList.first().artist
                val distinctAlbums = songList.map { it.album }.distinct().size
                val bestArt = songList.maxByOrNull { it.playCount }?.artworkUri
                    ?: songList.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

                Artist(
                    id = 0L,
                    name = name,
                    songCount = songList.size,
                    albumCount = distinctAlbums,
                    artworkUri = bestArt,
                    key = key
                )
            }.sortedBy { it.name.lowercase() }
        }.flowOn(Dispatchers.Default)

    fun getArtistByKey(key: String): Flow<Artist?> =
        getArtists().map { list -> list.find { it.key == key } }.flowOn(Dispatchers.Default)

    fun getSongsByArtistKey(key: String): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.filter { entity ->
                val parsed = ArtistCreditParser.parse(entity.artist, entity.title)
                parsed.any { it.key == key || (entity.artistId > 0 && "id_${entity.artistId}" == key) }
            }.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    fun getPopularSongsByArtist(key: String, limit: Int = 5): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.filter { entity ->
                val parsed = ArtistCreditParser.parse(entity.artist, entity.title)
                parsed.any { it.key == key || (entity.artistId > 0 && "id_${entity.artistId}" == key) }
            }.sortedByDescending { it.playCount }
            .take(limit)
            .map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    fun getAlbumsByArtist(key: String): Flow<List<Album>> =
        songDao.getAllSongsFlow().map { songs ->
            val primarySongs = songs.filter { entity ->
                val parsed = ArtistCreditParser.parse(entity.artist, entity.title)
                parsed.any { (it.key == key || (entity.artistId > 0 && "id_${entity.artistId}" == key)) && it.isPrimary }
            }
            primarySongs.groupBy { it.album }.map { (albumTitle, albumSongs) ->
                val first = albumSongs.first()
                Album(
                    id = first.albumId,
                    title = albumTitle,
                    artist = first.artist,
                    artistId = first.artistId,
                    songCount = albumSongs.size,
                    artworkUri = albumSongs.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    year = first.year
                )
            }.sortedByDescending { it.year }
        }.flowOn(Dispatchers.Default)

    fun getAppearsOnByArtist(key: String): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.filter { entity ->
                val parsed = ArtistCreditParser.parse(entity.artist, entity.title)
                parsed.any { (it.key == key || (entity.artistId > 0 && "id_${entity.artistId}" == key)) && !it.isPrimary }
            }.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    fun getGenres(): Flow<List<String>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.map { it.genre }.filter { it.isNotBlank() && it != "Unknown" }.distinct().sorted()
        }.flowOn(Dispatchers.Default)

    fun getFolders(): Flow<List<String>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.mapNotNull {
                val f = File(it.path).parent
                if (!f.isNullOrBlank()) f else null
            }.distinct().sorted()
        }.flowOn(Dispatchers.Default)

    fun getSongsByAlbum(album: String): Flow<List<Song>> =
        songDao.getSongsByAlbum(album).map { list -> list.map { it.toDomain() } }

    fun getSongsByArtist(artist: String): Flow<List<Song>> =
        songDao.getSongsByArtist(artist).map { list -> list.map { it.toDomain() } }

    fun getSongsByGenre(genre: String): Flow<List<Song>> =
        songDao.getSongsByGenre(genre).map { list -> list.map { it.toDomain() } }

    fun getSongsByFolder(folder: String): Flow<List<Song>> =
        songDao.getAllSongsFlow().map { songs ->
            songs.filter { File(it.path).parent?.equals(folder, ignoreCase = true) == true }
                .map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    fun getMostPlayed(limit: Int = 50): Flow<List<Song>> =
        songDao.getMostPlayed(limit).map { list -> list.map { it.toDomain() } }

    fun getRecentlyAdded(limit: Int = 50): Flow<List<Song>> =
        songDao.getRecentlyAdded(limit).map { list -> list.map { it.toDomain() } }

    fun getRecentlyPlayed(limit: Int = 50): Flow<List<Song>> =
        songDao.getRecentlyPlayed(limit).map { list -> list.map { it.toDomain() } }

    fun getNeverPlayed(): Flow<List<Song>> =
        songDao.getNeverPlayed().map { list -> list.map { it.toDomain() } }

    fun getNotPlayedLately(thresholdDays: Int = 30): Flow<List<Song>> {
        val threshold = System.currentTimeMillis() - (thresholdDays * 24 * 60 * 60 * 1000L)
        return songDao.getNotPlayedLately(threshold).map { list -> list.map { it.toDomain() } }
    }

    fun searchSongs(query: String): Flow<List<Song>> =
        songDao.searchSongs(query).map { list -> list.map { it.toDomain() } }

    suspend fun getPossibleDuplicates(): List<Song> = withContext(Dispatchers.IO) {
        val all = songDao.getAllLocalSongs()
        val groups = all.groupBy { "${it.title.trim().lowercase()}_${it.artist.trim().lowercase()}" }
        groups.filter { it.value.size > 1 }.values.flatten().map { it.toDomain() }
    }

    suspend fun setHidden(songKey: String, isHidden: Boolean) = withContext(Dispatchers.IO) {
        songDao.updateHiddenStatus(songKey, isHidden)
    }

    suspend fun toggleLike(songKey: String): Boolean = database.withTransaction {
        val song = songDao.getSongByKey(songKey) ?: return@withTransaction false
        val newStatus = !song.isLiked
        songDao.updateLikeStatus(songKey, newStatus)
        newStatus
    }

    suspend fun recordPlay(songKey: String) = withContext(Dispatchers.IO) {
        songDao.recordPlay(songKey, System.currentTimeMillis())
    }

    suspend fun updateLyricsSyncOffset(songKey: String, offsetMs: Long) = withContext(Dispatchers.IO) {
        songDao.updateLyricsSyncOffset(songKey, offsetMs)
    }

    suspend fun insertOnlineSong(song: Song) = withContext(Dispatchers.IO) {
        songDao.upsertSong(SongEntity.fromDomain(song))
    }

    /** Returns false if a known volume was inaccessible or failed to finish scanning. */
    suspend fun rescanLibrary(onProgress: (Int, Int) -> Unit = { _, _ -> }): Boolean =
        withContext(Dispatchers.IO) {
            scanMutex.withLock {
                val prefs = preferenceManager.preferencesFlow.first()
                val inventory = mediaStoreScanner.scanAudio(prefs.excludedFolders, prefs.minDurationSec, onProgress)
                LayaDiagnostics.record(LayaDiagnostics.Event.OFFLINE_SCAN, code = inventory.songs.size)
                if (inventory.completedVolumes.isEmpty()) return@withLock false
                database.withTransaction {
                    val changes = reconcileLibrary(songDao.getMediaStoreSongs(), inventory)
                    songDao.insertSongs(changes.indexed)
                    changes.unavailableIds.chunked(500).forEach { songDao.markUnavailable(it) }
                }
                inventory.completedVolumes == inventory.requestedVolumes
            }
        }
}
