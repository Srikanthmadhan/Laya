package com.example.laya.data.repository

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal enum class InsightPeriod(val label: String) {
    TODAY("Today"), WEEK("Week"), MONTH("Month"), QUARTER("Last 3 months"),
    YEAR("Year"), ALL("All time"), CUSTOM("Custom range");

    fun range(today: LocalDate, first: LocalDate?, custom: InsightRange?): InsightRange = InsightRange(
        when (this) {
            TODAY -> today
            WEEK -> today.minusDays(6)
            MONTH -> today.minusMonths(1).plusDays(1)
            QUARTER -> today.minusMonths(3).plusDays(1)
            YEAR -> today.minusYears(1).plusDays(1)
            ALL -> first?.coerceAtMost(today) ?: today
            CUSTOM -> custom?.start ?: today
        },
        if (this == CUSTOM) custom?.end ?: today else today
    )
}

internal data class InsightRange(val start: LocalDate, val end: LocalDate) {
    val days get() = ChronoUnit.DAYS.between(start, end) + 1
    fun previous() = InsightRange(start.minusDays(days), start.minusDays(1))
    operator fun contains(day: LocalDate) = day in start..end
}

internal data class InsightTotals(
    val listenedMs: Long, val plays: Int, val songs: Int, val artists: Int, val albums: Int,
    val averageMs: Long, val bytes: Long, val completion: Float?, val skip: Float?, val discovery: Float?
)

internal data class InsightDay(
    val day: LocalDate,
    val listenedMs: Long,
    val sessions: Int,
    val completed: Int,
    val skipped: Int
)

internal data class InsightSlice(val label: String, val listenedMs: Long)

internal enum class InsightRanking(val label: String) {
    SONGS("Top songs"), ARTISTS("Top artists"), ALBUMS("Top albums"),
    REPLAYS("Most replayed"), SKIPS("Most skipped")
}

internal data class RankedListening(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Song>,
    val listenedMs: Long,
    val plays: Int,
    val skips: Int
) {
    val artwork get() = tracks.firstNotNullOfOrNull { it.artworkUri }
}

internal data class RecommendationStats(
    val songs: Int,
    val completed: Int,
    val skipped: Int,
    val favourites: Int,
    val newArtists: Int,
    val acceptance: Float?
)

internal data class OnlineInsightsReport(
    val range: InsightRange,
    val comparisonRange: InsightRange?,
    val totals: InsightTotals,
    val previous: InsightTotals?,
    val days: List<InsightDay>,
    val hourly: List<Long>,
    val languages: List<InsightSlice>,
    val artistShares: List<InsightSlice>,
    val decades: List<InsightSlice>,
    val discovery: List<InsightSlice>,
    val rankings: Map<InsightRanking, List<RankedListening>>,
    val streak: Int,
    val longest: Int,
    val windowHistory: Boolean,
    val recommendations: RecommendationStats,
    val personality: List<String>
)

private data class TrackInfo(val song: Song, val artists: List<String>, val albumKey: String?)

private data class ListeningBucket(val date: LocalDate, val hour: OnlineHour)

internal fun percent(part: Int, total: Int): Float? = if (total > 0) 100f * part / total else null

