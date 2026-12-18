package com.example.laya.data.repository

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.recordingIdentity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class RecapTimeRange(val label: String) {
    TODAY("Today"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
    LAST_90_DAYS("Last 90 days"),
    THIS_MONTH("This month"),
    THIS_YEAR("This year"),
    ALL_TIME("All time"),
    CUSTOM("Custom")
}

data class RecapPlaylistScope(
    val id: String,
    val name: String,
    val isOnline: Boolean,
    val songKeys: Set<String>
)

data class RecapFilter(
    val source: InsightsSourceFilter = InsightsSourceFilter.BOTH,
    val range: RecapTimeRange = RecapTimeRange.LAST_30_DAYS,
    val customStart: LocalDate? = null,
    val customEnd: LocalDate? = null,
    val selectedSongKeys: Set<String> = emptySet(),
    val selectedArtists: Set<String> = emptySet(),
    val selectedAlbums: Set<String> = emptySet(),
    val selectedPlaylistIds: Set<String> = emptySet(),
    val selectedLanguages: Set<String> = emptySet(),
    val selectedGenres: Set<String> = emptySet(),
    val rankingLimit: Int = 5
)

data class RecapRankedEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val listenedMs: Long,
    val plays: Int,
    val skips: Int = 0,
    val completions: Int = 0,
    val isOnline: Boolean = false
)

data class RecapDistributionEntry(
    val label: String,
    val listenedMs: Long,
    val plays: Int,
    val share: Float
)

data class RecapTimelinePoint(
    val day: LocalDate,
    val offlineMs: Long,
    val onlineMs: Long,
    val plays: Int
) {
    val totalMs: Long get() = offlineMs + onlineMs
}

data class RecapFilterFacets(
    val songs: List<Pair<String, String>> = emptyList(),
    val artists: List<String> = emptyList(),
    val albums: List<String> = emptyList(),
    val playlists: List<RecapPlaylistScope> = emptyList(),
    val languages: List<String> = emptyList(),
    val genres: List<String> = emptyList()
)

data class LayaRecapData(
    val filter: RecapFilter,
    val startDay: LocalDate,
    val endDay: LocalDate,
    val totalListeningMs: Long,
    val qualifiedPlayCount: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val uniqueAlbums: Int,
    val averageDailyListeningMs: Long,
    val offlineListeningMs: Long,
    val onlineListeningMs: Long,
    val offlinePlays: Int,
    val onlinePlays: Int,
    val topSongs: List<RecapRankedEntry>,
    val topArtists: List<RecapRankedEntry>,
    val topAlbums: List<RecapRankedEntry>,
    val topLanguages: List<RecapDistributionEntry>,
    val topGenres: List<RecapDistributionEntry>,
    val mostReplayedTracks: List<RecapRankedEntry>,
    val mostSkippedTracks: List<RecapRankedEntry>,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val mostActiveHour: Int?,
    val mostActiveDay: DayOfWeek?,
    val timeline: List<RecapTimelinePoint>,
    val filteredByPlaylistMembership: Boolean,
    val playlistMembershipNote: String?,
    val facets: RecapFilterFacets
) {
    val isEmpty: Boolean get() = totalListeningMs == 0L && qualifiedPlayCount == 0
}

private data class RecapAggRecord(
    val key: String,
    val song: Song?,
    val title: String,
    val artist: String,
    val album: String,
    val language: String,
    val genre: String,
    val isOnlineOrigin: Boolean,
    val isDownloaded: Boolean,
    val day: LocalDate,
    val hour: Int?,
    val listenedMs: Long,
    val plays: Int,
    val skips: Int,
    val completions: Int
)

private fun Song?.isDownloadedOnlineTrack(): Boolean =
    this != null && (genre.equals("Downloaded", ignoreCase = true) ||
        (!isOnline && path.contains("/Android/data/com.example.laya/files/downloads")))

private fun Song?.resolvedLanguage(): String =
    this?.catalogueLanguage?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", true) }
        ?.replaceFirstChar { it.titlecase(Locale.ROOT) }
        ?: "Unknown"

