package com.example.laya.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.laya.data.local.db.entity.QueueItemEntity
import com.example.laya.data.local.db.entity.QueueStateEntity

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue_items ORDER BY position ASC")
    suspend fun getQueueItems(): List<QueueItemEntity>

    @Query("SELECT * FROM queue_state WHERE id = 1 LIMIT 1")
    suspend fun getQueueState(): QueueStateEntity?

    @Transaction
    suspend fun readQueue(): Pair<List<QueueItemEntity>, QueueStateEntity?> =
        getQueueItems() to getQueueState()

    @Query("""
        UPDATE queue_state SET positionMs = :positionMs
        WHERE id = 1 AND EXISTS (
            SELECT 1 FROM queue_items WHERE queueItemId = :entryId AND position = queue_state.currentIndex
        )
    """)
    suspend fun updatePosition(entryId: String, positionMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueState(state: QueueStateEntity)

    @Query("DELETE FROM queue_items")
    suspend fun clearQueueItems()

    @Transaction
    suspend fun persistQueue(items: List<QueueItemEntity>, state: QueueStateEntity) {
        clearQueueItems()
        insertQueueItems(items)
        insertQueueState(state)
    }
}
