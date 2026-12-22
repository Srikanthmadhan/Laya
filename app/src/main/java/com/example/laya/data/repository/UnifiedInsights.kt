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
    ALL_TIME("All time"),
    CUSTOM("Custom")
}

data class UnifiedRankedItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val listenedMs: Long,
    val plays: Int,
    val isOnline: Boolean,
    val representativeSong: Song? = null
)

data class UnifiedTransportSplit(
    val localMs: Long,
    val streamedMs: Long,
    val downloadedMs: Long,
    val unknownMs: Long = 0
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
    val onlineMs: Long,
    val plays: Int = 0
) {
    val totalMs: Long get() = offlineMs + onlineMs
}

data class UnifiedCalendarDay(
    val day: LocalDate,
    val listenedMs: Long,
    val plays: Int,
    val artworkUri: String?,
    val tracks: List<UnifiedRankedItem>,
    val artists: List<UnifiedRankedItem>,
    val albums: List<UnifiedRankedItem>
)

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
    val shareableRecap: String,
    val hourlyListeningMs: List<Long> = emptyList(),
    val calendarDays: Map<LocalDate, UnifiedCalendarDay> = emptyMap(),
    val newTracks: List<UnifiedRankedItem> = emptyList(),
    val replayedTracks: List<UnifiedRankedItem> = emptyList(),
    val newArtists: List<UnifiedRankedItem> = emptyList(),
    val rediscoveredTracks: List<UnifiedRankedItem> = emptyList()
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
    downloadedTrackKeys: Set<String> = emptySet(),
    includeCalendar: Boolean = false
): UnifiedInsightsReport {
    val dedupedOffline = offlineEvents.distinctBy { if (it.id > 0) it.id else it }.filter { it.listenedMs > 0L }

    val startDay = customStartDay ?: when (range) {
        UnifiedInsightsRange.TODAY -> today
        UnifiedInsightsRange.WEEK -> today.minusDays(6)
        UnifiedInsightsRange.MONTH -> today.minusMonths(1).plusDays(1)
        UnifiedInsightsRange.YEAR -> today.minusYears(1).plusDays(1)
        UnifiedInsightsRange.ALL_TIME, UnifiedInsightsRange.CUSTOM -> {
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

    val legacyByDayTrack = legacyRows.groupBy { it.day to it.trackKey }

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
        val sessions: Int,
        val measuredStreamedMs: Long = 0,
        val measuredDownloadedMs: Long = 0,
        val hourlyRecord: Boolean = false
    )

    val entries = ArrayList<AggEntry>()

    // 1) Process PlayEventEntity (local + downloaded online tracks)
    for (ev in dedupedOffline) {
        val local = Instant.ofEpochMilli(ev.startTimeMs).atZone(zone)
        val day = local.toLocalDate()
        val song = songsByKey[ev.songKey]
        val downloaded = song?.isOnlineDownload() == true || ev.songKey in downloadedTrackKeys
        val originOnline = ev.isOnline || downloaded
        // Avoid double counting legacy online PlayEvents already represented in onlineHours
        if (ev.isOnline && !downloaded && (onlineHoursByDayTrack[day.toString() to ev.songKey]?.any { it.listenedMs > 0 || it.plays > 0 } == true ||
                legacyByDayTrack[day.toString() to ev.songKey]?.any { it.listenedMs > 0 || it.plays > 0 } == true)) continue
        val include = when (filter) {
            InsightsSourceFilter.OFFLINE -> !originOnline
            InsightsSourceFilter.ONLINE -> originOnline
            InsightsSourceFilter.BOTH -> true
        }
        if (!include || !selection.matches(song, song?.title ?: ev.songTitle, song?.artist ?: ev.artist, song?.album.orEmpty())) continue
        for (slice in ev.listeningSlices(zone)) {
            if (slice.day !in startDay..today) continue
            entries += AggEntry(
                key = ev.songKey,
                song = song,
                title = song?.title ?: ev.songTitle,
                artist = song?.artist ?: ev.artist,
                album = song?.album.orEmpty(),
                isOnlineOrigin = originOnline,
                isDownloaded = downloaded,
                day = slice.day,
                hour = slice.hour,
                listenedMs = slice.listenedMs,
                plays = slice.plays,
                completed = slice.completions,
                skipped = slice.skips,
                sessions = slice.sessions
            )
        }
    }

    // 2) Process OnlineHour + legacy OnlineListening (always ONLINE origin, without double-counting)
    if (filter != InsightsSourceFilter.OFFLINE) {
        val onlineRows = onlineHours + legacyRows.filterNot { legacy ->
            onlineHoursByDayTrack[legacy.day to legacy.trackKey]?.any { it.listenedMs > 0L || it.plays > 0 } == true
        }
        for (h in onlineRows) {
            val day = runCatching { LocalDate.parse(h.day) }.getOrNull() ?: continue
            if (day.isBefore(startDay) || day.isAfter(today)) continue
            if (h.listenedMs <= 0L && h.plays <= 0 && h.sessions <= 0) continue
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
                sessions = h.sessions.coerceAtLeast(0),
                measuredStreamedMs = h.streamedMs.coerceIn(0, h.listenedMs.coerceAtLeast(0)),
                measuredDownloadedMs = h.downloadedMs.coerceIn(0, h.listenedMs.coerceAtLeast(0) - h.streamedMs.coerceIn(0, h.listenedMs.coerceAtLeast(0))),
                hourlyRecord = true
            )
        }
    }

    val totalMs = entries.sumOf { it.listenedMs }
    val offlineMs = entries.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs }
    val onlineMs = entries.filter { it.isOnlineOrigin }.sumOf { it.listenedMs }
    val localTransportMs = entries.filter { !it.isOnlineOrigin && !it.isDownloaded }.sumOf { it.listenedMs }
    val downloadedTransportMs = entries.sumOf { if (it.hourlyRecord) it.measuredDownloadedMs else if (it.isDownloaded) it.listenedMs else 0L }
    val streamedTransportMs = entries.sumOf { if (it.hourlyRecord) it.measuredStreamedMs else if (it.isOnlineOrigin && !it.isDownloaded) it.listenedMs else 0L }
    val unknownTransportMs = totalMs - localTransportMs - downloadedTransportMs - streamedTransportMs

    val totalPlays = entries.sumOf { it.plays }
    val totalSessions = entries.sumOf { it.sessions }
    val totalCompletions = entries.sumOf { it.completed }
    val totalSkips = entries.sumOf { it.skipped }

    // Reconcile recording groups using available identity metadata.
    val identities = HashMap<String, String>()
    fun canonicalKey(key: String): String = identities.getOrPut(key) {
        val id = songsByKey[key]?.let { it.recordingIdentity(it.recordingId) }
        when {
            id?.recordingId != null -> "isrc:${id.recordingId}"
            id != null && id.title.isNotEmpty() && id.artists.isNotEmpty() && id.durationMs > 0L ->
                "rec:${id.title}|${id.artists.sorted().joinToString(",")}|${id.durationMs / 3_000L}"
            else -> key
        }
    }
    val trackGroups = entries.filter { it.listenedMs > 0 || it.plays > 0 }.groupBy { canonicalKey(it.key) }
    val firstPlayed = HashMap<String, LocalDate>()
    val lastBeforeRange = HashMap<String, LocalDate>()
    val firstArtistDays = HashMap<String, LocalDate>()
    fun registerFirst(key: String, day: LocalDate) {
        if (day > today) return
        val canonical = canonicalKey(key)
        firstPlayed.merge(canonical, day) { first, second -> minOf(first, second) }
        if (day < startDay) lastBeforeRange.merge(canonical, day) { first, second -> maxOf(first, second) }
        val song = songsByKey[key] ?: return
        ArtistCreditParser.parse(song.artist, song.title).forEach { credit ->
            val artistKey = catalogText(credit.name)
            if (artistKey.isNotBlank() && artistKey != "unknown artist") {
                firstArtistDays.merge(artistKey, day) { first, second -> minOf(first, second) }
            }
        }
    }
    for (event in dedupedOffline) {
        val song = songsByKey[event.songKey]
        val online = event.isOnline || song?.isOnlineDownload() == true || event.songKey in downloadedTrackKeys
        if ((filter != InsightsSourceFilter.ONLINE || online) && (filter != InsightsSourceFilter.OFFLINE || !online) &&
            event.listenedMs >= qualifiedPlayThreshold(event.durationMs)) {
            event.listeningSlices(zone).firstOrNull { it.plays > 0 }?.let { registerFirst(event.songKey, it.day) }
        }
    }
    if (filter != InsightsSourceFilter.OFFLINE) {
        (onlineHours + legacyRows).filter { it.plays > 0 }.forEach { row ->
            runCatching { LocalDate.parse(row.day) }.getOrNull()?.let { registerFirst(row.trackKey, it) }
        }
    }
    val newKeys = trackGroups.filter { (key, rows) -> rows.sumOf { it.plays } > 0 && firstPlayed[key]?.let { it >= startDay } == true }.keys
    val rediscoveredKeys = trackGroups.filter { (key, rows) ->
        val previous = lastBeforeRange[key] ?: return@filter false
        val first = rows.filter { it.plays > 0 }.minOfOrNull { it.day } ?: return@filter false
        ChronoUnit.DAYS.between(previous, first) >= 30
    }.keys
    val repeatedKeys = trackGroups.filter { (_, rows) -> rows.sumOf { it.plays } >= 2 }.keys
    val firstTimeTracks = newKeys.size
    val repeatedTracks = repeatedKeys.size
    val discoveryRate = if (trackGroups.isNotEmpty()) firstTimeTracks.toFloat() / trackGroups.size else null

    val artistSet = HashSet<String>()
    val albumSet = HashSet<String>()
    val genresMap = HashMap<String, Long>()
    val languagesMap = HashMap<String, Long>()
    val heatmap = Array(7) { IntArray(24) }
    val hourlyListening = LongArray(24)
    val activeDays = HashSet<LocalDate>()

    for (entry in entries) {
        if (entry.listenedMs <= 0L && entry.plays <= 0) continue
        if (entry.listenedMs > 0L) activeDays += entry.day
        if (entry.hour in 0..23) {
            val dow = (entry.day.dayOfWeek.value % 7) // Sun=0 .. Sat=6
            heatmap[dow][entry.hour] += (entry.listenedMs / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            hourlyListening[entry.hour] += entry.listenedMs
        }
        val parsedArtists = if (entry.artist.isNotBlank() && !entry.artist.equals("Unknown artist", true)) {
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

    val rankedTracks = trackGroups.entries.map { (id, rows) ->
        val sample = rows.first()
        UnifiedRankedItem(
            key = id,
            title = sample.title.ifBlank { "Unknown Track" },
            subtitle = sample.artist.ifBlank { "Unknown Artist" },
            artworkUri = rows.firstNotNullOfOrNull { it.song?.artworkUri },
            listenedMs = rows.sumOf { it.listenedMs },
            plays = rows.sumOf { it.plays },
            isOnline = rows.any { it.isOnlineOrigin },
            representativeSong = rows.firstNotNullOfOrNull { it.song }
        )
    }.sortedWith(compareByDescending<UnifiedRankedItem> { it.listenedMs }.thenBy { it.title })
    val topTracks = rankedTracks.take(rankLimit)

    val artistGroups = HashMap<String, MutableList<AggEntry>>()
    val artistDisplay = HashMap<String, String>()
    for (entry in entries) {
        if (entry.listenedMs <= 0 && entry.plays <= 0 || entry.artist.equals("Unknown artist", true)) continue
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
            isOnline = rows.any { it.isOnlineOrigin },
            representativeSong = rows.firstNotNullOfOrNull { it.song }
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
            isOnline = rows.any { it.isOnlineOrigin },
            representativeSong = rows.firstNotNullOfOrNull { it.song }
        )
    }.sortedWith(compareByDescending<UnifiedRankedItem> { it.listenedMs }.thenBy { it.title }).take(rankLimit)

    val dailyTrend = entries.groupBy { it.day }.entries
        .sortedBy { it.key }
        .map { (day, rows) ->
            UnifiedDayStat(
                day = day,
                offlineMs = rows.filter { !it.isOnlineOrigin }.sumOf { it.listenedMs },
                onlineMs = rows.filter { it.isOnlineOrigin }.sumOf { it.listenedMs },
                plays = rows.sumOf { it.plays }
            )
        }

    val calendarDays = if (includeCalendar) entries.groupBy { it.day }.mapValues { (day, rows) ->
        fun rank(groups: Map<String, List<AggEntry>>, title: (String, AggEntry) -> String): List<UnifiedRankedItem> =
            groups.map { (key, group) ->
                val first = group.first()
                UnifiedRankedItem(key, title(key, first), first.artist, group.firstNotNullOfOrNull { it.song?.artworkUri },
                    group.sumOf { it.listenedMs }, group.sumOf { it.plays }, group.any { it.isOnlineOrigin })
            }.sortedByDescending { it.listenedMs }
        val tracks = rank(rows.groupBy { canonicalKey(it.key) }) { _, first -> first.title }
        val albums = rank(rows.filter { catalogText(it.album).isNotEmpty() }.groupBy { catalogText(it.album) }) { _, first -> first.album }
        val names = rows.flatMap { row -> ArtistCreditParser.parse(row.artist, row.title).map { it.name to row } }
            .filter { catalogText(it.first).isNotEmpty() }
        val artistLabels = names.associate { catalogText(it.first) to it.first }
        val artists = rank(names.groupBy({ catalogText(it.first) }, { it.second })) { key, _ -> artistLabels[key].orEmpty() }
        UnifiedCalendarDay(day, rows.sumOf { it.listenedMs }, rows.sumOf { it.plays },
            albums.firstNotNullOfOrNull { it.artworkUri } ?: tracks.firstNotNullOfOrNull { it.artworkUri }, tracks, artists, albums)
    } else emptyMap()

    // Resonance recommendation metrics (only if observable in resonance_events)
    val filteredResonance = resonanceEvents.filter { ev ->
        val day = Instant.ofEpochMilli(ev.timestampMs).atZone(zone).toLocalDate()
        val sourceMatch = when (filter) {
            InsightsSourceFilter.OFFLINE -> ev.source == "OFFLINE"
            InsightsSourceFilter.ONLINE -> ev.source == "ONLINE"
            InsightsSourceFilter.BOTH -> true
        }
        val song = songsByKey[ev.songKey]
        sourceMatch && ev.impression && ev.outcome != "EXPLICIT_FEEDBACK" && !day.isBefore(startDay) && !day.isAfter(today) &&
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
        transportSplit = UnifiedTransportSplit(localTransportMs, streamedTransportMs, downloadedTransportMs, unknownTransportMs),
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
        shareableRecap = recap,
        hourlyListeningMs = hourlyListening.toList(),
        calendarDays = calendarDays,
        newTracks = rankedTracks.filter { it.key in newKeys }.take(10),
        replayedTracks = rankedTracks.filter { it.key in repeatedKeys }.take(10),
        newArtists = topArtists.filter { firstArtistDays[it.key]?.let { day -> day >= startDay } == true },
        rediscoveredTracks = rankedTracks.filter { it.key in rediscoveredKeys }.take(10)
    )
}
