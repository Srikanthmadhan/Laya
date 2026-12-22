package com.example.laya.ui.online

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.domain.model.Song
import com.example.laya.playlistmigration.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@HiltViewModel
internal class PlaylistMigrationViewModel @Inject constructor(internal val imports: PlaylistImports) : ViewModel() {
    val history = imports.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val message = MutableStateFlow<String?>(null)
    val state = MutableStateFlow<ImportPreview?>(null)
    init { action { imports.recoverScheduledJobs() } }

    fun action(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                message.value = null
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message.value = if (error is IllegalStateException || error is IllegalArgumentException)
                    error.message ?: "The operation could not be completed."
                else "The operation could not be completed. Try again."
            }
        }
    }

    fun read(context: Context, uri: Uri) = action {
        state.value = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: error("The document provider did not supply a filename.")
            val playlists = resolver.openInputStream(uri)?.use { PlaylistFiles.read(name, it) }
                ?: error("Laya could not open that file.")
            ImportPreview(name, playlists)
        }
    }

    fun importFromLinkOrText(input: String) = action {
        val trimmed = input.trim()
        require(trimmed.isNotBlank()) { "Paste a Spotify playlist link or track list first." }
        state.value = withContext(Dispatchers.IO) {
            val playlistId = PlaylistFiles.extractSpotifyPlaylistId(trimmed)
            if (playlistId != null) {
                val client = okhttp3.OkHttpClient.Builder()
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                    .followSslRedirects(true)
                    .build()
                val req = okhttp3.Request.Builder()
                    .url("https://open.spotify.com/embed/playlist/$playlistId")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                val body = client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        error("Could not fetch Spotify playlist ($playlistId). Export a CSV via Exportify instead.")
                    }
                    res.body?.string().orEmpty()
                }
                ImportPreview("spotify:$playlistId", PlaylistFiles.parseSpotifyEmbedHtml(body))
            } else {
                val name = if (trimmed.startsWith("{") || trimmed.startsWith("[")) "pasted.json"
                else if (trimmed.lineSequence().firstOrNull()?.contains(",") == true &&
                    trimmed.contains("track", ignoreCase = true)
                ) "pasted.csv" else "pasted.txt"
                ImportPreview(name, PlaylistFiles.read(name, trimmed.byteInputStream()))
            }
        }
    }
}

internal data class ImportPreview(val source: String, val playlists: List<ImportPlaylist>)

