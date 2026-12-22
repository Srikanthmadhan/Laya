package com.example.laya.ui.insights

import com.example.laya.data.repository.LayaRecapData
import com.example.laya.data.repository.RecapRankedEntry
import com.example.laya.data.repository.RecapRanking
import java.time.YearMonth

internal data class RecapPageRow(val title: String, val detail: String, val value: String, val artwork: RecapRankedEntry? = null)
internal data class RecapPage(val title: String, val rows: List<RecapPageRow>, val cover: Boolean = false)

internal fun RecapStatSection.ranking(): RecapRanking? = when (this) {
    RecapStatSection.TOP_SONGS -> RecapRanking.SONGS
    RecapStatSection.TOP_ARTISTS -> RecapRanking.ARTISTS
    RecapStatSection.TOP_ALBUMS -> RecapRanking.ALBUMS
    RecapStatSection.LANGUAGES -> RecapRanking.LANGUAGES
    RecapStatSection.GENRES -> RecapRanking.GENRES
    RecapStatSection.MOST_REPLAYED -> RecapRanking.REPLAYS
    RecapStatSection.MOST_SKIPPED -> RecapRanking.SKIPS
    RecapStatSection.PEAK_HOURS -> RecapRanking.HOURS
    RecapStatSection.NEW_ARTISTS -> RecapRanking.NEW_ARTISTS
    else -> null
}

internal fun recapDuration(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m ${ms / 1000 % 60}s"
}

internal fun recapPages(data: LayaRecapData, style: RecapCustomization): List<RecapPage> = buildList {
    val capacity = when (style.aspectRatio) {
        RecapAspectRatio.STORY_9_16 -> 6
        RecapAspectRatio.PORTRAIT_4_5 -> 5
        RecapAspectRatio.SQUARE_1_1, RecapAspectRatio.LANDSCAPE_16_9 -> 4
    }
    fun addRows(section: RecapStatSection, rows: List<RecapPageRow>) {
        if (section !in style.includedStats || rows.isEmpty()) return
        val chunks = rows.chunked(capacity)
        chunks.forEachIndexed { index, chunk ->
            add(RecapPage(section.label + if (chunks.size > 1) " · ${index + 1}/${chunks.size}" else "", chunk))
        }
    }
    fun ranked(entries: List<RecapRankedEntry>, skipped: Boolean = false): List<RecapPageRow> = entries.mapIndexed { i, entry ->
        RecapPageRow("${i + 1}. ${entry.title}", entry.subtitle,
            "${recapDuration(entry.listenedMs)} · ${entry.plays} plays" + if (skipped) " · ${entry.skips} skips" else "", entry)
    }
    fun metric(title: String, value: String, detail: String = "") = RecapPageRow(title, detail, value)
    if (RecapStatSection.OVERVIEW in style.includedStats) add(RecapPage("Laya Rewind", emptyList(), cover = true))
    if (data.isEmpty) {
        if (isEmpty()) add(RecapPage("Laya Rewind", listOf(metric("No recorded listening", ""))))
        return@buildList
    }
    addRows(RecapStatSection.TOTAL_DURATION, listOf(metric("Listening time", recapDuration(data.totalListeningMs)), metric("Average per day", recapDuration(data.averageDailyListeningMs))))
    addRows(RecapStatSection.QUALIFIED_PLAYS, listOf(metric("Qualified plays", data.qualifiedPlayCount.toString())))
    addRows(RecapStatSection.UNIQUE_COUNTS, listOf(metric("Songs", data.uniqueSongs.toString()), metric("Artists", data.uniqueArtists.toString()), metric("Albums", data.uniqueAlbums.toString())))
    addRows(RecapStatSection.TOP_SONGS, ranked(data.topSongs))
    addRows(RecapStatSection.TOP_ARTISTS, ranked(data.topArtists))
    addRows(RecapStatSection.TOP_ALBUMS, ranked(data.topAlbums))
    if (RecapStatSection.OVERVIEW in style.includedStats && RecapStatSection.TOP_ARTISTS in style.includedStats) data.topArtists.firstOrNull()?.let { artist ->
        add(RecapPage("Artist spotlight", listOf(RecapPageRow(artist.title, artist.subtitle, recapDuration(artist.listenedMs), artist))))
    }
    if (RecapStatSection.OVERVIEW in style.includedStats && RecapStatSection.TOP_ALBUMS in style.includedStats) data.topAlbums.firstOrNull()?.let { album ->
        add(RecapPage("Album spotlight", listOf(RecapPageRow(album.title, album.subtitle, recapDuration(album.listenedMs), album))))
    }
    addRows(RecapStatSection.LANGUAGES, data.topLanguages.mapIndexed { index, row -> metric("${index + 1}. ${row.label}", "${recapDuration(row.listenedMs)} · ${row.plays} plays") })
    addRows(RecapStatSection.GENRES, data.topGenres.mapIndexed { index, row -> metric("${index + 1}. ${row.label}", "${recapDuration(row.listenedMs)} · ${row.plays} plays") })
    addRows(RecapStatSection.MOST_REPLAYED, ranked(data.mostReplayedTracks))
    addRows(RecapStatSection.MOST_SKIPPED, ranked(data.mostSkippedTracks, true))
    addRows(RecapStatSection.STREAKS, listOf(metric("Current streak", "${data.currentStreakDays} days"), metric("Longest streak", "${data.longestStreakDays} days")))
    addRows(RecapStatSection.PEAK_HOURS, data.hourlyListening.map { metric(it.label, "${recapDuration(it.listenedMs)} · ${it.plays} plays", "Measured local hour") })
    addRows(RecapStatSection.DAILY_TRENDS, data.timeline.map { metric(it.day.toString(), "${recapDuration(it.totalMs)} · ${it.plays} plays") })
    addRows(RecapStatSection.MONTHLY_TRENDS, data.timeline.groupBy { YearMonth.from(it.day) }.map { (month, rows) -> metric(month.toString(), "${recapDuration(rows.sumOf { it.totalMs })} · ${rows.sumOf { it.plays }} plays") })
    addRows(RecapStatSection.SOURCE_MIX, listOf(metric("Offline", "${recapDuration(data.offlineListeningMs)} · ${data.offlinePlays} plays"), metric("Online", "${recapDuration(data.onlineListeningMs)} · ${data.onlinePlays} plays")))
    addRows(RecapStatSection.NEW_ARTISTS, ranked(data.newlyDiscoveredArtists))
    if (!data.isEmpty && RecapStatSection.OVERVIEW in style.includedStats) {
        val summary = buildList {
            add(metric("Listening time", recapDuration(data.totalListeningMs)))
            data.topArtists.firstOrNull()?.let { add(metric("Favourite artist", it.title)) }
            data.topSongs.firstOrNull()?.let { add(metric("Most listened song", it.title)) }
            data.timeline.maxByOrNull { it.totalMs }?.takeIf { it.totalMs > 0 }?.let { add(metric("Most active day", it.day.toString())) }
        }
        add(RecapPage("Your Rewind", summary))
    }
    if (isEmpty()) add(RecapPage("Laya Rewind", listOf(metric("Select statistics", ""))))
}
