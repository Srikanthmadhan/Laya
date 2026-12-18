package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.laya.data.local.db.entity.BookmarkEntity
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.local.db.entity.QueueItemEntity
import kotlinx.coroutines.flow.Flow

data class RecommendationPlayStats(val songKey: String, val completions: Int, val skips: Int)

data class TopArtistStat(val artist: String, val playCount: Int, val totalListenedMs: Long)
data class TopSongStat(val songKey: String, val songTitle: String, val artist: String, val playCount: Int)

@Dao
interface InsightsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayEvent(event: PlayEventEntity)

    @Query("SELECT * FROM play_events WHERE isOnline = 0 ORDER BY startTimeMs DESC")
    fun getAllEventsFlow(): Flow<List<PlayEventEntity>>

    @Query("SELECT * FROM play_events WHERE startTimeMs >= :startTimeMs AND startTimeMs <= :endTimeMs ORDER BY startTimeMs DESC")
    suspend fun getAllEventsInRange(startTimeMs: Long, endTimeMs: Long): List<PlayEventEntity>

    @Query("DELETE FROM play_events")
    suspend fun clearAllEvents()

    @Query("SELECT * FROM play_events WHERE isOnline = 0 AND startTimeMs >= :startTimeMs AND startTimeMs <= :endTimeMs ORDER BY startTimeMs DESC")
    suspend fun getEventsInRange(startTimeMs: Long, endTimeMs: Long): List<PlayEventEntity>

    @Query("SELECT SUM(listenedMs) FROM play_events WHERE isOnline = 0")
    suspend fun getTotalListenedMs(): Long?

    @Query("SELECT COUNT(*) FROM play_events WHERE isOnline = 0 AND isCompleted = 1")
    suspend fun getCompletedCount(): Int

    @Query("SELECT COUNT(*) FROM play_events WHERE isOnline = 0 AND isSkipped = 1")
    suspend fun getSkippedCount(): Int

    @Query("""
        SELECT songKey, SUM(isCompleted) AS completions, SUM(isSkipped) AS skips
        FROM play_events WHERE isOnline = 0 AND startTimeMs >= :since
        GROUP BY songKey
    """)
    suspend fun getRecommendationStats(since: Long): List<RecommendationPlayStats>

    @Query("SELECT songKey FROM play_events WHERE isOnline = 0 GROUP BY songKey ORDER BY MAX(startTimeMs) DESC, songKey LIMIT 120")
    suspend fun getRecentSessionSongKeys(): List<String>

    @Query("""
        SELECT artist, COUNT(*) as playCount, SUM(listenedMs) as totalListenedMs
        FROM play_events
        WHERE isOnline = 0
        GROUP BY artist
        ORDER BY playCount DESC
        LIMIT :limit
    """)
    suspend fun getTopArtists(limit: Int = 10): List<TopArtistStat>

    @Query("""
        SELECT songKey, songTitle, artist, COUNT(*) as playCount
        FROM play_events
        WHERE isOnline = 0
        GROUP BY songKey
        ORDER BY playCount DESC
        LIMIT :limit
    """)
    suspend fun getTopSongs(limit: Int = 10): List<TopSongStat>
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM song_bookmarks ORDER BY songKey")
    suspend fun getAllBookmarks(): List<BookmarkEntity>

    @Query("SELECT * FROM song_bookmarks WHERE songKey = :songKey LIMIT 1")
    suspend fun getBookmark(songKey: String): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM song_bookmarks WHERE songKey = :songKey")
    suspend fun deleteBookmark(songKey: String)
}