@Composable
internal fun PlaylistPanel(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(.95f).fillMaxHeight().padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistImportPanel(
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onPlay: (List<Song>, String) -> Unit,
    playlistArtwork: Map<String, List<Song>>,
    model: PlaylistMigrationViewModel,
    reviewJobId: String? = null
) {
    val context = LocalContext.current
    val history by model.history.collectAsStateWithLifecycle()
    val preview by model.state.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.read(context, uri)
    }
    var activeId by rememberSaveable(reviewJobId) { mutableStateOf(reviewJobId) }
    val active = history.firstOrNull { it.id == activeId }
    val matchedArtwork by produceState(emptyList(), active?.id, active?.matched) {
        value = active?.let { model.imports.matchedArtwork(it) }.orEmpty()
    }
    var reviewing by rememberSaveable(reviewJobId) { mutableStateOf(reviewJobId != null) }
    var confirmUndo by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<List<Triple<String, ImportPlaylist, ImportJob?>>?>(null) }
    val report = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && active != null) model.action {
            val rows = model.imports.entries(active)
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    writer.write(Json.encodeToString(ImportReport(active.name, active.total, active.processed,
                        active.matched, active.review, active.unavailable, rows.map {
                            ReportRow(it.source.playlistPosition + 1, it.source.title, it.result?.status,
                                it.result?.candidates?.firstOrNull()?.score, it.result?.candidates?.firstOrNull()?.reasons.orEmpty(),
                                it.result?.selected?.id)
                        })))
                } ?: error("Laya could not write the report.")
            }
        }
    }

    suspend fun start(plan: List<Triple<String, ImportPlaylist, ImportJob?>>, update: Boolean) {
        val file = preview?.source ?: return
        try {
            val ids = plan.map { (name, playlist, previous) ->
                model.imports.create(name, file, playlist, if (update) previous else null)
            }
            model.state.value = null
            activeId = ids.firstOrNull()
            ids.forEach { model.imports.resume(it) }
        } finally {
            preparing = false
        }
    }

    PlaylistPanel("Import playlist", onClose) {
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (active != null && reviewing) {
            ReviewImport(active, model) { reviewing = false }
        } else if (active != null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    TextButton(onClick = { activeId = null }) { Text("Back to import history") }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PlaylistMosaic(null, matchedArtwork.ifEmpty { playlistArtwork[active.playlistId].orEmpty() }, 88.dp)
                        Column {
                            Text(active.name, style = MaterialTheme.typography.headlineSmall)
                            Text(active.phase.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val percentage = if (active.total > 0) active.processed.toFloat() / active.total else
                        if (active.phase in setOf(ImportPhase.READY, ImportPhase.SAVED)) 1f else 0f
                    val rate = if (active.total == 0) 0.0 else active.matched.toDouble() / active.total
                    val completed = active.phase in setOf(ImportPhase.READY, ImportPhase.SAVED)
                    val displayed by animateFloatAsState(if (completed) rate.toFloat() else percentage, label = "Import progress")
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(progress = { displayed }, modifier = Modifier.size(76.dp))
                            Text(if (completed) coveragePercent(active.matched, active.total) else percent(percentage.toDouble()),
                                style = MaterialTheme.typography.titleMedium)
                        }
                        Column {
                            Text(if (completed) "Matched recordings" else "${active.processed} of ${active.total} processed",
                                style = MaterialTheme.typography.titleMedium)
                            Text("${active.matched} matched · ${active.review} ambiguous · ${active.unavailable} unmatched")
                            if (completed) Text("${time(active.matchedDuration)} matched duration")
                        }
                    }
                    active.currentTrack?.let { title ->
                        val cover = playlistArtwork[active.playlistId].orEmpty().firstOrNull { it.title == title }
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                PlaylistMosaic(cover?.artworkUri, emptyList(), 44.dp)
                                Column {
                                    Text("Matching", style = MaterialTheme.typography.labelSmall)
                                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (active.phase == ImportPhase.RUNNING && active.processed >= 8 && active.matchingMs >= 5_000) {
                        val estimate = active.matchingMs / active.processed * (active.total - active.processed)
                        Text("Estimated remaining at current rate · ${time(estimate)}")
                    }

                    if (active.phase == ImportPhase.RUNNING && active.currentTrack == null) {
                        Text("Waiting for catalogue access or for another import to finish.")
                    }
                }
                item {
                    FlowRow {
                        if (active.phase == ImportPhase.RUNNING) TextButton(onClick = {
                            model.action { model.imports.stop(active.id, false) }
                        }) { Text("Pause") }
                        if (active.phase in setOf(ImportPhase.PAUSED, ImportPhase.FAILED)) Button(onClick = {
                            model.action { model.imports.resume(active.id) }
                        }) { Text("Resume") }
                        if (active.phase in setOf(ImportPhase.RUNNING, ImportPhase.PAUSED, ImportPhase.FAILED)) {
                            TextButton(onClick = { confirmCancel = true }) { Text("Cancel import") }
                        }
                        if (active.phase in setOf(ImportPhase.READY, ImportPhase.SAVED)) {
                            if (active.phase == ImportPhase.READY) Button(onClick = {
                                model.action { model.imports.save(active.id) }
                            }) { Text("Save playlist") }
                            if (active.phase == ImportPhase.SAVED) {
                                FilledTonalButton(onClick = { onOpen(active.playlistId) }) { Text("Open playlist") }
                                TextButton(onClick = { confirmUndo = true }) { Text("Undo import") }
                            }
                            if (active.matched > 0) Button(onClick = {
                                model.action {
                                    val songs = withContext(Dispatchers.Default) {
                                        model.imports.entries(active).mapNotNull { it.result?.selected?.toSong() }.filter(Song::isAvailable)
                                    }
                                    onPlay(songs, active.name)
                                    onClose()
                                }
                            }) { Text("Play playlist") }
                            if (active.review + active.unavailable > 0) TextButton(onClick = { reviewing = true }) {
                                Text("Review unmatched")
                            }
                            if (active.unavailable > 0) TextButton(onClick = {
                                model.action { model.imports.resume(active.id, retryUnavailable = true) }
                            }) { Text("Retry unavailable") }
                            TextButton(onClick = { report.launch("playlist-import-report.json") }) { Text("Export report") }
                        }
                    }
                }
            }
        } else if (preview != null) {
            val selectedFile = checkNotNull(preview)
            val selection = remember(selectedFile) { mutableStateListOf(*selectedFile.playlists.map { true }.toTypedArray()) }
            val names = remember(selectedFile) { mutableStateListOf(*selectedFile.playlists.map { it.name }.toTypedArray()) }
            val previewLimit = remember(selectedFile) { mutableStateListOf(*selectedFile.playlists.map { 30 }.toTypedArray()) }
            val summaries by produceState(initialValue = emptyList(), key1 = selectedFile) {
                value = withContext(Dispatchers.Default) { selectedFile.playlists.map(::previewSummary) }
            }
            Text(selectedFile.source, style = MaterialTheme.typography.bodySmall)
            Text("${selection.count { it }} playlists selected")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(selectedFile.playlists.size) { index ->
                    Row {
                        Checkbox(checked = selection[index], onCheckedChange = { selection[index] = it })
                        Column(Modifier.weight(1f)) {
                            val playlist = selectedFile.playlists[index]
                            var expanded by remember(playlist) { mutableStateOf(false) }
                            val covers = remember(playlist) { playlist.tracks.asSequence()
                                .mapNotNull { track -> track.sourceArtworkUrl?.takeIf {
                                    it.startsWith("https://i.scdn.co/")
                                }?.let { Song(title = track.title, artist = "", album = "", artworkUri = it) } }
                                .distinctBy(Song::artworkUri).take(4).toList() }
                            PlaylistMosaic(null, covers, 88.dp)
                            OutlinedTextField(names[index], { names[index] = it }, label = { Text("Playlist name") }, singleLine = true)
                            summaries.getOrNull(index)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            (if (expanded) playlist.tracks.take(previewLimit[index]) else playlist.tracks.take(3)).forEach { track ->
                                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (track.artists.isNotEmpty()) Text(track.artists.joinToString(), style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (playlist.tracks.size > 3) TextButton(onClick = { expanded = !expanded }) {
                                Text(if (expanded) "Show fewer tracks" else "Show tracks")
                            }
                            if (expanded && previewLimit[index] < playlist.tracks.size) TextButton(onClick = {
                                previewLimit[index] += 30
                            }) { Text("Show more") }
                        }
                    }
                }
            }
            Row {
                Button(enabled = !preparing && selection.any { it } && selection.indices.none { selection[it] && names[it].isBlank() }, onClick = {
                    model.action {
                        preparing = true
                        try {
                            val selected = selection.indices.filter { selection[it] }.map { names[it] to selectedFile.playlists[it] }
                            val plan = withContext(Dispatchers.Default) {
                                val used = mutableSetOf<String>()
                                selected.map { (name, playlist) ->
                                    val fingerprint = model.imports.fingerprint(playlist)
                                    Triple(name, playlist, history.firstOrNull {
                                        it.fingerprint == fingerprint && it.phase == ImportPhase.SAVED && used.add(it.id)
                                    })
                                }
                            }
                            if (plan.any { it.third != null }) duplicate = plan else start(plan, false)
                        } finally {
                            preparing = false
                        }
                    }
                }) { Text("Import playlist") }
                TextButton(onClick = { model.state.value = null }) { Text("Discard preview") }
            }
        } else {
            var helpOpen by rememberSaveable { mutableStateOf(false) }
            var linkDialogOpen by rememberSaveable { mutableStateOf(false) }
            var linkInput by rememberSaveable { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.LibraryMusic, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Bring your music", style = MaterialTheme.typography.headlineSmall)
            }
            PlaylistAction(Icons.Default.AudioFile, "Choose playlist file", "CSV · JSON · ZIP · TXT") {
                picker.launch(arrayOf("*/*"))
            }
            PlaylistAction(Icons.Default.Link, "Paste Spotify link or songs", "Spotify playlist URL or Artist - Title lines") {
                linkDialogOpen = true
            }
            PlaylistAction(Icons.AutoMirrored.Filled.OpenInNew, "Export from Spotify", "Open Exportify") {
                model.action { context.startActivity(Intent(Intent.ACTION_VIEW, "https://exportify.app/".toUri())) }
            }
            if (linkDialogOpen) {
                AlertDialog(
                    onDismissRequest = { linkDialogOpen = false },
                    title = { Text("Import from link or text") },
                    text = {
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it },
                            label = { Text("Spotify playlist URL or song lines") },
                            placeholder = { Text("https://open.spotify.com/playlist/...") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        Button(enabled = linkInput.isNotBlank(), onClick = {
                            val raw = linkInput
                            linkDialogOpen = false
                            model.importFromLinkOrText(raw)
                        }) { Text("Load tracks") }
                    },
                    dismissButton = {
                        TextButton(onClick = { linkDialogOpen = false }) { Text("Cancel") }
                    }
                )
            }
            TextButton(onClick = { helpOpen = !helpOpen }) { Text(if (helpOpen) "Hide import help" else "Import help") }
            if (helpOpen) Text("Export a CSV from Exportify, then choose the file here. For TXT, use one song per line, optionally written as Artist - Title.")
            if (history.isNotEmpty()) Text("Recent imports", style = MaterialTheme.typography.titleMedium)
            LazyColumn {
                items(history, key = ImportJob::id) { entry ->
                    ListItem(
                        modifier = Modifier.clickable { activeId = entry.id },
                        headlineContent = { Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${entry.total} tracks · ${entry.phase.label()}") },
                        leadingContent = { PlaylistMosaic(null, playlistArtwork[entry.playlistId].orEmpty(), 48.dp) }
                    )
                }
            }
        }
    }

    duplicate?.let { plan ->
        AlertDialog(onDismissRequest = { duplicate = null }, title = { Text("Playlist already imported") },
            text = { Text("Choose whether to keep the previous playlist and create a copy, or update the previous import.") },
            confirmButton = { TextButton(onClick = { duplicate = null; model.action { preparing = true; start(plan, false) } }) { Text("Create copy") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { duplicate = null }) { Text("Cancel") }
                    TextButton(onClick = { duplicate = null; model.action { preparing = true; start(plan, true) } }) { Text("Update previous") }
                }
            })
    }

    if ((confirmUndo || confirmCancel) && active != null) {
        AlertDialog(onDismissRequest = { confirmUndo = false; confirmCancel = false },
            title = { Text(if (confirmUndo) "Undo this import?" else "Cancel this import?") },
            text = { Text(if (confirmUndo) "This restores the playlist to its state before this import." else "Matching will stop and the import will remain in history.") },
            confirmButton = { TextButton(onClick = {
                val undo = confirmUndo
                confirmUndo = false
                confirmCancel = false
                model.action { if (undo) model.imports.undo(active.id) else model.imports.stop(active.id, true) }
            }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { confirmUndo = false; confirmCancel = false }) { Text("Keep import") } })
    }
}

