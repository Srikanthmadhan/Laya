package com.example.laya.data.repository

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.recordingIdentity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class InsightsSourceFilter(val label: String) {
    BOTH("All listening"),
    OFFLINE("Offline"),
    ONLINE("Online")
}

enum class UnifiedInsightsRange(val label: String) {
    TODAY("Today"),
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year"),
    ALL_TIME("All time")
}

data class UnifiedRankedItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val listenedMs: Long,
    val plays: Int,
    val isOnline: Boolean
)

data class UnifiedTransportSplit(
    val localMs: Long,
    val streamedMs: Long,
    val downloadedMs: Long
)

data class UnifiedRecommendationSummary(
    val impressions: Int,
    val acceptedPlays: Int,
    val completions: Int,
    val skips: Int,
    val newDiscoveries: Int,
    val acceptanceRate: Float?
)

data class UnifiedDayStat(
    val day: LocalDate,
    val offlineMs: Long,
    val onlineMs: Long
) {
    val totalMs: Long get() = offlineMs + onlineMs
}

data class UnifiedInsightsReport(
    val filter: InsightsSourceFilter,
    val range: UnifiedInsightsRange,
    val startDay: LocalDate,
    val endDay: LocalDate,
    val totalListeningMs: Long,
    val offlineListeningMs: Long,
    val onlineListeningMs: Long,
    val totalPlays: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
    val uniqueAlbums: Int,
    val completionRate: Float?,
    val skipRate: Float?,
    val discoveryRate: Float?,
    val firstTimeTracks: Int,
    val repeatedTracks: Int,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val transportSplit: UnifiedTransportSplit,
    val topTracks: List<UnifiedRankedItem>,
    val topArtists: List<UnifiedRankedItem>,
    val topAlbums: List<UnifiedRankedItem>,
    val knownGenres: Map<String, Long>,
    val knownLanguages: Map<String, Long>,
    val dailyTrend: List<UnifiedDayStat>,
    val heatmap: Array<IntArray>,
    val recommendationSummary: UnifiedRecommendationSummary,
    val summaryBullets: List<String>,
    val shareableRecap: String
)

data class InsightsSelection(
    val song: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val language: String = ""
) {
    internal fun matches(metadata: Song?, title: String, creditedArtist: String, creditedAlbum: String): Boolean {
        fun matchesTerm(term: String, value: String): Boolean =
            term.isBlank() || catalogText(term).let { it.isNotBlank() && catalogText(value).contains(it) }
        return matchesTerm(song, title) && matchesTerm(artist, creditedArtist) &&
            matchesTerm(album, creditedAlbum) && matchesTerm(genre, metadata?.genre.orEmpty()) &&
            matchesTerm(language, metadata?.catalogueLanguage.orEmpty())
    }
}

private fun Song.isOnlineDownload(): Boolean =
    genre.equals("Downloaded", ignoreCase = true) ||
        (!isOnline && path.contains("/Android/data/com.example.laya/files/downloads"))