private fun Song?.resolvedGenre(): String =
    this?.genre?.trim()?.takeIf {
        it.isNotEmpty() && !it.equals("unknown", true) && !it.equals("downloaded", true)
    } ?: "Unknown"

/**
 * Pure-Kotlin telemetry aggregator for Laya Recap.
 * Never infers listening time from song durations, deduplicates legacy vs. hourly
 * vs. PlayEventEntity records so plays are never double-counted, and evaluates
 * all multi-selection filters before computing rankings and distributions.
 */
internal fun calculateLayaRecap(
    filter: RecapFilter,
    offlineEvents: List<PlayEventEntity>,
    onlineHours: List<OnlineHour>,
    legacyOnlineListening: List<OnlineListening>,
    songsByKey: Map<String, Song>,
    playlists: List<RecapPlaylistScope>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault()
): LayaRecapData {
    val effectiveLimit = filter.rankingLimit.coerceIn(1, 50)
    val dedupedOffline = offlineEvents.distinctBy { it.id }

    val onlineHoursByDayTrack = onlineHours.groupBy { it.day to it.trackKey }
    val legacyByDayTrack = legacyOnlineListening.groupBy { it.day to it.key }

    val allRecords = ArrayList<RecapAggRecord>()

    for (ev in dedupedOffline) {
        val zoned = Instant.ofEpochMilli(ev.startTimeMs).atZone(zone)
        val day = zoned.toLocalDate()
        val song = songsByKey[ev.songKey]
        val downloaded = song.isDownloadedOnlineTrack()
        val originOnline = ev.isOnline || downloaded
        // Prevent double-counting online PlayEvent rows already captured in OnlineHour or legacy OnlineListening.
        if (ev.isOnline && !downloaded && (
                onlineHoursByDayTrack.containsKey(day.toString() to ev.songKey) ||
                    legacyByDayTrack.containsKey(day.toString() to ev.songKey)
                )
        ) {
            continue
        }
        allRecords += RecapAggRecord(
            key = ev.songKey,
            song = song,
            title = song?.title?.takeIf(String::isNotBlank) ?: ev.songTitle.ifBlank { "Unknown track" },
            artist = song?.artist?.takeIf(String::isNotBlank) ?: ev.artist.ifBlank { "Unknown artist" },
            album = song?.album?.takeIf(String::isNotBlank) ?: "Unknown",
            language = song.resolvedLanguage(),
            genre = song.resolvedGenre(),
            isOnlineOrigin = originOnline,
            isDownloaded = downloaded,
            day = day,
            hour = zoned.hour,
            listenedMs = ev.listenedMs.coerceAtLeast(0L),
            plays = if (ev.isSkipped && ev.listenedMs < 15_000L) 0 else 1,
            skips = if (ev.isSkipped) 1 else 0,
            completions = if (ev.isCompleted) 1 else 0
        )
    }

    val combinedOnlineRows = buildList {
        addAll(onlineHours)
        for (legacy in legacyOnlineListening) {
            val dayTrack = legacy.day to legacy.key
            val hasHourly = onlineHoursByDayTrack[dayTrack]?.any { it.listenedMs > 0L || it.plays > 0 } == true
            if (hasHourly) continue
            add(
                OnlineHour(
                    day = legacy.day,
                    hour = -1,
                    trackKey = legacy.key,
                    listenedMs = legacy.listenedMs,
                    estimatedBytes = legacy.estimatedBytes,
                    plays = legacy.plays,
                    skips = legacy.skips,
                    completions = legacy.completions,
                    sessions = legacy.sessions,
                    completionPercentTotal = legacy.completionPercentTotal
                )
            )
        }
    }

    for (h in combinedOnlineRows) {
        val day = runCatching { LocalDate.parse(h.day) }.getOrNull() ?: continue
        val song = songsByKey[h.trackKey]
        val downloaded = song.isDownloadedOnlineTrack()
        allRecords += RecapAggRecord(
            key = h.trackKey,
            song = song,
            title = song?.title?.takeIf(String::isNotBlank) ?: h.trackKey.removePrefix("jiosaavn:"),
            artist = song?.artist?.takeIf(String::isNotBlank) ?: "Unknown artist",
            album = song?.album?.takeIf(String::isNotBlank) ?: "Unknown",
            language = song.resolvedLanguage(),
            genre = song.resolvedGenre(),
            isOnlineOrigin = true,
            isDownloaded = downloaded,
            day = day,
            hour = h.hour.takeIf { it in 0..23 },
            listenedMs = h.listenedMs.coerceAtLeast(0L),
            plays = h.plays.coerceAtLeast(0),
            skips = h.skips.coerceAtLeast(0),
            completions = h.completions.coerceAtLeast(0)
        )
    }

    val endDay = when (filter.range) {
        RecapTimeRange.CUSTOM -> (filter.customEnd ?: today).coerceAtMost(today)
        else -> today
    }
    val earliestDay = allRecords.minOfOrNull { it.day } ?: endDay
    val startDay = when (filter.range) {
        RecapTimeRange.TODAY -> endDay
        RecapTimeRange.LAST_7_DAYS -> endDay.minusDays(6)
        RecapTimeRange.LAST_30_DAYS -> endDay.minusDays(29)
        RecapTimeRange.LAST_90_DAYS -> endDay.minusDays(89)
        RecapTimeRange.THIS_MONTH -> endDay.withDayOfMonth(1)
        RecapTimeRange.THIS_YEAR -> endDay.withDayOfYear(1)
        RecapTimeRange.ALL_TIME -> earliestDay
        RecapTimeRange.CUSTOM -> (filter.customStart ?: endDay.minusDays(29)).coerceAtMost(endDay)
    }

    val playlistMemberKeys = if (filter.selectedPlaylistIds.isEmpty()) emptySet() else {
        playlists.filter { it.id in filter.selectedPlaylistIds }.flatMapTo(HashSet()) { it.songKeys }
    }
    val playlistFilterActive = filter.selectedPlaylistIds.isNotEmpty()
    val normalizedSelectedArtists = filter.selectedArtists.map(::catalogText).filter(String::isNotEmpty).toSet()
    val normalizedSelectedAlbums = filter.selectedAlbums.map(::catalogText).filter(String::isNotEmpty).toSet()

    val filtered = allRecords.filter { record ->
        if (record.day.isBefore(startDay) || record.day.isAfter(endDay)) return@filter false
        val matchesSource = when (filter.source) {
            InsightsSourceFilter.OFFLINE -> !record.isOnlineOrigin
            InsightsSourceFilter.ONLINE -> record.isOnlineOrigin
            InsightsSourceFilter.BOTH -> true
        }
        if (!matchesSource) return@filter false
        if (filter.selectedSongKeys.isNotEmpty() && record.key !in filter.selectedSongKeys) return@filter false
        if (playlistFilterActive && record.key !in playlistMemberKeys) return@filter false
        if (normalizedSelectedArtists.isNotEmpty()) {
            val credits = ArtistCreditParser.parse(record.artist, record.title)
                .map { catalogText(it.name) }.toSet() + catalogText(record.artist)
            if (credits.none { it in normalizedSelectedArtists }) return@filter false
        }
        if (normalizedSelectedAlbums.isNotEmpty() && catalogText(record.album) !in normalizedSelectedAlbums) {
            return@filter false
        }
        if (filter.selectedLanguages.isNotEmpty() && record.language !in filter.selectedLanguages) return@filter false
        if (filter.selectedGenres.isNotEmpty() && record.genre !in filter.selectedGenres) return@filter false
        true
    }

    val facets = buildFacets(allRecords, playlists)

    val totalMs = filtered.sumOf { it.listenedMs }
    val qualifiedPlays = filtered.sumOf { it.plays }
    val offlineMs = filtered.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs }
    val onlineMs = filtered.filter { it.isOnlineOrigin }.sumOf { it.listenedMs }
    val offlinePlays = filtered.filter { !it.isOnlineOrigin }.sumOf { it.plays }
    val onlinePlays = filtered.filter { it.isOnlineOrigin }.sumOf { it.plays }

    val songGroups = filtered.groupBy { rec ->
        val song = rec.song
        if (song != null) {
            val id = song.recordingIdentity(song.recordingId)
            val recId = id.recordingId
            if (recId != null) "isrc:$recId"
            else if (id.title.isNotEmpty() && id.artists.isNotEmpty() && id.durationMs > 0L) {
                "rec:${id.title}|${id.artists.sorted().joinToString(",")}|${id.durationMs / 3_000L}"
            } else rec.key
        } else rec.key
    }

    val topSongsAll = songGroups.entries.map { (id, rows) ->
        val first = rows.first()
        RecapRankedEntry(
            key = id,
            title = first.title,
            subtitle = first.artist,
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            skips = rows.sumOf { it.skips },
            completions = rows.sumOf { it.completions },
            isOnline = rows.any { it.isOnlineOrigin }
        )
    }

    val topSongs = topSongsAll
        .sortedWith(compareByDescending<RecapRankedEntry> { it.listenedMs }.thenByDescending { it.plays }.thenBy { it.title })
        .take(effectiveLimit)

    val mostReplayed = topSongsAll
        .filter { it.plays > 0 }
        .sortedWith(compareByDescending<RecapRankedEntry> { it.plays }.thenByDescending { it.listenedMs }.thenBy { it.title })
        .take(effectiveLimit)

    val mostSkipped = topSongsAll
        .filter { it.skips > 0 }
        .sortedWith(compareByDescending<RecapRankedEntry> { it.skips }.thenBy { it.plays }.thenBy { it.title })
        .take(effectiveLimit)

    val artistGroups = HashMap<String, MutableList<RecapAggRecord>>()
    val artistNames = HashMap<String, String>()
    for (rec in filtered) {
        val credits = ArtistCreditParser.parse(rec.artist, rec.title).map { it.name }.filter { catalogText(it).isNotEmpty() }
            .ifEmpty { listOf(rec.artist) }
        for (name in credits) {
            val k = catalogText(name)
            artistNames.putIfAbsent(k, name)
            artistGroups.getOrPut(k) { ArrayList() }.add(rec)
        }
    }
    val topArtists = artistGroups.entries.map { (key, rows) ->
        val trackCount = rows.map { it.key }.distinct().size
        RecapRankedEntry(
            key = key,
            title = artistNames[key] ?: "Unknown artist",
            subtitle = "$trackCount ${if (trackCount == 1) "track" else "tracks"}",
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            isOnline = rows.any { it.isOnlineOrigin }
        )
    }.sortedWith(compareByDescending<RecapRankedEntry> { it.listenedMs }.thenByDescending { it.plays }.thenBy { it.title })
        .take(effectiveLimit)

    val albumGroups = filtered.groupBy { catalogText(it.album).ifBlank { "unknown" } }
    val topAlbums = albumGroups.entries
        .filter { (key, rows) -> key != "unknown" || rows.any { it.album == "Unknown" } }
        .map { (key, rows) ->
            val first = rows.first()
            RecapRankedEntry(
                key = key,
                title = first.album,
                subtitle = first.artist,
                artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
                listenedMs = rows.sumOf { it.listenedMs },
                plays = rows.sumOf { it.plays },
                isOnline = rows.any { it.isOnlineOrigin }
            )
        }
        .sortedWith(compareByDescending<RecapRankedEntry> { it.listenedMs }.thenByDescending { it.plays }.thenBy { it.title })
        .take(effectiveLimit)

    val uniqueArtistsCount = artistGroups.keys.count { it.isNotEmpty() && it != "unknown artist" }
    val uniqueAlbumsCount = albumGroups.keys.count { it.isNotEmpty() && it != "unknown" }

    val topLanguages = buildDistribution(filtered, totalMs, effectiveLimit) { it.language }
    val topGenres = buildDistribution(filtered, totalMs, effectiveLimit) { it.genre }

    val activeDays = filtered.filter { it.listenedMs > 0L || it.plays > 0 }.mapTo(HashSet()) { it.day }
    val streaks = listeningStreaks(activeDays, endDay)

    val hourTotals = HashMap<Int, Long>()
    val dowTotals = HashMap<DayOfWeek, Long>()
    for (rec in filtered) {
        rec.hour?.let { h -> hourTotals[h] = (hourTotals[h] ?: 0L) + rec.listenedMs }
        dowTotals[rec.day.dayOfWeek] = (dowTotals[rec.day.dayOfWeek] ?: 0L) + rec.listenedMs
    }
    val mostActiveHour = hourTotals.entries.maxByOrNull { it.value }?.takeIf { it.value > 0L }?.key
    val mostActiveDay = dowTotals.entries.maxByOrNull { it.value }?.takeIf { it.value > 0L }?.key

    val timeline = filtered.groupBy { it.day }.entries
        .sortedBy { it.key }
        .map { (day, rows) ->
            RecapTimelinePoint(
                day = day,
                offlineMs = rows.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs },
                onlineMs = rows.filter { it.isOnlineOrigin }.sumOf { it.listenedMs },
                plays = rows.sumOf { it.plays }
            )
        }

    val daySpan = (ChronoUnit.DAYS.between(startDay, endDay) + 1L).coerceAtLeast(1L)
    val avgDailyMs = if (totalMs > 0L) totalMs / daySpan else 0L

    return LayaRecapData(
        filter = filter,
        startDay = startDay,
        endDay = endDay,
        totalListeningMs = totalMs,
        qualifiedPlayCount = qualifiedPlays,
        uniqueSongs = songGroups.size,
        uniqueArtists = uniqueArtistsCount,
        uniqueAlbums = uniqueAlbumsCount,
        averageDailyListeningMs = avgDailyMs,
        offlineListeningMs = offlineMs,
        onlineListeningMs = onlineMs,
        offlinePlays = offlinePlays,
        onlinePlays = onlinePlays,
        topSongs = topSongs,
        topArtists = topArtists,
        topAlbums = topAlbums,
        topLanguages = topLanguages,
        topGenres = topGenres,
        mostReplayedTracks = mostReplayed,
        mostSkippedTracks = mostSkipped,
        currentStreakDays = streaks.current,
        longestStreakDays = streaks.longest,
        mostActiveHour = mostActiveHour,
        mostActiveDay = mostActiveDay,
        timeline = timeline,
        filteredByPlaylistMembership = playlistFilterActive,
        playlistMembershipNote = if (playlistFilterActive) {
            "Filtered by current playlist membership (historical playback context may differ)."
        } else null,
        facets = facets
    )
}

