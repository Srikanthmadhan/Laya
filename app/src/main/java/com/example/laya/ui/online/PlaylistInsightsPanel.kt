package com.example.laya.ui.online

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.example.laya.ui.common.ArtworkImage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.laya.data.repository.OnlineListening
import com.example.laya.domain.model.Song
import com.example.laya.playlistmigration.*
import com.example.laya.ui.common.PlaylistExportMenu
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistInsightsPanel(
    id: String,
    name: String,
    songs: List<Song>,
    listening: List<OnlineListening>,
    onClose: () -> Unit,
    onPlay: (List<Song>, String) -> Unit,
    model: PlaylistMigrationViewModel,
    artwork: String? = null,
    onReview: ((String) -> Unit)? = null
) {
    val history by model.history.collectAsStateWithLifecycle()
    val imported = history.firstOrNull { it.playlistId == id && it.createdPlaylist && it.phase != ImportPhase.SUPERSEDED }
    val stats by produceState<PlaylistStatistics?>(null, imported, songs) {
        value = withContext(Dispatchers.Default) {
            val entries = imported?.let { model.imports.entries(it) }.orEmpty()
            val sourceByKey = mutableMapOf<String, ArrayDeque<ImportTrack>>()
            val unresolved = mutableListOf<Pair<Int, ImportTrack>>()
            entries.forEachIndexed { index, item ->
                val key = item.result?.selected?.toSong()?.stableSongKey
                if (key == null) unresolved += index to item.source
                else sourceByKey.getOrPut(key, ::ArrayDeque).addLast(item.source)
            }
            val currentTracks = songs.mapIndexed { index, song ->
                val source = sourceByKey[song.stableSongKey]?.removeFirstOrNull()
                if (source == null) song.insightTrack(index) else InsightTrack(source, song)
            }.toMutableList()
            for ((position, source) in unresolved) {
                currentTracks.add(position.coerceAtMost(currentTracks.size), InsightTrack(source, null))
            }
            PlaylistStatistics(currentTracks)
        }
    }
    var days by remember { mutableIntStateOf(30) }
    val activity by produceState<PlaylistListening?>(null, days, listening, songs) {
        value = withContext(Dispatchers.Default) {
            PlaylistListening(listening, songs.map(Song::stableSongKey).toSet(),
                if (days == 0) null else LocalDate.now().minusDays(days - 1L))
        }
    }
    var filter by remember { mutableStateOf<Pair<String, String>?>(null) }

    var section by rememberSaveable(id) { mutableStateOf("Overview") }
    var allAlbums by rememberSaveable(id) { mutableStateOf(false) }
    var artistDetails by rememberSaveable(id) { mutableStateOf(false) }
    var moreMetrics by rememberSaveable(id) { mutableStateOf(false) }
    val tabs = if (imported == null) listOf("Overview", "Music", "Listening")
        else listOf("Overview", "Music", "Listening", "Import")
    BackHandler { if (filter != null) filter = null else onClose() }
    val current = stats
    val activeFilter = filter
    Surface(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1040.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (filter != null) filter = null else onClose() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                Text(activeFilter?.second ?: "Playlist insights", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (current != null && activeFilter == null) PlaylistExportMenu(name, current.tracks)
            }
            if (activeFilter == null) {
                PrimaryTabRow(selectedTabIndex = tabs.indexOf(section).coerceAtLeast(0)) {
                    tabs.forEach { label -> Tab(section == label, { section = label }, text = { Text(label) }) }
                }
            }
            if (current == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (activeFilter != null) {
                val (kind, selected) = activeFilter
                val target = PlaylistMatchingEngine.normalize(selected)
                val filtered by produceState(emptyList(), current, kind, target) {
                    value = withContext(Dispatchers.Default) {
                        current.tracks.filter { entry ->
                            val values = when (kind) {
                                "Artist" -> entry.artists
                                "Album" -> listOfNotNull(entry.album)
                                "Genre" -> listOf(entry.genre)
                                "Language" -> listOf(entry.language)
                                else -> listOfNotNull(entry.year?.let { "${it / 10 * 10}s" })
                            }
                            values.any { PlaylistMatchingEngine.normalize(it) == target }
                        }
                    }
                }
                val playable = filtered.mapNotNull(InsightTrack::song).filter(Song::isAvailable)
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${filtered.size} entries", Modifier.weight(1f))
                    FilledTonalButton(enabled = playable.isNotEmpty(), onClick = { onPlay(playable, selected) }) {
                        Icon(Icons.Default.PlayArrow, null)
                        Text("Play selection")
                    }
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 150.dp)) {
                    items(filtered) { entry ->
                        ListItem(headlineContent = { Text(entry.source.title) },
                            supportingContent = { Text(entry.artists.joinToString() + if (entry.song == null) " · Unmatched" else "") },
                            leadingContent = { ArtworkImage(entry.song?.artworkUri, size = 44.dp) })
                    }
                }
            } else key(section) {
                LazyColumn(Modifier.testTag("playlist-insights"),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 150.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    when (section) {
                        "Music" -> {
                            if (current.artistWeight.isNotEmpty()) item {
                                ArtistDistribution(current, artistDetails, { artistDetails = !artistDetails }) {
                                    filter = "Artist" to it
                                }
                            }
                            if (current.albums.isNotEmpty()) item {
                                AlbumRanking(current, allAlbums, { allAlbums = !allAlbums }) { filter = "Album" to it }
                            }
                            if (current.durations.isNotEmpty()) item { DurationOverview(current) }
                            if (current.decades.isNotEmpty()) item {
                                InsightSection("Release decades") {
                                    Histogram(current.decades.sortedBy { it.first }, select = { filter = "Decade" to it })
                                    Distribution("Release years", current.yearCounts.sortedBy { it.first })
                                }
                            }
                            item {
                                val genres = current.genres.filterNot { it.first == "Unknown" }
                                val languages = current.languages.filterNot { it.first == "Unknown" }
                                if (genres.isNotEmpty()) Distribution("Genres", current.genres) { filter = "Genre" to it }
                                if (languages.isNotEmpty()) Distribution("Languages", current.languages) { filter = "Language" to it }
                                if (current.explicit.any { it.first != "Unknown" }) Distribution("Explicit content", current.explicit)
                                if (current.albumArtists.isNotEmpty()) Distribution("Album artists", current.albumArtists)
                                if (current.monthCounts.isNotEmpty()) Distribution("Playlist additions", current.monthCounts.sortedBy { it.first })
                                if (current.popularityBuckets.isNotEmpty()) Distribution("Source popularity", current.popularityBuckets)
                            }
                        }
                        "Listening" -> item {
                            InsightSection("Listening activity") {
                                Text("Listening to these tracks across Laya", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(7, 30, 90, 0).forEach { period ->
                                        FilterChip(days == period, { days = period },
                                            label = { Text(if (period == 0) "All time" else "$period days") })
                                    }
                                }
                                activity?.let { details ->
                                    MetricGrid(listOf("Time listened" to time(details.duration), "Plays" to details.plays.toString(),
                                        "Unplayed" to (details.keys.size - details.played.size).toString()))
                                    if (details.keys.isNotEmpty()) {
                                        ShareBar(details.played.size.toFloat() / details.keys.size)
                                        Text("${details.played.size} of ${details.keys.size} recordings played")
                                    }
                                    details.completionRate?.let { Text("${percent(it)} completed · ${percent(details.skipRate ?: 0.0)} skipped") }
                                    details.lastPlayed?.let { Text("Last played $it") }
                                    val byKey = songs.associateBy(Song::stableSongKey)
                                    if (details.top.isNotEmpty()) Text("Most played", style = MaterialTheme.typography.titleMedium)
                                    details.top.take(7).forEach { (id, plays) ->
                                        byKey[id]?.let { song -> InsightArtworkRow(song.title, "$plays plays", song.artworkUri) }
                                    }
                                    val trend = if (days == 7) details.daily.entries.take(7).reversed().map { it.key.substring(5) to it.value }
                                        else details.weekly.entries.take(8).reversed().map { it.key.toString().substring(5) to it.value }
                                    if (trend.isNotEmpty()) {
                                        Text(if (days == 7) "Minutes by day" else "Minutes by week")
                                        Histogram(trend,
                                            valueLabel = { String.format(Locale.getDefault(), "%.1f", it.toDouble() / 60_000.0) })
                                    } else Text("No listening in this period", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        "Import" -> imported?.let { job ->
                            item { ImportCoverage(job, songs.count(Song::isAvailable), current.duplicates, onReview) }
                        }
                        else -> {
                            item {
                                val playable = songs.count(Song::isAvailable)
                                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        PlaylistMosaic(artwork, songs.take(8), 96.dp)
                                        Column {
                                            Text(name, style = MaterialTheme.typography.headlineSmall,
                                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            Text("${current.tracks.size} entries · $playable playable",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (current.durations.isNotEmpty()) Text(time(current.totalDuration),
                                                style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                            item {
                                MetricGrid(listOf("Track entries" to current.tracks.size.toString(),
                                    "Unique recordings" to current.unique.toString(),
                                    "Known duration" to if (current.durations.isEmpty()) "—" else time(current.totalDuration)))
                                TextButton(onClick = { moreMetrics = !moreMetrics },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                                    Text(if (moreMetrics) "Fewer details" else "More details")
                                }
                                if (moreMetrics) MetricGrid(listOf("Artists" to current.artistWeight.size.toString(),
                                    "Albums" to current.albums.size.toString(), "Duplicates" to current.duplicates.toString()))
                            }
                            if (current.artistWeight.isNotEmpty() || current.albums.isNotEmpty()) item {
                                InsightSection("Music highlights") {
                                    current.artistWeight.firstOrNull()?.let { (artist, _) ->
                                        val cover = current.tracks.firstOrNull { artist in it.artists && it.song?.artworkUri != null }
                                        InsightArtworkRow(artist, "Top credited artist", cover?.song?.artworkUri) { section = "Music" }
                                    }
                                    current.albums.firstOrNull()?.let { (album, count) ->
                                        val cover = current.tracks.firstOrNull { it.album == album && it.song?.artworkUri != null }
                                        InsightArtworkRow(album, "$count tracks · Top album", cover?.song?.artworkUri) { filter = "Album" to album }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun InsightSection(title: String, body: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        body()
    }
}

@Composable
private fun MetricGrid(values: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { (label, value) ->
            Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 14.dp)) {
                    Text(value, style = MaterialTheme.typography.titleLarge)
                    Text(label, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun InsightArtworkRow(title: String, detail: String, image: String?, onClick: (() -> Unit)? = null) {
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtworkImage(image, size = 44.dp, shape = RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (onClick == null) content()
    else Surface(onClick = onClick, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow, content = content)
}

@Composable
private fun ArtistDistribution(stats: PlaylistStatistics, details: Boolean, onDetails: () -> Unit, select: (String) -> Unit) {
    val artists = stats.artistWeight
    val total = artists.sumOf { it.second }
    val swatches = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface,
        MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outlineVariant)
    val remainder = artists.drop(4).sumOf { it.second }
    val slices = artists.take(4).map { it.second } + listOf(remainder).filter { it > 0 }
    val art = remember(stats.tracks) {
        buildMap {
            stats.tracks.forEach { track ->
                val image = track.song?.artworkUri ?: return@forEach
                track.artists.forEach { putIfAbsent(PlaylistMatchingEngine.normalize(it), image) }
            }
        }
    }
    InsightSection("Artist mix") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                val share = coveragePercent(artists.first().second, total)
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Top artist share $share" }) {
                    val stroke = 11.dp.toPx()
                    var start = -90f
                    slices.forEachIndexed { index, weight ->
                        val angle = (weight / total * 360).toFloat()
                        drawArc(swatches[index], start, angle, false, Offset(stroke / 2, stroke / 2),
                            Size(size.width - stroke, size.height - stroke),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                        start += angle
                    }
                }
                Text(share, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Text(artists.first().first, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Text("Top artist share", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
                Text("Artist diversity ${percent(stats.normalizedDiversity)}", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onDetails) { Icon(Icons.Default.Info, "About artist distribution") }
        }
        artists.take(8).forEachIndexed { index, (artist, count) ->
            InsightArtworkRow("${index + 1}. $artist", "${decimal(count)} weighted recordings · ${coveragePercent(count, total)}",
                art[PlaylistMatchingEngine.normalize(artist)]) { select(artist) }
        }
        if (details) {
            Text("Each unique recording contributes one count, divided equally among its credited artists.")
            Text("Artist concentration ${percent(stats.topArtistConcentration)} · Top five ${percent(stats.topFiveConcentration)}")
            Text("Shannon entropy ${decimal(stats.entropy)} · Album diversity ${percent(stats.albumDiversity)} · Repetition ${percent(stats.repetition)}")
        }
    }
}

@Composable
private fun AlbumRanking(stats: PlaylistStatistics, expanded: Boolean, onExpand: () -> Unit, select: (String) -> Unit) {
    val denominator = stats.albums.sumOf { it.second }
    val cover = remember(stats.tracks) {
        buildMap {
            stats.tracks.forEach { track ->
                val album = track.album ?: return@forEach
                val artwork = track.song?.artworkUri ?: return@forEach
                putIfAbsent(PlaylistMatchingEngine.normalize(album), artwork)
            }
        }
    }
    InsightSection("Top albums") {
        if (expanded) {
            stats.albums.forEach { (album, count) ->
                InsightArtworkRow(album, "$count tracks · ${coveragePercent(count, denominator)} of album-tagged entries",
                    cover[PlaylistMatchingEngine.normalize(album)]) { select(album) }
            }
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(stats.albums.take(8)) { (album, count) ->
                Surface(onClick = { select(album) }, modifier = Modifier.width(124.dp),
                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ArtworkImage(cover[PlaylistMatchingEngine.normalize(album)], size = 108.dp)
                        Text(album, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text("$count tracks · ${coveragePercent(count, denominator)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (stats.albums.size > 1) TextButton(onClick = onExpand,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
            Text(if (expanded) "Show album covers" else "See album ranking")
        }
    }
}

@Composable
private fun DurationOverview(stats: PlaylistStatistics) {
    val buckets = listOf("Under 2 min", "2–4 min", "4–6 min", "6 min and up")
    val counts = stats.durationBuckets.toMap()
    InsightSection("Track length") {
        MetricGrid(listOf("Average" to time(stats.averageDuration?.toLong() ?: 0),
            "Median" to time(stats.medianDuration?.toLong() ?: 0), "Total known" to time(stats.totalDuration)))
        Text("${stats.durations.size} of ${stats.tracks.size} entries have a duration",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Histogram(buckets.map { it to counts.getOrDefault(it, 0) })
        stats.shortest?.let { InsightArtworkRow(it.source.title, "Shortest · ${time(it.duration ?: 0)}", it.song?.artworkUri) }
        stats.longest?.let { InsightArtworkRow(it.source.title, "Longest · ${time(it.duration ?: 0)}", it.song?.artworkUri) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Histogram(values: List<Pair<String, Number>>, valueLabel: (Number) -> String = Number::toString,
                      select: ((String) -> Unit)? = null) {
    val visible = values.takeLast(8)
    val peak = visible.maxOfOrNull { it.second.toDouble() }?.takeIf { it > 0 } ?: return
    val fill = MaterialTheme.colorScheme.onSurface
    val base = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(90.dp).semantics {
            contentDescription = visible.joinToString { "${it.first}, ${valueLabel(it.second)}" }
        }) {
            val slot = size.width / visible.size
            drawLine(base, Offset(0f, size.height - 1), Offset(size.width, size.height - 1))
            visible.forEachIndexed { index, (_, count) ->
                val h = (count.toDouble() / peak * (size.height - 3)).toFloat()
                if (h > 0) drawRoundRect(fill, Offset(slot * (index + .24f), size.height - h - 2),
                    Size(slot * .52f, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            visible.forEach { (label, count) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(valueLabel(count), style = MaterialTheme.typography.labelMedium)
                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (select != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                visible.forEach { (label, _) -> AssistChip(onClick = { select(label) }, label = { Text(label) }) }
            }
        }
    }
}

@Composable
private fun Distribution(title: String, values: List<Pair<String, Int>>, select: ((String) -> Unit)? = null) {
    val total = values.sumOf { it.second }
    if (total == 0) return
    InsightSection(title) {
        values.take(8).forEach { (label, count) ->
            val share = count.toFloat() / total
            val text = "$label · $count · ${percent(share.toDouble())}"
            if (select == null) Text(text, style = MaterialTheme.typography.bodyMedium)
            else TextButton(onClick = { select(label) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text(text) }
            ShareBar(share)
        }
    }
}

@Composable
private fun ShareBar(share: Float) {
    LinearProgressIndicator(progress = { share.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp),
        color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
}

@Composable
private fun ImportCoverage(job: ImportJob, playable: Int, duplicates: Int, onReview: ((String) -> Unit)?) {
    val coverage = if (job.total > 0) job.matched.toFloat() / job.total else 0f
    InsightSection("Import coverage") {
        Text(coveragePercent(job.matched, job.total), style = MaterialTheme.typography.displaySmall)
        ShareBar(coverage)
        Text("${job.matched} of ${job.total} source entries matched")
        MetricGrid(listOf("Original entries" to job.total.toString(), "Catalogue matches" to job.matched.toString(),
            "Playable now" to playable.toString()))
        Text("${job.review} to review · ${job.unavailable} unavailable · ${job.total - job.processed} pending")
        Text("${duplicates} duplicate entries in this view")
        val skipped = job.processed - job.matched - job.review - job.unavailable
        if (skipped > 0) Text("$skipped skipped")
        if (onReview != null && job.phase in setOf(ImportPhase.READY, ImportPhase.SAVED) &&
            job.review + job.unavailable > 0) {
            FilledTonalButton(onClick = { onReview(job.id) }) { Text("Review or retry unmatched") }
        }
    }
}

internal fun coveragePercent(count: Int, total: Int) = coveragePercent(count.toDouble(), total.toDouble())

private fun coveragePercent(count: Double, total: Double): String =
    String.format(Locale.getDefault(), "%.1f%%", if (total > 0) count / total * 100 else 0.0)

private fun decimal(value: Double) = "%.2f".format(Locale.getDefault(), value)
