package com.example.laya.ui.online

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistInsightsPanel(
    id: String,
    name: String,
    songs: List<Song>,
    listening: List<OnlineListening>,
    onClose: () -> Unit,
    onPlay: (List<Song>, String) -> Unit,
    model: PlaylistMigrationViewModel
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

    PlaylistPanel("Playlist insights", onClose) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PlaylistMosaic(null, songs.take(4), 72.dp)
            Column {
                Text(name, style = MaterialTheme.typography.headlineSmall)
                Text("${songs.size} playable tracks", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val current = stats
        if (current == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (filter != null) {
            val (kind, selected) = checkNotNull(filter)
            val target = PlaylistMatchingEngine.normalize(selected)
            val filtered by produceState(emptyList(), current, kind, target) {
                value = withContext(Dispatchers.Default) { current.tracks.filter {
                    val values = when (kind) {
                        "Artist" -> it.artists
                        "Album" -> listOfNotNull(it.album)
                        "Genre" -> listOf(it.genre)
                        "Language" -> listOf(it.language)
                        else -> listOfNotNull(it.year?.let { year -> "${year / 10 * 10}s" })
                    }
                    values.any { value -> PlaylistMatchingEngine.normalize(value) == target }
                } }
            }
            val playable = filtered.mapNotNull(InsightTrack::song)
            FlowRow {
                TextButton(onClick = { filter = null }) { Text("Back to insights") }
                TextButton(enabled = playable.isNotEmpty(), onClick = { onPlay(playable, selected) }) { Text("Play selection") }
            }
            Text("$selected · ${filtered.size} tracks")
            LazyColumn {
                items(filtered) { entry ->
                    ListItem(headlineContent = { Text(entry.source.title) },
                        supportingContent = { Text(entry.artists.joinToString() + if (entry.song == null) " · Unmatched" else "") })
                }
            }
        } else {
            PlaylistExportMenu(name, current.tracks)
            LazyColumn(Modifier.testTag("playlist-insights"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("Track entries", current.tracks.size.toString())
                        Metric("Unique recordings", current.unique.toString())
                        Metric("Duplicates", current.duplicates.toString())
                        Metric("Known duration", time(current.totalDuration))
                        Metric("Credited artists", current.artistWeight.size.toString())
                        Metric("Albums", current.albums.size.toString())
                        Metric("Album artists", current.albumArtists.size.toString())
                    }
                }
                item {
                    InsightHeading("Track duration")
                    Text("Known for ${current.durations.size} of ${current.tracks.size} tracks")
                    Text("Average ${current.averageDuration?.toLong()?.let(::time) ?: "Unknown"} · Median ${current.medianDuration?.toLong()?.let(::time) ?: "Unknown"}")
                    current.shortest?.let { Text("Shortest · ${it.source.title} · ${time(it.duration ?: 0)}") }
                    current.longest?.let { Text("Longest · ${it.source.title} · ${time(it.duration ?: 0)}") }
                    Chart(current.durationBuckets)
                }
                item {
                    InsightHeading("Top credited artists")
                    current.artistWeight.take(10).forEach { (artist, weight) ->
                        TextButton(onClick = { filter = "Artist" to artist }) { Text("$artist · ${decimal(weight)}") }
                    }
                    Text("Each unique recording contributes one count split equally between its credited artists.",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Shannon entropy ${decimal(current.entropy)} · Normalized artist diversity ${percent(current.normalizedDiversity)}")
                    Text("Top artist ${percent(current.topArtistConcentration)} · Top five artists ${percent(current.topFiveConcentration)}")
                    Text("Album diversity ${percent(current.albumDiversity)} · Repetition rate ${percent(current.repetition)}")
                    Text("Album diversity counts distinct albums as a share of entries with known albums.",
                        style = MaterialTheme.typography.bodySmall)
                }
                item {
                    InsightHeading("Top albums")
                    Chart(current.albums.take(10)) { filter = "Album" to it }
                    InsightHeading("Top album artists")
                    Chart(current.albumArtists.take(10))
                }
                item {
                    InsightHeading("Album release dates")
                    Text("${current.years.firstOrNull() ?: "Unknown"} to ${current.years.lastOrNull() ?: "Unknown"} · " +
                        "Average ${current.years.average().takeIf(Double::isFinite)?.let(::decimal) ?: "Unknown"}")
                    Chart(current.decades) { filter = "Decade" to it }
                    InsightHeading("Top release years")
                    Chart(current.yearCounts.take(10))
                }
                item {
                    InsightHeading("Playlist additions")
                    Text("${current.days.firstOrNull() ?: "Unknown"} to ${current.days.lastOrNull() ?: "Unknown"} · ${current.days.size} known")
                    current.monthCounts.firstOrNull()?.let { Text("Most active month · ${it.first} · ${it.second} tracks") }
                    Text("Days")
                    Chart(current.dayCounts.sortedByDescending { it.first }.take(10))
                    Text("Weeks")
                    Chart(current.weekCounts.sortedByDescending { it.first }.take(10))
                    Text("Months")
                    Chart(current.monthCounts.sortedByDescending { it.first }.take(10))
                    current.recent.take(5).forEach { (date, entry) -> Text("$date · ${entry.source.title}") }
                }
                item {
                    InsightHeading("Explicit content")
                    Chart(current.explicit)
                    InsightHeading("Genre")
                    Chart(current.genres) { filter = "Genre" to it }
                    InsightHeading("Language")
                    Chart(current.languages) { filter = "Language" to it }
                }
                if (current.popularity.isNotEmpty()) item {
                    InsightHeading("Source popularity snapshot")
                    Text("Known for ${current.popularity.size} of ${current.tracks.size} tracks")
                    Text("Mean ${decimal(current.popularity.average())} · Median ${decimal(current.medianPopularity ?: 0.0)}")
                    Text("Range ${current.popularity.first()}–${current.popularity.last()}")
                    current.tracks.firstOrNull { it.source.sourcePopularity == current.popularity.last() }
                        ?.let { Text("Highest · ${it.source.title}") }
                    current.tracks.firstOrNull { it.source.sourcePopularity == current.popularity.first() }
                        ?.let { Text("Lowest · ${it.source.title}") }
                    Chart(current.popularityBuckets)
                }
                item {
                    InsightHeading("Listening activity")
                    Text("General listening for tracks in this playlist. Playlist-attributed history is unavailable.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7, 30, 90, 0).forEach { period ->
                            FilterChip(days == period, { days = period }, label = { Text(if (period == 0) "All time" else "$period days") })
                        }
                    }
                    activity?.let { details ->
                        Text("${time(details.duration)} listened · ${details.plays} plays")
                        Text("Played ${details.played.size} of ${details.keys.size} recordings · ${details.keys.size - details.played.size} unplayed")
                        Text("Completion ${details.completionRate?.let(::percent) ?: "Unknown"} · Skip rate ${details.skipRate?.let(::percent) ?: "Unknown"}")
                        Text("Last played · ${details.lastPlayed ?: "Unknown"}")
                        val titles = songs.associate { it.stableSongKey to it.title }
                        details.top.take(5).forEach { Text("${titles[it.key]} · ${it.value} plays") }
                        Text("Daily listening")
                        details.daily.entries.take(7).forEach { Text("${it.key} · ${time(it.value)}") }
                        Text("Weekly listening")
                        details.weekly.entries.take(5).forEach { Text("${it.key} · ${time(it.value)}") }
                    }
                }
                if (imported != null) item {
                    InsightHeading("Import coverage")
                    Text("${imported.matched} of ${imported.total} matched · ${imported.review} pending review · ${imported.unavailable} unavailable")
                    Text("${percent(if (imported.total > 0) imported.matched.toDouble() / imported.total else 0.0)} matched")
                    Text("${time(imported.knownDuration)} known original duration · ${time(imported.matchedDuration)} matched")
                    Text("Metadata coverage · ${current.tracks.count { it.artists.isNotEmpty() }} artist · " +
                        "${current.durations.size} duration · ${current.years.size} release year · ${current.days.size} addition date")
                }
            }
        }
    }
}

@Composable
private fun InsightHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun Metric(label: String, value: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(10.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Chart(values: List<Pair<String, Int>>, select: ((String) -> Unit)? = null) {
    val max = values.maxOfOrNull { it.second }
    if (max == null) {
        Text("Unknown", style = MaterialTheme.typography.bodySmall)
    } else {
        values.forEach { (label, count) ->
            if (select == null) Text("$label · $count", style = MaterialTheme.typography.bodySmall)
            else TextButton(onClick = { select(label) }) { Text("$label · $count") }
            LinearProgressIndicator(progress = { count.toFloat() / max }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
        }
    }
}

private fun decimal(value: Double) = "%.2f".format(Locale.ROOT, value)