@Composable
private fun ReviewImport(job: ImportJob, model: PlaylistMigrationViewModel, back: () -> Unit) {
    val entries by produceState(emptyList(), job) { value = model.imports.entries(job) }
    var selectedIndex by remember { mutableIntStateOf(-1) }
    val selected = entries.getOrNull(selectedIndex)
    var query by remember(selectedIndex) { mutableStateOf("") }
    var results by remember(selectedIndex) { mutableStateOf(emptyList<Song>()) }
    TextButton(onClick = { if (selected != null) selectedIndex = -1 else back() }) { Text("Back") }
    if (selected == null) {
        LazyColumn {
            items(entries.size) { index ->
                val entry = entries[index]
                if (entry.result?.status in setOf(MatchStatus.REVIEW, MatchStatus.UNAVAILABLE)) {
                    val tag = if (entry.result?.status == MatchStatus.REVIEW) "Ambiguous" else "Unmatched"
                    val topScore = entry.result?.candidates?.firstOrNull()?.score
                    TextButton(onClick = { selectedIndex = index }) {
                        Text("${index + 1}. [$tag${topScore?.let { " · $it%" } ?: ""}] ${entry.source.title} · ${entry.source.artists.joinToString()}")
                    }
                }
            }
        }
    } else {
        val source = selected.source
        fun choose(track: LayaOnlineTrack?) {
            val index = selectedIndex
            model.action {
                model.imports.review(job.id, index, track)
                selectedIndex = -1
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(source.title, style = MaterialTheme.typography.titleMedium)
                Text(source.artists.joinToString())
                Text(listOfNotNull(source.album, source.isrc, source.durationMs?.let(::time)).joinToString(" · "))
            }
            items(selected.result?.candidates.orEmpty()) { candidate ->
                val track = candidate.track
                TextButton(onClick = { choose(track) }) {
                    Column {
                        Text("${track.title} · ${track.artist}")
                        val confidenceLabel = when {
                            candidate.score >= 85 -> "High confidence"
                            candidate.score >= 60 -> "Medium confidence"
                            else -> "Low confidence"
                        }
                        Text("$confidenceLabel (${candidate.score}%)" +
                            (candidate.durationDifferenceMs?.let { " · ${it / 1000.0} seconds difference" } ?: ""))
                        if (candidate.reasons.isNotEmpty()) Text(candidate.reasons.joinToString(" · "))
                    }
                }
            }
            item {
                OutlinedTextField(query, { query = it }, label = { Text("Search catalogue") }, singleLine = true)
                TextButton(enabled = query.isNotBlank(), onClick = {
                    model.action { results = model.imports.search(query).filter { it.isOnline && it.isAvailable }.take(20) }
                }) { Text("Search") }
                TextButton(onClick = { choose(null) }) { Text("Skip this entry") }
            }
            items(results) { song ->
                TextButton(onClick = { choose(LayaOnlineTrack.fromSong(song)) }) {
                    Text("${song.title} · ${song.artist} · ${time(song.durationMs)}")
                }
            }
        }
    }
}

