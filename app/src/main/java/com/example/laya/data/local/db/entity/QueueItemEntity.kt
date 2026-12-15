package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "queue_items")
data class QueueItemEntity(
    @PrimaryKey val queueItemId: String,
    val trackKey: String,
    val origin: String, // "USER", "CONTEXT", "AUTOPLAY"
    val position: Int,
    val originalContextOrder: Int? = null
)

@Entity(tableName = "queue_state")
data class QueueStateEntity(
    @PrimaryKey val id: Int = 1,
    val currentIndex: Int,
    val positionMs: Long,
    val isShuffle: Boolean,
    val repeatMode: String,
    val isAutoplay: Boolean,
    val contextSourceTitle: String,
    val contextTrackKeys: String? = null
)
