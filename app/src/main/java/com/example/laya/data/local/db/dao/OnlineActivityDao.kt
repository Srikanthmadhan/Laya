package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.repository.OnlineListening
import kotlinx.coroutines.flow.Flow

internal data class OnlineFirstListen(val trackKey: String, val day: String)

@Dao
internal interface OnlineActivityDao {
    @Query("SELECT * FROM online_hours WHERE day BETWEEN :first AND :last ORDER BY day, hour")
    fun observeHours(first: String, last: String): Flow<List<OnlineHour>>

    @Query("SELECT trackKey, MIN(day) AS day FROM online_hours WHERE listenedMs > 0 GROUP BY trackKey")
    fun observeFirstListens(): Flow<List<OnlineFirstListen>>

    @Query(DAILY)
    fun observeDaily(): Flow<List<OnlineListening>>

    @Query(DAILY)
    suspend fun daily(): List<OnlineListening>

    @Query("SELECT * FROM online_hours WHERE day = :day AND hour = :hour AND trackKey = :track")
    suspend fun get(day: String, hour: Int, track: String): OnlineHour?

    @Query("SELECT EXISTS(SELECT 1 FROM online_hours WHERE trackKey = :track AND recommendedStarts > 0)")
    suspend fun wasRecommended(track: String): Boolean

    @Upsert
    suspend fun upsert(hour: OnlineHour)

    @Query("DELETE FROM online_hours")
    suspend fun clearAllHours()
}

private const val DAILY = """
    SELECT day, trackKey AS "key", SUM(listenedMs) AS listenedMs, SUM(estimatedBytes) AS estimatedBytes,
               SUM(plays) AS plays, SUM(skips) AS skips, SUM(completions) AS completions,
               SUM(sessions) AS sessions, SUM(completionPercentTotal) AS completionPercentTotal,
               SUM(recommendedPlays) AS recommendedPlays, SUM(recommendedSkips) AS recommendedSkips,
               SUM(recommendedCompletions) AS recommendedCompletions,
               SUM(recommendedFavourites) AS recommendedFavourites
        FROM online_hours GROUP BY day, trackKey ORDER BY day
"""
