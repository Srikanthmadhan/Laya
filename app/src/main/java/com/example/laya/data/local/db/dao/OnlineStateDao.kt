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

    @Upsert
    suspend fun write(state: OnlineStateEntity)
}
