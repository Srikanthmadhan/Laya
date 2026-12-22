package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index

@Entity(tableName = "online_hours", primaryKeys = ["day", "hour", "trackKey"], indices = [Index("trackKey")])
data class OnlineHour(
    val day: String,
    val hour: Int,
    val trackKey: String,
    val listenedMs: Long = 0,
    val estimatedBytes: Long = 0,
    val plays: Int = 0,
    val skips: Int = 0,
    val completions: Int = 0,
    val sessions: Int = 0,
    val completionPercentTotal: Long = 0,
    val recommendedStarts: Int = 0,
    val recommendedPlays: Int = 0,
    val recommendedSkips: Int = 0,
    val recommendedCompletions: Int = 0,
    val recommendedFavourites: Int = 0,
    @ColumnInfo(defaultValue = "0") val streamedMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val downloadedMs: Long = 0
) {
    operator fun plus(delta: OnlineHour) = copy(
        listenedMs = listenedMs + delta.listenedMs,
        estimatedBytes = estimatedBytes + delta.estimatedBytes,
        plays = plays + delta.plays,
        skips = skips + delta.skips,
        completions = completions + delta.completions,
        sessions = sessions + delta.sessions,
        completionPercentTotal = completionPercentTotal + delta.completionPercentTotal,
        recommendedStarts = recommendedStarts + delta.recommendedStarts,
        recommendedPlays = recommendedPlays + delta.recommendedPlays,
        recommendedSkips = recommendedSkips + delta.recommendedSkips,
        recommendedCompletions = recommendedCompletions + delta.recommendedCompletions,
        recommendedFavourites = recommendedFavourites + delta.recommendedFavourites,
        streamedMs = streamedMs + delta.streamedMs,
        downloadedMs = downloadedMs + delta.downloadedMs
    )
}