internal fun calculateOnlineInsights(
    legacyListening: List<OnlineListening>,
    activity: List<OnlineHour>,
    songs: Map<String, Song>,
    period: InsightPeriod,
    today: LocalDate,
    custom: InsightRange? = null,
    recordedFirsts: Map<String, LocalDate> = emptyMap()
): OnlineInsightsReport {
    val legacy = legacyListening.map {
        OnlineHour(it.day, -1, it.key, it.listenedMs, it.estimatedBytes, it.plays, it.skips,
            it.completions, it.sessions, it.completionPercentTotal)
    }
    val records = (legacy + activity).mapNotNull { value ->
        runCatching { LocalDate.parse(value.day) }.getOrNull()?.let { ListeningBucket(it, value) }
    }.filter { it.date <= today }
    val heard = records.filter { it.hour.listenedMs > 0 }
    val firstByTrack = recordedFirsts.toMutableMap()
    heard.forEach { firstByTrack.merge(it.hour.trackKey, it.date, ::minOf) }
    val trackKeys = records.mapTo(firstByTrack.keys.toMutableSet()) { it.hour.trackKey }
    val tracks = trackKeys.mapNotNull(songs::get).associate { song ->
        val artists = ArtistCreditParser.parse(song.artist, song.title).map { it.name }
            .filter { catalogText(it).isNotEmpty() }
        val album = catalogText(song.album).takeIf(String::isNotEmpty)?.let { "$it|${song.year}" }
        song.stableSongKey to TrackInfo(song, artists, album)
    }
    val firstByArtist = mutableMapOf<String, LocalDate>()
    firstByTrack.forEach { (track, date) ->
        tracks[track]?.artists?.forEach { artist -> firstByArtist.merge(catalogText(artist), date, ::minOf) }
    }
    val range = period.range(today, records.minOfOrNull(ListeningBucket::date), custom)
    val comparisonRange = range.previous().takeUnless { period == InsightPeriod.ALL }
    val selected = records.filter { it.date in range }
    val previous = comparisonRange?.let { interval -> records.filter { it.date in interval } }
    val selectedHeard = selected.filter { it.hour.listenedMs > 0 }
    fun totals(rows: List<ListeningBucket>, interval: InsightRange): InsightTotals {
        val listened = rows.sumOf { it.hour.listenedMs }
        val heardKeys = rows.asSequence().filter { it.hour.listenedMs > 0 }
            .map { it.hour.trackKey }.toSet()
        val details = heardKeys.mapNotNull(tracks::get)
        val sessions = rows.sumOf { it.hour.sessions }
        return InsightTotals(listened, rows.sumOf { it.hour.plays }, heardKeys.size,
            details.flatMap(TrackInfo::artists).map(::catalogText).distinct().size,
            details.mapNotNull(TrackInfo::albumKey).distinct().size,
            listened / interval.days.coerceAtLeast(1), rows.sumOf { it.hour.estimatedBytes },
            percent(rows.sumOf { it.hour.completions }, sessions),
            percent(rows.sumOf { it.hour.skips }, sessions),
            percent(heardKeys.count { firstByTrack[it]?.let { date -> date in interval } == true }, heardKeys.size))
    }
    val totals = totals(selected, range)
    val days = selected.groupBy(ListeningBucket::date).map { (day, rows) ->
        InsightDay(day, rows.sumOf { it.hour.listenedMs }, rows.sumOf { it.hour.sessions },
            rows.sumOf { it.hour.completions }, rows.sumOf { it.hour.skips })
    }.sortedBy(InsightDay::day)
    val activeDays = days.filter { it.listenedMs > 0 }.map(InsightDay::day)
    val activeDates = activeDays.toSet()
    var longest = 0
    var run = 0
    activeDays.forEachIndexed { index, day ->
        run = if (activeDays.getOrNull(index - 1) == day.minusDays(1)) run + 1 else 1
        longest = maxOf(longest, run)
    }
    val start = if (range.end in activeDates) range.end else range.end.minusDays(1)
    val streak = generateSequence(start) { it.minusDays(1) }.takeWhile(activeDates::contains).count()
    val hourly = LongArray(24)
    selectedHeard.forEach { if (it.hour.hour in hourly.indices) hourly[it.hour.hour] += it.hour.listenedMs }

    fun slices(label: (TrackInfo?) -> List<String>): List<InsightSlice> {
        val values = linkedMapOf<String, Pair<String, Long>>()
        selectedHeard.forEach { row ->
            val names = label(tracks[row.hour.trackKey])
            names.forEach { name ->
                val key = catalogText(name)
                val previousValue = values[key]
                values[key] = (previousValue?.first ?: name) to
                    ((previousValue?.second ?: 0L) + row.hour.listenedMs / names.size)
            }
        }
        return values.values.map { (name, ms) -> InsightSlice(name, ms) }.sortedByDescending(InsightSlice::listenedMs)
    }

    val languages = slices { listOf(it?.song?.catalogueLanguage?.replaceFirstChar(Char::titlecase) ?: "Language unavailable") }
    val artistShares = slices { it?.artists?.takeIf(List<String>::isNotEmpty) ?: listOf("Artist unavailable") }
    val decades = slices { details ->
        listOf(details?.song?.year?.takeIf { it > 0 }?.let { "${it / 10 * 10}s" } ?: "Release year unavailable")
    }
    val newMs = selectedHeard.filter { firstByTrack[it.hour.trackKey] == it.date }.sumOf { it.hour.listenedMs }
    val discovery = listOf(InsightSlice("First day heard", newMs), InsightSlice("Heard on later days", totals.listenedMs - newMs))

    val perTrack = selected.filter { it.hour.listenedMs > 0 || it.hour.plays > 0 || it.hour.skips > 0 }
        .groupBy { it.hour.trackKey }.mapNotNull { (key, rows) ->
            val song = tracks[key]?.song ?: return@mapNotNull null
            RankedListening(key, song.title, song.artist, listOf(song), rows.sumOf { it.hour.listenedMs },
                rows.sumOf { it.hour.plays }, rows.sumOf { it.hour.skips })
        }.sortedByDescending(RankedListening::listenedMs)
    fun rankGroup(artists: Boolean): List<RankedListening> {
        val groups = linkedMapOf<String, MutableList<RankedListening>>()
        val titles = mutableMapOf<String, String>()
        perTrack.forEach { rank ->
            val track = tracks.getValue(rank.key)
            val labels = if (artists) track.artists.map { catalogText(it) to it }
                else listOfNotNull(track.albumKey?.let { it to track.song.album })
            labels.forEach { (key, title) ->
                titles.putIfAbsent(key, title)
                groups.getOrPut(key, ::mutableListOf).add(rank)
            }
        }
        return groups.map { (key, group) ->
            RankedListening(key, titles.getValue(key), "${group.size} tracks",
                group.flatMap(RankedListening::tracks), group.sumOf(RankedListening::listenedMs),
                group.sumOf(RankedListening::plays), group.sumOf(RankedListening::skips))
        }.sortedByDescending(RankedListening::listenedMs).take(20)
    }
    val rankings = mapOf(
        InsightRanking.SONGS to perTrack.take(20),
        InsightRanking.ARTISTS to rankGroup(true),
        InsightRanking.ALBUMS to rankGroup(false),
        InsightRanking.REPLAYS to perTrack.filter { it.plays >= 2 }.sortedByDescending(RankedListening::plays).take(20),
        InsightRanking.SKIPS to perTrack.filter { it.skips > 0 }.sortedByDescending(RankedListening::skips).take(20)
    )
    val autoplayDiscoveries = selected.asSequence()
        .filter { it.hour.recommendedPlays > 0 && it.date == firstByTrack[it.hour.trackKey] }
        .map { it.hour.trackKey }.toSet()
    val recommendations = RecommendationStats(autoplayDiscoveries.size, selected.sumOf { it.hour.recommendedCompletions },
        selected.sumOf { it.hour.recommendedSkips },
        selected.filter { it.hour.recommendedFavourites > 0 }.map { it.hour.trackKey }.distinct().size,
        autoplayDiscoveries.flatMap { key ->
            tracks[key]?.artists.orEmpty().map(::catalogText).filter { firstByArtist[it] == firstByTrack[key] }
        }.distinct().size,
        percent(selected.sumOf { it.hour.recommendedPlays }, selected.sumOf { it.hour.recommendedStarts })?.coerceAtMost(100f))
    val personality = buildList {
        if (activeDates.size >= 5 && totals.plays >= 15) {
            val hour = hourly.indices.maxBy { hourly[it] }
            if (hourly.sum() >= 60 * 60_000L && hourly[hour] >= 10 * 60_000L) {
                add("Your busiest hour is %02d:00.".format(java.util.Locale.ROOT, hour))
            }
            add("You listened to ${totals.artists} artists over ${activeDates.size} active days.")
            totals.discovery?.let { add("${it.toInt()}% of your songs were first heard in this period.") }
            languages.firstOrNull { it.label != "Language unavailable" && it.listenedMs >= 30 * 60_000L }?.let {
                add("${it.label} leads the listening with a known language.")
            }
        }
    }
    return OnlineInsightsReport(range, comparisonRange, totals, comparisonRange?.let { totals(previous.orEmpty(), it) },
        days, hourly.toList(), languages, artistShares, decades, discovery, rankings, streak, longest,
        selected.isNotEmpty(), recommendations, personality)
}
