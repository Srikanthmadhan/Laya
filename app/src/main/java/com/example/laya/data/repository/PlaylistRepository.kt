package com.example.laya.data.repository

import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.local.db.entity.PlaylistEntity
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaylistRepository @Inject constructor(
    private val playlistDao: PlaylistDao,
    private val songDao: SongDao
) {
    fun getAllPlaylists(): Flow<List<Playlist>> =
        playlistDao.getAllPlaylists().map { entities ->
            entities.map { entity ->
                val count = playlistDao.getSongCount(entity.id)
                entity.toDomain(count)
            }
        }.flowOn(Dispatchers.IO)

    fun getPlaylistById(id: Long): Flow<Playlist?> =
        playlistDao.getPlaylistById(id).map { entity ->
            if (entity == null) null
            else {
                val count = playlistDao.getSongCount(entity.id)
                entity.toDomain(count)
            }
        }.flowOn(Dispatchers.IO)

    fun getPlaylistSongs(id: Long): Flow<List<Song>> =
        playlistDao.getPlaylistSongs(id).map { list -> list.map { it.toDomain() } }.flowOn(Dispatchers.Default)

    suspend fun createPlaylist(name: String, customCoverUri: String? = null): Long = withContext(Dispatchers.IO) {
        val entity = PlaylistEntity(
            name = name.trim(),
            customCoverUri = customCoverUri
        )
        playlistDao.insertPlaylist(entity)
    }

    suspend fun renamePlaylist(id: Long, name: String) = withContext(Dispatchers.IO) {
        playlistDao.renamePlaylist(id, name.trim())
    }

    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) {
        playlistDao.deletePlaylist(id)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songKey: String) = withContext(Dispatchers.IO) {
        playlistDao.appendSong(playlistId, songKey)
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songKey: String) = withContext(Dispatchers.IO) {
        playlistDao.removeSongFromPlaylist(playlistId, songKey)
    }

    suspend fun reorderPlaylist(playlistId: Long, songKeys: List<String>) = withContext(Dispatchers.IO) {
        playlistDao.reorderPlaylistSongs(playlistId, songKeys)
    }

    suspend fun setCustomCover(playlistId: Long, coverUri: String?) = withContext(Dispatchers.IO) {
        playlistDao.updatePlaylistCover(playlistId, coverUri)
    }
}
