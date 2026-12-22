package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["songKey"]),
        Index(value = ["startTimeMs"]),
        Index(value = ["artist"])
    ]
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songKey: String,
    val songTitle: String,
    val artist: String,
    val startTimeMs: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean,
    val isSkipped: Boolean,
    val isOnline: Boolean,
    val listeningIntervals: String? = null
)

@Entity(tableName = "song_bookmarks")
data class BookmarkEntity(
    @PrimaryKey val songKey: String,
    val positionMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
)
