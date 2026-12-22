package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.laya.data.local.db.entity.LyricsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics ORDER BY songKey")
    suspend fun getAllLyrics(): List<LyricsEntity>

    @Query("SELECT * FROM lyrics WHERE songKey = :songKey LIMIT 1")
    suspend fun getLyrics(songKey: String): LyricsEntity?

    @Query("SELECT * FROM lyrics WHERE songKey = :songKey LIMIT 1")
    fun getLyricsFlow(songKey: String): Flow<LyricsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLyrics(lyrics: LyricsEntity)

    @Transaction
    suspend fun insertAutomaticLyrics(lyrics: LyricsEntity) {
        if (getLyrics(lyrics.songKey)?.source != "MANUAL") insertLyrics(lyrics)
    }

    @Query("DELETE FROM lyrics WHERE songKey = :songKey")
    suspend fun deleteLyrics(songKey: String)

    @Query("DELETE FROM lyrics WHERE source IN ('LRCLIB', 'LRCLIB_MISS', 'LRCLIB_INSTRUMENTAL')")
    suspend fun clearRemoteLyricsCache(): Int

    @Query("""
        SELECT songKey FROM lyrics_fts
        WHERE rawText MATCH :query
    """)
    suspend fun searchLyricsFts(query: String): List<String>
}
