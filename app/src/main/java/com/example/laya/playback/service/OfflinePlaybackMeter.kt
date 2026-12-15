package com.example.laya.playback.service

import android.os.SystemClock
import androidx.media3.common.MediaItem
import com.example.laya.data.local.db.entity.PlayEventEntity

/** Uses elapsed playing time so seeks and buffering do not inflate listening history. */
internal class OfflinePlaybackMeter(private val record: (PlayEventEntity, Boolean) -> Unit) {
    private var entry: MediaItem? = null
    val activeEntryId get() = entry?.mediaId
    private var startedAt = 0L
    private var lastTick = 0L
    private var listened = 0L
    private var wasPlaying = false

    fun sample(item: MediaItem?, playing: Boolean, completed: Boolean = false, skipped: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (wasPlaying && entry != null) listened += (now - lastTick).coerceAtLeast(0)
        lastTick = now
        wasPlaying = playing
        if (item?.mediaId == entry?.mediaId && !completed) return
        val previous = entry
        val key = previous?.localConfiguration?.tag as? String
        if (previous != null && key != null && listened >= 1_000) {
            val duration = previous.mediaMetadata.extras?.getLong("durationMs") ?: 0L
            val threshold = if (duration > 0) (duration / 2).coerceIn(5_000, 30_000) else 30_000
            record(
                PlayEventEntity(
                    songKey = key,
                    songTitle = previous.mediaMetadata.title?.toString().orEmpty(),
                    artist = previous.mediaMetadata.artist?.toString().orEmpty(),
                    startTimeMs = startedAt,
                    listenedMs = listened,
                    durationMs = duration,
                    isCompleted = completed && duration > 0 && listened >= duration * 0.8,
                    isSkipped = skipped && listened < threshold,
                    isOnline = false
                ),
                listened >= threshold
            )
        }
        entry = item
        startedAt = System.currentTimeMillis()
        listened = 0
    }
}
