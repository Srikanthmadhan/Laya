package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "resonance_events",
    indices = [
        Index(value = ["songKey"]),
        Index(value = ["timestampMs"]),
        Index(value = ["dedupeKey"], unique = true)
    ]
)
data class ResonanceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songKey: String,
    val source: String,
    val transport: String,
    val sessionId: String,
    val timestampMs: Long,
    val activePlaybackMs: Long,
    val totalDurationMs: Long,
    val completionRatio: Float,
    val outcome: String,
    val impression: Boolean,
    val recommendedOrigin: String,
    val favourite: Boolean,
    val playlistAdd: Boolean,
    val voluntaryReplay: Boolean,
    val notInterested: Boolean,
    val reward: Float,
    val policyVersion: String,
    val propensity: Float,
    val dedupeKey: String
)

@Entity(tableName = "resonance_bandit_state")
data class ResonanceBanditEntity(
    @PrimaryKey val id: Int = 1,
    val policyVersion: String,
    val dimension: Int,
    val invAMatrixJson: String,
    val bVectorJson: String,
    val updatesCount: Int,
    val updatedAtMs: Long
)
