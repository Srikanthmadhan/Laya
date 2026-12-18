package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val songKey: String,
    val rawText: String,
    val isSynced: Boolean,
    val offsetMs: Long,
    val parsedJson: String,
    val lastUpdated: Long = System.currentTimeMillis(),
    val source: String = "MANUAL",
    val isInstrumental: Boolean = false,
    val cachedAtMs: Long = 0L,
    val matchedTrackName: String = "",
    val matchedArtistName: String = ""
)

@Fts4(contentEntity = LyricsEntity::class)
@Entity(tableName = "lyrics_fts")
data class LyricsFtsEntity(
    val songKey: String,
    val rawText: String
)
