package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.laya.data.local.db.entity.MissingArtworkEntity

@Dao
interface MissingArtworkDao {
    @Query("SELECT trackKey FROM missing_artwork")
    suspend fun getAllMissingKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissingKey(entity: MissingArtworkEntity)

    @Query("DELETE FROM missing_artwork WHERE trackKey = :trackKey")
    suspend fun removeMissingKey(trackKey: String)

    @Query("DELETE FROM missing_artwork")
    suspend fun clearAll()
}
