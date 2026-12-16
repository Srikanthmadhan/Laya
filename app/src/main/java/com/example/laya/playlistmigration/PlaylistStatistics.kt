package com.example.laya.playlistmigration

import com.example.laya.data.repository.OnlineListening
import com.example.laya.domain.model.Song
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import kotlin.math.ln
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class InsightTrack(val source: ImportTrack, val song: Song?) {
    val identity get() = source.identity()
    val artists get() = source.artists.ifEmpty {
        song?.let { migrationArtistCredits(it.artist) }.orEmpty()
    }.distinctBy(PlaylistMatchingEngine::normalize)
    val album get() = source.album ?: song?.album?.takeIf(String::isNotBlank)
    val year get() = source.albumReleaseDate?.take(4)?.toIntOrNull() ?: song?.year?.takeIf { it > 0 }
    val duration get() = source.durationMs ?: song?.durationMs?.takeIf { it > 0 }
    val genre get() = song?.genre?.takeIf { it.isNotBlank() && it != "Unknown" } ?: "Unknown"
    val language get() = song?.catalogueLanguage?.takeIf(String::isNotBlank) ?: "Unknown"
    fun added(zone: ZoneId): LocalDate? {
        val raw = source.sourceAddedAt ?: return null
        return runCatching { OffsetDateTime.parse(raw).atZoneSameInstant(zone).toLocalDate() }
            .recoverCatching { Instant.parse(raw).atZone(zone).toLocalDate() }
            .recoverCatching { LocalDate.parse(raw) }.getOrNull()
    }
}

internal fun Song.insightTrack(index: Int): InsightTrack = InsightTrack(
    ImportTrack(title, migrationArtistCredits(artist), album.takeIf(String::isNotBlank),
        durationMs = durationMs.takeIf { it > 0 }, isrc = normalizeIsrc(recordingId),
        sourceTrackUri = stableSongKey, playlistPosition = index), this
)

internal data class PlaylistStatistics(val tracks: List<InsightTrack>, val zone: ZoneId = ZoneId.systemDefault()) {
    val unique = tracks.distinctBy(InsightTrack::identity).size
    val duplicates = tracks.size - unique
    val durations = tracks.mapNotNull(InsightTrack::duration).sorted()
    val totalDuration = durations.sum()
    val medianDuration = median(durations)
    val averageDuration = durations.average().takeIf(Double::isFinite)
    val shortest = tracks.filter { it.duration != null }.minByOrNull { it.duration ?: 0 }
    val longest = tracks.filter { it.duration != null }.maxByOrNull { it.duration ?: 0 }
    val artistWeight = buildMap<String, Pair<String, Double>> {
        for (track in tracks.distinctBy(InsightTrack::identity)) {
            val artists = track.artists.toSet()
            for (artist in artists) {
                val key = PlaylistMatchingEngine.normalize(artist)
                val existing = get(key)
                put(key, (existing?.first ?: artist) to ((existing?.second ?: 0.0) + 1.0 / artists.size))
            }
        }
    }.values.toMap().toList().sortedByDescending { it.second }
    val albums = counts(tracks.mapNotNull(InsightTrack::album))
    val albumArtists = counts(tracks.flatMap { it.source.albumArtists })
    val genres = counts(tracks.map(InsightTrack::genre))
    val languages = counts(tracks.map(InsightTrack::language))
    val explicit = counts(tracks.map { when (it.source.explicit) { true -> "Explicit"
        false -> "Clean"
        null -> "Unknown" } })
    val years = tracks.mapNotNull(InsightTrack::year).sorted()
    val decades = counts(years.map { "${it / 10 * 10}s" })
    val yearCounts = counts(years.map(Int::toString))
    val days = tracks.mapNotNull { it.added(zone) }.sorted()
    val dayCounts = counts(days.map(LocalDate::toString))
    val weekCounts = counts(days.map {
        val fields = WeekFields.ISO
        "%04d-W%02d".format(java.util.Locale.ROOT, it.get(fields.weekBasedYear()), it.get(fields.weekOfWeekBasedYear()))
    })
    val monthCounts = counts(days.map { YearMonth.from(it).toString() })
    val recent = tracks.mapNotNull { track -> track.added(zone)?.let { it to track } }.sortedByDescending { it.first }
    val popularity = tracks.mapNotNull { it.source.sourcePopularity }.sorted()
    val medianPopularity = median(popularity.map(Int::toLong))
    val popularityBuckets = counts(popularity.map { if (it == 100) "100" else "${it / 10 * 10}–${it / 10 * 10 + 9}" })
    val durationBuckets = counts(durations.map {
        when {
            it < 120_000 -> "Under 2 min"
            it < 240_000 -> "2–4 min"
            it < 360_000 -> "4–6 min"
            else -> "6 min and up"
        }
    })
    private val artistTotal = artistWeight.sumOf { it.second }
    val entropy = artistWeight.sumOf { (_, weight) -> -(weight / artistTotal) * ln(weight / artistTotal) }
    val normalizedDiversity = if (artistWeight.size > 1) entropy / ln(artistWeight.size.toDouble()) else 0.0
    val albumDiversity = if (albums.isEmpty()) 0.0 else albums.size.toDouble() / albums.sumOf { it.second }
    val topArtistConcentration = if (artistTotal > 0) (artistWeight.firstOrNull()?.second ?: 0.0) / artistTotal else 0.0
    val topFiveConcentration = if (artistTotal > 0) artistWeight.take(5).sumOf { it.second } / artistTotal else 0.0
    val repetition = if (tracks.isEmpty()) 0.0 else duplicates.toDouble() / tracks.size

