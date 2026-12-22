package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.laya.data.local.db.entity.ResonanceBanditEntity
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import kotlinx.coroutines.flow.Flow

data class ResonanceProfileWeight(val songKey: String, val weight: Float)

@Dao
interface ResonanceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: ResonanceEventEntity): Long

    @Query("SELECT * FROM resonance_events ORDER BY timestampMs ASC")
    suspend fun getAllEventsChronological(): List<ResonanceEventEntity>

    @Query("SELECT * FROM resonance_events ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentEvents(limit: Int = 500): List<ResonanceEventEntity>

    @Query("SELECT * FROM resonance_events WHERE source = :source ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentEventsForSource(source: String, limit: Int = 500): List<ResonanceEventEntity>

    @Query("""
        SELECT songKey, SUM((reward + MIN(activePlaybackMs / 60000.0, 3.0) * 0.4) *
            CASE WHEN timestampMs >= :shortSince THEN 1.0
                 WHEN timestampMs >= :mediumSince THEN 0.55 ELSE 0.20 END) AS weight
        FROM resonance_events
        WHERE source = :source AND timestampMs <= :nowMs
          AND outcome NOT IN ('FAILURE', 'INTERRUPTED', 'PAUSED')
        GROUP BY songKey
    """)
    suspend fun getProfileWeights(
        source: String, shortSince: Long, mediumSince: Long, nowMs: Long
    ): List<ResonanceProfileWeight>

    @Query("SELECT * FROM resonance_events ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecentEvents(limit: Int = 200): Flow<List<ResonanceEventEntity>>

    @Query("SELECT COUNT(*) FROM resonance_events WHERE songKey = :songKey AND outcome IN ('EARLY_SKIP', 'SKIP') AND timestampMs >= :sinceMs")
    suspend fun countRecentSkips(songKey: String, sinceMs: Long): Int

    @Query("SELECT * FROM resonance_bandit_state WHERE id = 1 LIMIT 1")
    suspend fun getBanditState(): ResonanceBanditEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBanditState(state: ResonanceBanditEntity)

    @Query("DELETE FROM resonance_events")
    suspend fun clearEvents()

    @Query("DELETE FROM resonance_bandit_state")
    suspend fun clearBanditState()
}
