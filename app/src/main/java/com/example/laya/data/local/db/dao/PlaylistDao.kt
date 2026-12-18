package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.laya.data.local.db.entity.PlaylistEntity
import com.example.laya.data.local.db.entity.PlaylistSongCrossRef
import com.example.laya.data.local.db.entity.SongEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT songKey FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position, songKey")
    suspend fun getPlaylistSongKeys(playlistId: Long): List<String>

    @Query("SELECT * FROM playlist_songs")
    suspend fun getPlaylistMemberships(): List<PlaylistSongCrossRef>

    @Query("SELECT DISTINCT songKey FROM playlist_songs")
    suspend fun getPlaylistTrackKeys(): List<String>

    @Query("SELECT * FROM playlists ORDER BY isPinned DESC, createdAt DESC")
    fun getAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun getPlaylistById(playlistId: Long): Flow<PlaylistEntity?>

    @Query("""
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.stableSongKey = ps.songKey
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.position ASC, ps.songKey ASC
    """)
    fun getPlaylistSongs(playlistId: Long): Flow<List<SongEntity>>

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun getSongCount(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("UPDATE playlists SET customCoverUri = :coverUri WHERE id = :id")
    suspend fun updatePlaylistCover(id: Long, coverUri: String?)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("""
        INSERT OR IGNORE INTO playlist_songs (playlistId, songKey, position)
        SELECT id, :songKey, COALESCE((
            SELECT MAX(position) FROM playlist_songs WHERE playlistId = :playlistId
        ), -1) + 1
        FROM playlists WHERE id = :playlistId
    """)
    suspend fun appendSong(playlistId: Long, songKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSongsToPlaylist(crossRefs: List<PlaylistSongCrossRef>)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songKey = :songKey")
    suspend fun removeSongFromPlaylist(playlistId: Long, songKey: String)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun clearPlaylistSongs(playlistId: Long)

    @Transaction
    suspend fun reorderPlaylistSongs(playlistId: Long, songKeysInOrder: List<String>) {
        clearPlaylistSongs(playlistId)
        val crossRefs = songKeysInOrder.distinct().mapIndexed { index, key ->
            PlaylistSongCrossRef(playlistId, key, index)
        }
        addSongsToPlaylist(crossRefs)
    }
}
