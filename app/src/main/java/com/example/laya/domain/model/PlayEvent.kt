package com.example.laya.domain.model

data class PlayEvent(
    val id: Long = 0,
    val songKey: String,
    val songTitle: String,
    val artist: String,
    val startTimeMs: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean,
    val isSkipped: Boolean,
    val isOnline: Boolean
)

data class AudioMetadata(
    val codec: String = "Unknown",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    val mimeType: String = ""
)
