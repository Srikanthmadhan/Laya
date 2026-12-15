package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.laya.data.local.db.entity.SongEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    fun getAllSongsFlow(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE stableSongKey = :songKey LIMIT 1")
    suspend fun getSongByKey(songKey: String): SongEntity?

    @Query("SELECT * FROM songs WHERE stableSongKey = :songKey LIMIT 1")
    fun getSongByKeyFlow(songKey: String): Flow<SongEntity?>

    @Query("SELECT isLiked FROM songs WHERE stableSongKey = :songKey LIMIT 1")
    fun isSongLikedFlow(songKey: String): Flow<Boolean?>

    @Query("SELECT * FROM songs WHERE isLiked = 1 AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    fun getLikedSongsFlow(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE album = :album AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY trackNumber ASC, title ASC")
    fun getSongsByAlbum(album: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE artist = :artist AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    fun getSongsByArtist(artist: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE genre = :genre AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    fun getSongsByGenre(genre: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY playCount DESC, title ASC LIMIT :limit")
    fun getMostPlayed(limit: Int = 50): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY dateAdded DESC LIMIT :limit")
    fun getRecentlyAdded(limit: Int = 50): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE lastPlayedTime > 0 AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY lastPlayedTime DESC LIMIT :limit")
    fun getRecentlyPlayed(limit: Int = 50): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE playCount = 0 AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY dateAdded DESC")
    fun getNeverPlayed(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE (lastPlayedTime < :threshold OR lastPlayedTime = 0) AND isOnline = 0 AND isHidden = 0 AND isAvailable = 1 ORDER BY lastPlayedTime ASC")
    fun getNotPlayedLately(threshold: Long): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1 AND (title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%') ORDER BY title COLLATE NOCASE ASC")
    fun searchSongs(query: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1")
    suspend fun getAllLocalSongs(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND mediaStoreId > 0")
    suspend fun getMediaStoreSongs(): List<SongEntity>

    @Query("UPDATE songs SET isAvailable = 0 WHERE id IN (:ids)")
    suspend fun markUnavailable(ids: List<Long>)

    @Query("SELECT stableSongKey FROM songs WHERE isLiked = 1")
    suspend fun getAllLikedKeys(): List<String>

    @Query("SELECT * FROM songs WHERE stableSongKey IN (:keys)")
    suspend fun getSongsByKeys(keys: List<String>): List<SongEntity>

    @Query("SELECT * FROM songs WHERE isOnline = 0 AND isHidden = 0 AND isAvailable = 1 GROUP BY title, artist HAVING COUNT(*) > 1")
    suspend fun getDuplicateSongs(): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSong(song: SongEntity)

    @Query("UPDATE songs SET isLiked = :isLiked WHERE stableSongKey = :songKey")
    suspend fun updateLikeStatus(songKey: String, isLiked: Boolean)

    @Query("UPDATE songs SET playCount = playCount + 1, lastPlayedTime = :lastPlayed WHERE stableSongKey = :songKey")
    suspend fun recordPlay(songKey: String, lastPlayed: Long)

    @Query("UPDATE songs SET isHidden = :isHidden WHERE stableSongKey = :songKey")
    suspend fun updateHiddenStatus(songKey: String, isHidden: Boolean)

    @Query("UPDATE songs SET lyricsSyncOffsetMs = :offsetMs WHERE stableSongKey = :songKey")
    suspend fun updateLyricsSyncOffset(songKey: String, offsetMs: Long)

    @Query("DELETE FROM songs WHERE stableSongKey = :songKey")
    suspend fun deleteSong(songKey: String)
}