    private fun median(ordered: List<Long>): Double? {
        if (ordered.isEmpty()) return null
        return ordered[(ordered.size - 1) / 2] / 2.0 + ordered[ordered.size / 2] / 2.0
    }

    private fun counts(values: List<String>) = values.groupBy(PlaylistMatchingEngine::normalize).values
        .map { it.first() to it.size }.sortedByDescending { it.second }
}

internal data class PlaylistListening(val entries: List<OnlineListening>, val keys: Set<String>, val firstDay: LocalDate?) {
    val activity = entries.filter { it.key in keys && (firstDay == null || it.day >= firstDay.toString()) }
    val duration = activity.sumOf(OnlineListening::listenedMs)
    val plays = activity.sumOf(OnlineListening::plays)
    val completionRate = if (plays > 0) activity.sumOf(OnlineListening::completions).toDouble() / plays else null
    val skipRate = if (plays > 0) activity.sumOf(OnlineListening::skips).toDouble() / plays else null
    val played = activity.filter { it.plays > 0 || it.listenedMs > 0 }.map { it.key }.toSet()
    val lastPlayed = activity.filter { it.plays > 0 || it.listenedMs > 0 }.maxOfOrNull { it.day }
    val top = activity.groupBy(OnlineListening::key).mapValues { (_, rows) -> rows.sumOf(OnlineListening::plays) }
        .entries.filter { it.value > 0 }.sortedByDescending { it.value }
    val daily = activity.groupBy(OnlineListening::day).mapValues { (_, rows) -> rows.sumOf(OnlineListening::listenedMs) }
        .toSortedMap(reverseOrder())
    val weekly = daily.entries.groupBy { LocalDate.parse(it.key).with(java.time.DayOfWeek.MONDAY) }
        .mapValues { (_, rows) -> rows.sumOf { it.value } }.toSortedMap(reverseOrder())
}

internal enum class PlaylistExportFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"), JSON("json", "application/json"), TXT("txt", "text/plain")
}

internal object PlaylistExports {
    fun encode(name: String, tracks: List<InsightTrack>, format: PlaylistExportFormat): String = when (format) {
        PlaylistExportFormat.CSV -> buildString {
            csvRow(listOf("Playlist Name", "Track Name", "Artist Name(s)", "Album Name", "Track Duration (ms)",
                "ISRC", "Album Release Date", "Added At", "Explicit", "Popularity", "Laya Track ID"))
            for (track in tracks) {
                val source = track.source
                csvRow(listOf(name, source.title, track.artists.joinToString("; "), track.album, track.duration,
                    source.isrc, source.albumReleaseDate, source.sourceAddedAt, source.explicit,
                    source.sourcePopularity, track.song?.stableSongKey))
            }
        }
        PlaylistExportFormat.JSON -> Json.encodeToString(ExportPlaylist(name, tracks.map {
            ExportEntry(it.source.title, it.artists, it.album, it.duration, it.source.isrc, it.source.albumReleaseDate,
                it.source.sourceAddedAt, it.source.explicit, it.source.sourcePopularity, it.song?.stableSongKey)
        }))
        PlaylistExportFormat.TXT -> tracks.joinToString("\n") {
            val title = it.source.title.replace(Regex("[\\r\\n]+"), " ")
            val artists = it.artists.joinToString(", ").replace(Regex("[\\r\\n]+"), " ")
            if (artists.isBlank()) title else "$artists - $title"
        }
    }

    private fun StringBuilder.csvRow(fields: List<Any?>) {
        append(fields.joinToString(",") { value ->
            val text = value?.toString().orEmpty()
            val safe = if (text.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$text" else text
            "\"${safe.replace("\"", "\"\"")}\""
        })
        append("\r\n")
    }

    @kotlinx.serialization.Serializable
    private data class ExportPlaylist(val name: String, val tracks: List<ExportEntry>)

    @kotlinx.serialization.Serializable
    private data class ExportEntry(
        val title: String, val artists: List<String>, val album: String?, val durationMs: Long?, val isrc: String?,
        val albumReleaseDate: String?, val sourceAddedAt: String?, val explicit: Boolean?, val popularity: Int?,
        val layaTrackId: String?
    )
}