private fun buildDistribution(
    records: List<RecapAggRecord>,
    totalMs: Long,
    limit: Int,
    selector: (RecapAggRecord) -> String
): List<RecapDistributionEntry> {
    if (records.isEmpty()) return emptyList()
    val grouped = records.groupBy(selector)
    val denom = totalMs.coerceAtLeast(1L).toFloat()
    return grouped.entries.map { (label, rows) ->
        val ms = rows.sumOf { it.listenedMs }
        RecapDistributionEntry(
            label = label,
            listenedMs = ms,
            plays = rows.sumOf { it.plays },
            share = (ms / denom).coerceIn(0f, 1f)
        )
    }.sortedWith(compareByDescending<RecapDistributionEntry> { it.listenedMs }.thenByDescending { it.plays }.thenBy { it.label })
        .take(limit)
}

private fun buildFacets(
    records: List<RecapAggRecord>,
    playlists: List<RecapPlaylistScope>
): RecapFilterFacets {
    val songMap = linkedMapOf<String, String>()
    val artistSet = linkedSetOf<String>()
    val albumSet = linkedSetOf<String>()
    val langSet = linkedSetOf<String>()
    val genreSet = linkedSetOf<String>()
    for (rec in records.sortedByDescending { it.listenedMs }) {
        songMap.putIfAbsent(rec.key, "${rec.title} · ${rec.artist}")
        ArtistCreditParser.parse(rec.artist, rec.title).forEach { credit ->
            if (credit.name.isNotBlank()) artistSet += credit.name
        }
        if (rec.album.isNotBlank()) albumSet += rec.album
        langSet += rec.language
        genreSet += rec.genre
    }
    return RecapFilterFacets(
        songs = songMap.entries.map { it.key to it.value },
        artists = artistSet.sorted(),
        albums = albumSet.sorted(),
        playlists = playlists.sortedBy { it.name.lowercase(Locale.ROOT) },
        languages = langSet.sorted(),
        genres = genreSet.sorted()
    )
}
