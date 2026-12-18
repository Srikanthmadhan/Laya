package com.example.laya.playback.download

import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.domain.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class OnlineDownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
internal data class OnlineDownloadRecord(
    val catalogueKey: String,
    val song: LayaOnlineTrack,
    val status: OnlineDownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localAudioPath: String? = null,
    val localArtworkPath: String? = null,
    val bitrateKbps: Int = 0,
    val errorMessage: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = addedAt
) {
    val progressFraction: Float?
        get() = when {
            status == OnlineDownloadStatus.COMPLETED -> 1f
            totalBytes > 0L && downloadedBytes >= 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> null
        }

    fun toDomainSong(): Song? {
        val base = song.toSong() ?: return null
        val localArt = localArtworkPath?.takeIf { File(it).exists() }?.let { File(it).toURI().toString() }
        return base.copy(
            artworkUri = localArt ?: base.artworkUri,
            size = totalBytes.takeIf { it > 0 } ?: downloadedBytes.coerceAtLeast(base.size)
        )
    }
}

enum class DownloadEnqueueOutcome {
    ENQUEUED,
    ALREADY_DOWNLOADED,
    ALREADY_IN_PROGRESS,
    NOT_PERMITTED
}

data class DownloadBatchSummary(
    val enqueued: Int,
    val alreadyDownloaded: Int,
    val alreadyInProgress: Int,
    val skippedIneligible: Int
)

/**
 * Pure-Kotlin serializer, duplicate guard, and state helpers for online downloads.
 * Deduplicates strictly by stable catalogue track key (`jiosaavn:<id>`).
 */
internal object OnlineDownloadStore {
    const val STATE_KEY = "online-downloads-v1"
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(payload: String?): Map<String, OnlineDownloadRecord> {
        if (payload.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<List<OnlineDownloadRecord>>(payload)
                .associateBy(OnlineDownloadRecord::catalogueKey)
        }.getOrDefault(emptyMap())
    }

    fun encode(records: Map<String, OnlineDownloadRecord>): String =
        json.encodeToString(records.values.sortedByDescending { it.addedAt })

    fun safeFileStem(catalogueKey: String): String =
        catalogueKey.removePrefix(LayaOnlineTrack.KEY_PREFIX)
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .ifBlank { "track" }

    fun evaluateEnqueue(
        existing: Map<String, OnlineDownloadRecord>,
        song: Song,
        fileExists: (String) -> Boolean = { File(it).let { f -> f.exists() && f.length() > 0L } }
    ): DownloadEnqueueOutcome {
        if (!song.isDownloadPermitted()) return DownloadEnqueueOutcome.NOT_PERMITTED
        val current = existing[song.stableSongKey]
        return when (current?.status) {
            OnlineDownloadStatus.COMPLETED -> {
                val path = current.localAudioPath
                if (path != null && fileExists(path)) DownloadEnqueueOutcome.ALREADY_DOWNLOADED
                else DownloadEnqueueOutcome.ENQUEUED
            }
            OnlineDownloadStatus.QUEUED, OnlineDownloadStatus.DOWNLOADING -> DownloadEnqueueOutcome.ALREADY_IN_PROGRESS
            else -> DownloadEnqueueOutcome.ENQUEUED
        }
    }

    fun totalStorageBytes(
        records: Map<String, OnlineDownloadRecord>,
        sizeOf: (String) -> Long = { path -> File(path).takeIf(File::exists)?.length() ?: 0L }
    ): Long = records.values
        .filter { it.status == OnlineDownloadStatus.COMPLETED }
        .sumOf { rec ->
            val audio = rec.localAudioPath?.let(sizeOf) ?: 0L
            val art = rec.localArtworkPath?.let(sizeOf) ?: 0L
            audio + art
        }
}
