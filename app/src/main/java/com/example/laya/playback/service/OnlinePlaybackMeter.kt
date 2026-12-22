package com.example.laya.playback.service

import android.os.SystemClock
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Distributes measured playback across local clock hours, including midnight and offset changes. */
internal fun listeningHours(
    key: String,
    endMs: Long,
    durationMs: Long,
    bitrate: Int?,
    zone: ZoneId
): List<OnlineHour> = buildList {
    var cursor = endMs - durationMs
    while (cursor < endMs) {
        val local = Instant.ofEpochMilli(cursor).atZone(zone)
        val boundary = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
        val next = minOf(endMs, boundary.coerceAtLeast(cursor + 1))
        val elapsed = next - cursor
        add(OnlineHour(local.toLocalDate().toString(), local.hour, key,
            listenedMs = elapsed, estimatedBytes = bitrate?.let { elapsed * it / 8 } ?: 0L,
            downloadedMs = if (bitrate == 0) elapsed else 0L,
            streamedMs = if (bitrate != null && bitrate > 0) elapsed else 0L))
        cursor = next
    }
}

internal class OnlinePlaybackMeter(
    private val library: OnlineLibraryRepository,
    private val elapsedClock: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val onResonanceOutcome: ((
        song: Song,
        activeMs: Long,
        totalMs: Long,
        completed: Boolean,
        skipped: Boolean,
        failed: Boolean,
        recommended: Boolean,
        dedupeToken: String
    ) -> Unit)? = null
) {
    private var entryId: String? = null
    val activeEntryId get() = entryId
    private var song: Song? = null
    private var recommended = false
    private var lastTick = 0L
    private var wasPlaying = false
    private var totalMs = 0L
    private var unflushedMs = 0L
    private var bitrate: Int? = null
    private var counted = false
    private var started = false
    private var sessionStartWallMs = 0L
    private var recommendationBucket: OnlineHour? = null
    private var failed = false
    private val pending = linkedMapOf<Pair<String, Int>, OnlineHour>()

    fun markFailure(id: String) {
        if (entryId == id) failed = true
    }

    fun sample(
        id: String?, track: Song?, playing: Boolean, confirmedBitrate: Int?,
        recommended: Boolean = false, completed: Boolean = false, skipped: Boolean = false
    ) {
        val now = elapsedClock()
        val wall = wallClock()
        val zoneId = zone()
        val current = song
        if (wasPlaying && started && current != null) {
            val elapsed = (now - lastTick).coerceAtLeast(0L)
            totalMs += elapsed
            unflushedMs += elapsed
            listeningHours(current.stableSongKey, wall, elapsed, bitrate, zoneId).forEach(::merge)
        }
        val threshold = current?.durationMs?.takeIf { it > 0L }?.let { (it / 2).coerceIn(5_000, 30_000) } ?: 30_000L
        if (current != null && !counted && totalMs >= threshold) {
            counted = true
            addEvent(current, wall, zoneId) { it.copy(plays = 1) }
            recommendationBucket?.let { merge(it.copy(recommendedPlays = 1)) }
        }
        if (entryId != id || completed) {
            if (current != null && started && (totalMs > 0 || failed)) {
                val percentage = current.durationMs.takeIf { it > 0L }
                    ?.let { (100.0 * totalMs / it).toInt().coerceIn(0, 100) }
                val finished = completed && (percentage?.let { it >= 80 } ?: counted)
                val jumpedEarly = skipped && totalMs < threshold
                if (totalMs > 0 && !failed) {
                    addEvent(current, wall, zoneId) {
                        it.copy(skips = if (jumpedEarly) 1 else 0, completions = if (finished) 1 else 0, sessions = 1,
                            completionPercentTotal = percentage?.toLong() ?: 0,
                            recommendedSkips = if (this.recommended && jumpedEarly) 1 else 0,
                            recommendedCompletions = if (this.recommended && finished) 1 else 0)
                    }
                }
                onResonanceOutcome?.invoke(
                    current, totalMs, current.durationMs, finished, jumpedEarly, failed,
                    this.recommended, "on:${entryId}:$sessionStartWallMs"
                )
            }
            flush()
            entryId = id
            song = track
            this.recommended = recommended
            counted = false
            started = false
            sessionStartWallMs = wall
            recommendationBucket = null
            failed = false
            totalMs = 0L
        }

        val activeTrack = song
        if (playing && activeTrack != null) {
            failed = false
            if (!started) {
                started = true
                sessionStartWallMs = wall
                if (this.recommended) addEvent(activeTrack, wall, zoneId) {
                    recommendationBucket = it
                    it.copy(recommendedStarts = 1)
                }
            }
        }
        if (!playing || unflushedMs >= 10_000) flush()
        lastTick = now
        wasPlaying = playing
        bitrate = confirmedBitrate
    }

    private fun addEvent(track: Song, time: Long, zone: ZoneId, event: (OnlineHour) -> OnlineHour) {
        val local = Instant.ofEpochMilli(time).atZone(zone)
        merge(event(OnlineHour(local.toLocalDate().toString(), local.hour, track.stableSongKey)))
    }

    private fun merge(activity: OnlineHour) {
        val bucket = activity.day to activity.hour
        pending[bucket] = pending[bucket]?.plus(activity) ?: activity
    }

    private fun flush() {
        song?.let { library.recordHours(it, pending.values.toList()) }
        pending.clear()
        unflushedMs = 0
    }
}
