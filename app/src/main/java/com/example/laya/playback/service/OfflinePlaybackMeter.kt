package com.example.laya.playback.service

import android.os.SystemClock
import androidx.media3.common.MediaItem
import com.example.laya.data.local.db.entity.PlayEventEntity

/** Uses elapsed playing time so seeks and buffering do not inflate listening history. */
internal class OfflinePlaybackMeter(
    private val record: (PlayEventEntity, Boolean) -> Unit,
    private val elapsedClock: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val onResonanceOutcome: ((
        songKey: String,
        title: String,
        artist: String,
        activeMs: Long,
        totalMs: Long,
        completed: Boolean,
        skipped: Boolean,
        recommended: Boolean,
        dedupeToken: String
    ) -> Unit)? = null
) {
    private data class TrackSampleInfo(
        val mediaId: String,
        val songKey: String?,
        val title: String,
        val artist: String,
        val durationMs: Long
    )

    private var entry: TrackSampleInfo? = null
    val activeEntryId get() = entry?.mediaId
    private var startedAt = 0L
    private var lastTick = 0L
    private var listened = 0L
    private val intervals = mutableListOf<Pair<Long, Long>>()
    private var wasPlaying = false
    private var started = false
    private var recommended = false

    fun sample(
        item: MediaItem?,
        playing: Boolean,
        completed: Boolean = false,
        skipped: Boolean = false,
        recommended: Boolean = false
    ) {
        val info = item?.let {
            TrackSampleInfo(
                mediaId = it.mediaId,
                songKey = it.localConfiguration?.tag as? String,
                title = it.mediaMetadata.title?.toString().orEmpty(),
                artist = it.mediaMetadata.artist?.toString().orEmpty(),
                durationMs = it.mediaMetadata.extras?.getLong("durationMs") ?: 0L
            )
        }
        sampleTrack(info, playing, completed, skipped, recommended)
    }

    internal fun sampleTrack(
        entryId: String?,
        songKey: String?,
        title: String,
        artist: String,
        durationMs: Long,
        playing: Boolean,
        completed: Boolean = false,
        skipped: Boolean = false,
        recommended: Boolean = false
    ) {
        val info = entryId?.let { TrackSampleInfo(it, songKey, title, artist, durationMs) }
        sampleTrack(info, playing, completed, skipped, recommended)
    }

    private fun sampleTrack(
        item: TrackSampleInfo?,
        playing: Boolean,
        completed: Boolean,
        skipped: Boolean,
        recommended: Boolean
    ) {
        val now = elapsedClock()
        val wall = wallClock()
        if (wasPlaying && started && entry != null) {
            val elapsed = (now - lastTick).coerceAtLeast(0L)
            listened += elapsed
            if (elapsed > 0) {
                val start = wall - elapsed
                val previous = intervals.lastOrNull()
                if (previous != null && kotlin.math.abs(start - previous.second) <= 1000L) {
                    intervals[intervals.lastIndex] = previous.first to (previous.second + elapsed)
                } else intervals.add(start to wall)
            }
        }
        val itemChanged = item?.mediaId != entry?.mediaId
        if (itemChanged || completed) {
            val previous = entry
            val key = previous?.songKey
            if (previous != null && key != null && started && listened > 0L) {
                val duration = previous.durationMs
                val threshold = if (duration > 0L) (duration / 2L).coerceIn(5_000L, 30_000L) else 30_000L
                val title = previous.title
                val artist = previous.artist
                val qualified = listened >= threshold
                val isCompleted = completed && duration > 0L && listened >= duration * 0.8
                val isSkipped = skipped && !qualified
                if (listened >= 1_000L) {
                    record(
                        PlayEventEntity(
                            songKey = key,
                            songTitle = title,
                            artist = artist,
                            startTimeMs = startedAt,
                            listenedMs = listened,
                            durationMs = duration,
                            isCompleted = isCompleted,
                            isSkipped = isSkipped,
                            isOnline = false,
                            listeningIntervals = intervals.joinToString(";") { "${it.first},${it.second}" }
                        ),
                        qualified
                    )
                    onResonanceOutcome?.invoke(
                        key, title, artist, listened, duration, isCompleted, isSkipped,
                        this.recommended, "off:${previous.mediaId}:$startedAt"
                    )
                }
            }
            entry = item
            this.recommended = recommended
            started = false
            startedAt = wall
            listened = 0L
            intervals.clear()
        }
        if (playing && entry != null) {
            if (!started) {
                started = true
                startedAt = wall
            }
        }
        lastTick = now
        wasPlaying = playing && entry != null
    }
}
