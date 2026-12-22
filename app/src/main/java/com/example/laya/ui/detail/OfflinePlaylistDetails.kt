package com.example.laya.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.*
import com.example.laya.playlistmigration.insightTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun OfflinePlaylistDetails(
    title: String, artwork: String?, tracks: List<Song>, back: () -> Unit,
    playSong: (Song) -> Unit, playAll: (List<Song>, String) -> Unit,
    shuffleAll: (List<Song>, String) -> Unit, playAt: ((List<Song>, Int, String, Boolean?) -> Unit)?,
    more: (Song) -> Unit, enqueue: ((List<Song>) -> Unit)?, findSongs: (() -> Unit)?,
    rename: (String) -> Unit, remove: (String) -> Unit, modifier: Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(PlaylistSort.ORIGINAL) }
    var menu by remember { mutableStateOf(false) }
    var edit by rememberSaveable { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var removePending by remember { mutableStateOf<Song?>(null) }
    var name by remember(title) { mutableStateOf(title) }
    val rows = remember(tracks, query, sort) { playlistRows(tracks, query, sort) }
    val state = rememberLazyListState()
    val collapsed by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 } }
    Column(modifier.fillMaxSize()) {
        PlaylistToolbar(title, collapsed, back)
        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 120.dp)) {
            item(key = "playlist-cover") {
                ImmersivePlaylistHeader(title, "", artwork, tracks, { playAll(tracks, title) }, {
                    if (tracks.isNotEmpty()) {
                        if (playAt != null) playAt(tracks, tracks.indices.random(), title, true)
                        else shuffleAll(tracks.shuffled(), title)
                    }
                }, loading = title.isBlank()) {
                    if (title.isNotBlank()) Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Playlist options") }
                        DropdownMenu(menu, { menu = false }) {
                            if (enqueue != null) DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; enqueue(tracks) })
                            DropdownMenuItem(text = { Text("Edit details") }, onClick = { menu = false; renameOpen = true })
                            DropdownMenuItem(text = { Text(if (edit) "Done editing" else "Edit tracks") }, onClick = { menu = false; edit = !edit })
                            if (findSongs != null) DropdownMenuItem(text = { Text("Find songs") }, onClick = { menu = false; findSongs() })
                        }
                    }
                }
            }
            item(key = "playlist-search") { PlaylistSearchSort(query, { query = it }, sort, { sort = it }) }
            item(key = "playlist-export") {
                val exportTracks by produceState(emptyList<com.example.laya.playlistmigration.InsightTrack>(), tracks) {
                    value = withContext(Dispatchers.Default) { tracks.mapIndexed { index, song -> song.insightTrack(index) } }
                }
                if (exportTracks.isNotEmpty()) PlaylistExportMenu(title, exportTracks)
            }
            items(rows, key = { "track:${it.index}:${it.value.stableSongKey}" }) { entry ->
                val song = entry.value
                TrackRow(song = song, isCurrentSong = false, isPlaying = false, index = entry.index + 1,
                    onClick = { if (playAt != null) playAt(tracks, entry.index, title, null) else playSong(song) },
                    onMoreClick = { if (edit) removePending = song else more(song) })
            }
            if (title.isNotBlank() && rows.isEmpty()) item { Text(if (tracks.isEmpty()) "This playlist is empty" else "No matching tracks", Modifier.padding(20.dp)) }
        }
    }
    removePending?.let { song ->
        AlertDialog(onDismissRequest = { removePending = null }, title = { Text("Remove from playlist?") },
            text = { Text(song.title) },
            confirmButton = { TextButton(onClick = { remove(song.stableSongKey); removePending = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removePending = null }) { Text("Cancel") } })
    }
    if (renameOpen) AlertDialog(onDismissRequest = { renameOpen = false }, title = { Text("Edit playlist") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Playlist name") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { rename(name.trim()); renameOpen = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } })
}