private fun previewSummary(playlist: ImportPlaylist): String {
    val tracks = playlist.tracks
    val unique = tracks.map(ImportTrack::identity).distinct().size
    val artists = tracks.flatMap(ImportTrack::artists).distinctBy(PlaylistMatchingEngine::normalize).size
    return "${tracks.size} tracks · $artists artists · ${tracks.size - unique} duplicates\n" +
        "${time(tracks.sumOf { it.durationMs ?: 0L })} known duration"
}

@kotlinx.serialization.Serializable
private data class ImportReport(
    val name: String, val total: Int, val processed: Int, val matched: Int, val review: Int,
    val unavailable: Int, val tracks: List<ReportRow>
)

@kotlinx.serialization.Serializable
private data class ReportRow(
    val position: Int, val title: String, val status: MatchStatus?, val score: Int?,
    val reasons: List<String>, val catalogueId: String?
)

private fun ImportPhase.label() = when (this) {
    ImportPhase.PAUSED -> "Paused"
    ImportPhase.RUNNING -> "Matching catalogue recordings"
    ImportPhase.READY -> "Matching finished"
    ImportPhase.SAVED -> "Playlist saved"
    ImportPhase.FAILED -> "Catalogue search interrupted"
    ImportPhase.CANCELLED -> "Cancelled"
    ImportPhase.UNDONE -> "Undone"
    ImportPhase.SUPERSEDED -> "Updated by another import"
}

internal fun time(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}

internal fun percent(value: Double) = "%.0f%%".format(Locale.ROOT, value * 100)


@Composable
internal fun PlaylistAction(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddOnlinePlaylistSheet(onClose: () -> Unit, create: () -> Unit, importFile: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
            .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add playlist", style = MaterialTheme.typography.headlineSmall)
            PlaylistAction(Icons.Default.CreateNewFolder, "Create playlist", "Start a new collection", create)
            PlaylistAction(Icons.Default.AudioFile, "Import playlist", "CSV · JSON · ZIP · TXT", importFile)
        }
    }
}
