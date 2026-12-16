package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.laya.data.local.db.entity.OnlineStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OnlineStateDao {
    @Query("SELECT payload FROM online_state WHERE name = :name")
    suspend fun read(name: String): String?

    @Query("SELECT payload FROM online_state WHERE name = :name")
    fun observe(name: String): Flow<String?>

    @Query("""
        SELECT CASE WHEN length(payload) <= 131072 THEN payload
            ELSE '!' || COALESCE((SELECT payload FROM online_state WHERE name = 'library-revision'), '')
            END FROM online_state WHERE name = 'library'
    """)
    fun observeLibrary(): Flow<String?>

    @Query("SELECT length(payload) FROM online_state WHERE name = :name")
    suspend fun payloadLength(name: String): Int?

    @Query("SELECT substr(payload, :start, 131072) FROM online_state WHERE name = :name")
    suspend fun payloadChunk(name: String, start: Int): String?

    @Upsert
    suspend fun write(state: OnlineStateEntity)
}