internal fun calculateUnifiedInsights(
    filter: InsightsSourceFilter,
    offlineEvents: List<PlayEventEntity>,
    onlineHours: List<OnlineHour>,
    legacyOnlineListening: List<OnlineListening>,
    resonanceEvents: List<ResonanceEventEntity>,
    songsByKey: Map<String, Song>,
    range: UnifiedInsightsRange,
    today: LocalDate,
    zone: ZoneId,
    customStartDay: LocalDate? = null,
    selection: InsightsSelection = InsightsSelection(),
    rankLimit: Int = 10,
    downloadedTrackKeys: Set<String> = emptySet()
): UnifiedInsightsReport {
    val dedupedOffline = offlineEvents.distinctBy { it.id }

    val startDay = customStartDay ?: when (range) {
        UnifiedInsightsRange.TODAY -> today
        UnifiedInsightsRange.WEEK -> today.minusDays(6)
        UnifiedInsightsRange.MONTH -> today.minusMonths(1).plusDays(1)
        UnifiedInsightsRange.YEAR -> today.minusYears(1).plusDays(1)
        UnifiedInsightsRange.ALL_TIME -> {
            val minOff = dedupedOffline.minOfOrNull {
                Instant.ofEpochMilli(it.startTimeMs).atZone(zone).toLocalDate()
            }
            val minOn = onlineHours.mapNotNull { runCatching { LocalDate.parse(it.day) }.getOrNull() }.minOrNull()
            val minLeg = legacyOnlineListening.mapNotNull { runCatching { LocalDate.parse(it.day) }.getOrNull() }.minOrNull()
            listOfNotNull(minOff, minOn, minLeg, today).min()
        }
    }

    val onlineHoursByDayTrack = onlineHours.groupBy { it.day to it.trackKey }
    val legacyRows = legacyOnlineListening.map {
        OnlineHour(
            day = it.day,
            hour = -1,
            trackKey = it.key,
            listenedMs = it.listenedMs,
            estimatedBytes = it.estimatedBytes,
            plays = it.plays,
            skips = it.skips,
            completions = it.completions,
            sessions = it.sessions,
            completionPercentTotal = it.completionPercentTotal
        )
    }

    data class AggEntry(
        val key: String,
        val song: Song?,
        val title: String,
        val artist: String,
        val album: String,
        val isOnlineOrigin: Boolean,
        val isDownloaded: Boolean,
        val day: LocalDate,
        val hour: Int,
        val listenedMs: Long,
        val plays: Int,
        val completed: Int,
        val skipped: Int,
        val sessions: Int
    )

    val entries = ArrayList<AggEntry>()

    // 1) Process PlayEventEntity (local + downloaded online tracks)
    for (ev in dedupedOffline) {
        val local = Instant.ofEpochMilli(ev.startTimeMs).atZone(zone)
        val day = local.toLocalDate()
        if (day.isBefore(startDay) || day.isAfter(today)) continue
        val song = songsByKey[ev.songKey]
        val downloaded = song?.isOnlineDownload() == true || ev.songKey in downloadedTrackKeys
        val originOnline = ev.isOnline || downloaded
        // Avoid double counting legacy online PlayEvents already represented in onlineHours
        if (ev.isOnline && !downloaded && onlineHoursByDayTrack.containsKey(day.toString() to ev.songKey)) continue
        val include = when (filter) {
            InsightsSourceFilter.OFFLINE -> !originOnline
            InsightsSourceFilter.ONLINE -> originOnline
            InsightsSourceFilter.BOTH -> true
        }
        if (!include || !selection.matches(song, song?.title ?: ev.songTitle, song?.artist ?: ev.artist, song?.album.orEmpty())) continue
        entries += AggEntry(
            key = ev.songKey,
            song = song,
            title = song?.title ?: ev.songTitle,
            artist = song?.artist ?: ev.artist,
            album = song?.album.orEmpty(),
            isOnlineOrigin = originOnline,
            isDownloaded = downloaded,
            day = day,
            hour = local.hour,
            listenedMs = ev.listenedMs.coerceAtLeast(0L),
            plays = 1,
            completed = if (ev.isCompleted) 1 else 0,
            skipped = if (ev.isSkipped) 1 else 0,
            sessions = 1
        )
    }

    // 2) Process OnlineHour + legacy OnlineListening (always ONLINE origin, without double-counting)
    if (filter != InsightsSourceFilter.OFFLINE) {
        val onlineRows = onlineHours + legacyRows.filterNot { legacy ->
            onlineHoursByDayTrack[legacy.day to legacy.trackKey]?.any { it.listenedMs > 0L || it.plays > 0 } == true
        }
        for (h in onlineRows) {
            val day = runCatching { LocalDate.parse(h.day) }.getOrNull() ?: continue
            if (day.isBefore(startDay) || day.isAfter(today)) continue
            val song = songsByKey[h.trackKey]
            val downloaded = song?.isOnlineDownload() == true || h.trackKey in downloadedTrackKeys
            if (!selection.matches(song, song?.title ?: h.trackKey.removePrefix("jiosaavn:"), song?.artist.orEmpty(), song?.album.orEmpty())) continue
            entries += AggEntry(
                key = h.trackKey,
                song = song,
                title = song?.title ?: h.trackKey.removePrefix("jiosaavn:"),
                artist = song?.artist.orEmpty(),
                album = song?.album.orEmpty(),
                isOnlineOrigin = true,
                isDownloaded = downloaded,
                day = day,
                hour = h.hour,
                listenedMs = h.listenedMs.coerceAtLeast(0L),
                plays = h.plays.coerceAtLeast(0),
                completed = h.completions.coerceAtLeast(0),
                skipped = h.skips.coerceAtLeast(0),
                sessions = h.sessions.coerceAtLeast(0)
            )
        }
    }

    val totalMs = entries.sumOf { it.listenedMs }
    val offlineMs = entries.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs }
    val onlineMs = entries.filter { it.isOnlineOrigin }.sumOf { it.listenedMs }
    val localTransportMs = entries.filter { !it.isOnlineOrigin && !it.isDownloaded }.sumOf { it.listenedMs }
    val downloadedTransportMs = entries.filter { it.isDownloaded }.sumOf { it.listenedMs }
    val streamedTransportMs = entries.filter { it.isOnlineOrigin && !it.isDownloaded }.sumOf { it.listenedMs }

    val totalPlays = entries.sumOf { it.plays }
    val totalSessions = entries.sumOf { it.sessions }
    val totalCompletions = entries.sumOf { it.completed }
    val totalSkips = entries.sumOf { it.skipped }

    // Reconcile unique tracks reliably via RecordingIdentity (or track key when unavailable)
    val trackGroups = entries.groupBy { entry ->
        val song = entry.song
        if (song != null) {
            val id = song.recordingIdentity(song.recordingId)
            val recId = id.recordingId
            if (recId != null) "isrc:$recId"
            else if (id.title.isNotEmpty() && id.artists.isNotEmpty() && id.durationMs > 0L) {
                "rec:${id.title}|${id.artists.sorted().joinToString(",")}|${id.durationMs / 3_000L}"
            } else entry.key
        } else entry.key
    }

    val firstTimeTracks = trackGroups.count { (_, rows) -> rows.sumOf { it.plays } == 1 }
    val repeatedTracks = trackGroups.count { (_, rows) -> rows.sumOf { it.plays } >= 2 }
    val discoveryRate = if (trackGroups.isNotEmpty()) {
        firstTimeTracks.toFloat() / trackGroups.size.toFloat()
    } else null

    val artistSet = HashSet<String>()
    val albumSet = HashSet<String>()
    val genresMap = HashMap<String, Long>()
    val languagesMap = HashMap<String, Long>()
    val heatmap = Array(7) { IntArray(24) }
    val activeDays = HashSet<LocalDate>()

    for (entry in entries) {
        if (entry.listenedMs > 0L) activeDays += entry.day
        if (entry.hour in 0..23) {
            val dow = (entry.day.dayOfWeek.value % 7) // Sun=0 .. Sat=6
            heatmap[dow][entry.hour]++
        }
        val parsedArtists = if (entry.artist.isNotBlank()) {
            ArtistCreditParser.parse(entry.artist, entry.title).map { it.name }.filter { catalogText(it).isNotEmpty() }
        } else emptyList()
        parsedArtists.forEach { artistSet += catalogText(it) }

        val albumKey = catalogText(entry.album)
        if (albumKey.isNotEmpty() && !albumKey.equals("unknown album", true)) {
            albumSet += albumKey
        }
        val genre = entry.song?.genre?.takeIf {
            it.isNotBlank() && !it.equals("Unknown", true) && !it.equals("Downloaded", true)
        }
        if (genre != null) genresMap[genre] = (genresMap[genre] ?: 0L) + entry.listenedMs
        val lang = entry.song?.catalogueLanguage?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }
        if (lang != null) {
            val label = lang.replaceFirstChar { it.titlecase(Locale.ROOT) }
            languagesMap[label] = (languagesMap[label] ?: 0L) + entry.listenedMs
        }
    }

    val streaks = listeningStreaks(activeDays, today)

    val topTracks = trackGroups.entries.map { (id, rows) ->
        val sample = rows.first()
        UnifiedRankedItem(
            key = id,
            title = sample.title.ifBlank { "Unknown Track" },
            subtitle = sample.artist.ifBlank { "Unknown Artist" },
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            isOnline = rows.any { it.isOnlineOrigin }
        )
    }.sortedWith(compareByDescending<UnifiedRankedItem> { it.listenedMs }.thenBy { it.title }).take(rankLimit)

    val artistGroups = HashMap<String, MutableList<AggEntry>>()
    val artistDisplay = HashMap<String, String>()
    for (entry in entries) {
        val names = ArtistCreditParser.parse(entry.artist, entry.title).map { it.name }
            .filter { catalogText(it).isNotEmpty() }
        for (name in names) {
            val key = catalogText(name)
            artistDisplay.putIfAbsent(key, name)
            artistGroups.getOrPut(key) { ArrayList() }.add(entry)
        }
    }
    val topArtists = artistGroups.entries.map { (key, rows) ->
        UnifiedRankedItem(
            key = key,
            title = artistDisplay[key] ?: key,
            subtitle = "${rows.map { it.key }.distinct().size} tracks",
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            isOnline = rows.any { it.isOnlineOrigin }
        )
    }.sortedWith(compareByDescending<UnifiedRankedItem> { it.listenedMs }.thenBy { it.title }).take(rankLimit)

    val albumGroups = entries.filter { catalogText(it.album).isNotEmpty() && !it.album.equals("Unknown Album", true) }
        .groupBy { catalogText(it.album) }
    val topAlbums = albumGroups.entries.map { (key, rows) ->
        val first = rows.first()
        UnifiedRankedItem(
            key = key,
            title = first.album,
            subtitle = first.artist.ifBlank { "Unknown Artist" },
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            isOnline = rows.any { it.isOnlineOrigin }
        )
    }.sortedWith(compareByDescending<UnifiedRankedItem> { it.listenedMs }.thenBy { it.title }).take(rankLimit)

    val dailyTrend = entries.groupBy { it.day }.entries
        .sortedBy { it.key }
        .map { (day, rows) ->
            UnifiedDayStat(
                day = day,
                offlineMs = rows.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs },
                onlineMs = rows.filter { it.isOnlineOrigin }.sumOf { it.listenedMs }
            )
        }

    // Resonance recommendation metrics (only if observable in resonance_events)
    val filteredResonance = resonanceEvents.filter { ev ->
        val day = Instant.ofEpochMilli(ev.timestampMs).atZone(zone).toLocalDate()
        val sourceMatch = when (filter) {
            InsightsSourceFilter.OFFLINE -> ev.source == "OFFLINE"
            InsightsSourceFilter.ONLINE -> ev.source == "ONLINE"
            InsightsSourceFilter.BOTH -> true
        }
        val song = songsByKey[ev.songKey]
        sourceMatch && ev.impression && !day.isBefore(startDay) && !day.isAfter(today) &&
            selection.matches(song, song?.title.orEmpty(), song?.artist.orEmpty(), song?.album.orEmpty())
    }.distinctBy { it.dedupeKey }

    val recImpressions = filteredResonance.size
    val recCompletions = filteredResonance.count { it.outcome == "COMPLETED" || it.completionRatio >= 0.80f }
    val recSkips = filteredResonance.count { it.outcome == "EARLY_SKIP" || it.outcome == "SKIP" }
    val recAccepted = filteredResonance.count { it.activePlaybackMs >= 15_000L || it.favourite || it.playlistAdd }
    val recDiscoveries = filteredResonance.filter { it.activePlaybackMs >= 15_000L }.map { it.songKey }.distinct().size
    val recAcceptanceRate = if (recImpressions > 0) recAccepted.toFloat() / recImpressions.toFloat() else null

    val completionRate = if (totalSessions > 0) totalCompletions.toFloat() / totalSessions.toFloat() else null
    val skipRate = if (totalSessions > 0) totalSkips.toFloat() / totalSessions.toFloat() else null

    val minutes = totalMs / 60_000L
    val summaryBullets = buildList {
        if (totalMs > 0L) {
            add("Listened for ${minutes}m across ${trackGroups.size} unique tracks and ${artistSet.size} artists (${filter.label}).")
        }
        topArtists.firstOrNull()?.let { add("Top artist: ${it.title} (${it.listenedMs / 60_000L}m).") }
        if (streaks.current > 0) add("Current streak: ${streaks.current} day(s); longest: ${streaks.longest} day(s).")
        if (recImpressions > 0 && recAcceptanceRate != null) {
            add("Resonance acceptance: ${(recAcceptanceRate * 100).toInt()}% across $recImpressions impressions.")
        }
    }

    val recap = buildString {
        append("LAYA ${if (customStartDay != null) "Custom range" else range.label} Recap (${filter.label}): ")
        if (totalMs == 0L) {
            append("No recorded listening yet.")
        } else {
            append("${minutes} min • $totalPlays plays • ${trackGroups.size} tracks • ${artistSet.size} artists")
            topTracks.firstOrNull()?.let { append(" • Top track: ${it.title}") }
            topArtists.firstOrNull()?.let { append(" • Top artist: ${it.title}") }
        }
    }

    return UnifiedInsightsReport(
        filter = filter,
        range = range,
        startDay = startDay,
        endDay = today,
        totalListeningMs = totalMs,
        offlineListeningMs = offlineMs,
        onlineListeningMs = onlineMs,
        totalPlays = totalPlays,
        uniqueTracks = trackGroups.size,
        uniqueArtists = artistSet.size,
        uniqueAlbums = albumSet.size,
        completionRate = completionRate,
        skipRate = skipRate,
        discoveryRate = discoveryRate,
        firstTimeTracks = firstTimeTracks,
        repeatedTracks = repeatedTracks,
        currentStreakDays = streaks.current,
        longestStreakDays = streaks.longest,
        transportSplit = UnifiedTransportSplit(localTransportMs, streamedTransportMs, downloadedTransportMs),
        topTracks = topTracks,
        topArtists = topArtists,
        topAlbums = topAlbums,
        knownGenres = genresMap,
        knownLanguages = languagesMap,
        dailyTrend = dailyTrend,
        heatmap = heatmap,
        recommendationSummary = UnifiedRecommendationSummary(
            impressions = recImpressions,
            acceptedPlays = recAccepted,
            completions = recCompletions,
            skips = recSkips,
            newDiscoveries = recDiscoveries,
            acceptanceRate = recAcceptanceRate
        ),
        summaryBullets = summaryBullets,
        shareableRecap = recap
    )
}
