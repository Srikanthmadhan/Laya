package com.example.laya.data.repository

import com.example.laya.data.local.db.entity.PlayEventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class ListeningEventSlice(
    val day: LocalDate,
    val hour: Int,
    val listenedMs: Long,
    val plays: Int,
    val completions: Int,
    val skips: Int,
    val sessions: Int
)

internal fun qualifiedPlayThreshold(durationMs: Long): Long =
    if (durationMs > 0) (durationMs / 2).coerceIn(5_000L, 30_000L) else 30_000L

/** Historical session-only records retain their recorded start bucket. */
internal fun PlayEventEntity.listeningSlices(zone: ZoneId): List<ListeningEventSlice> {
    if (listenedMs <= 0) return emptyList()
    val threshold = qualifiedPlayThreshold(durationMs)
    fun legacy(): List<ListeningEventSlice> {
        val local = Instant.ofEpochMilli(startTimeMs).atZone(zone)
        return listOf(ListeningEventSlice(local.toLocalDate(), local.hour, listenedMs,
            if (listenedMs >= threshold) 1 else 0, if (isCompleted) 1 else 0, if (isSkipped) 1 else 0, 1))
    }
    val encoded = listeningIntervals ?: return legacy()
    val intervals = encoded.split(';').mapNotNull { part ->
        val values = part.split(',')
        if (values.size != 2) return@mapNotNull null
        val start = values[0].toLongOrNull() ?: return@mapNotNull null
        val end = values[1].toLongOrNull() ?: return@mapNotNull null
        (start to end).takeIf { start >= 0 && end > start }
    }
    if (intervals.isEmpty() || intervals.sumOf { it.second - it.first } != listenedMs) return legacy()
    val slices = mutableListOf<ListeningEventSlice>()
    var cumulative = 0L
    for ((start, end) in intervals) {
        var cursor = start
        while (cursor < end) {
            val local = Instant.ofEpochMilli(cursor).atZone(zone)
            val boundary = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
            val next = minOf(end, boundary.coerceAtLeast(cursor + 1))
            val elapsed = next - cursor
            val play = if (cumulative < threshold && cumulative + elapsed >= threshold) 1 else 0
            cumulative += elapsed
            slices.add(ListeningEventSlice(local.toLocalDate(), local.hour, elapsed, play, 0, 0, 0))
            cursor = next
        }
    }
    slices[slices.lastIndex] = slices.last().copy(completions = if (isCompleted) 1 else 0,
        skips = if (isSkipped) 1 else 0, sessions = 1)
    return slices
}
