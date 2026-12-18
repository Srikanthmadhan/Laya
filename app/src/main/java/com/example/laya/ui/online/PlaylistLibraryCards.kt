package com.example.laya.ui.online

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.data.repository.OnlinePlaylist
import com.example.laya.domain.model.Song

@Composable
internal fun PlaylistLibraryHeader(grid: Boolean, onToggle: () -> Unit, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Your playlists", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        FilledTonalIconButton(onClick = onAdd) { Icon(Icons.Default.Add, "Add playlist") }
        IconButton(onClick = onToggle) {
            Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                if (grid) "List view" else "Grid view")
        }
    }
}

@Composable
internal fun PlaylistLibraryCard(
    playlist: OnlinePlaylist, songs: List<Song>, grid: Boolean, modifier: Modifier,
    imported: Boolean = false,
    onOpen: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Surface(onClick = onOpen, modifier = modifier, shape = MaterialTheme.shapes.large,
        color = if (grid) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface) {
        val label: @Composable () -> Unit = {
            Text(playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            val subtitle = buildString {
                append("${playlist.keys.size} tracks")
                if (imported) append(" · Imported")
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val options: @Composable () -> Unit = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Options for ${playlist.name}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Play playlist") }, enabled = songs.isNotEmpty(),
                        onClick = { menu = false; onPlay() })
                    DropdownMenuItem(text = { Text("Edit details") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        if (grid) {
            Column(Modifier.padding(10.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PlaylistMosaic(playlist.artwork, songs, maxWidth.coerceAtMost(260.dp))
                }
                Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { label() }
                    options()
                }
            }
        } else {
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlaylistMosaic(playlist.artwork, songs, 56.dp)
                Column(Modifier.weight(1f)) { label() }
                options()
            }
        }
    }
}

@Composable
internal fun PlaylistLibraryEmpty(onAdd: () -> Unit) {
    Surface(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Default.LibraryMusic, null, Modifier.size(38.dp))
            Column {
                Text("Make it yours", style = MaterialTheme.typography.titleLarge)
                Text("Create or import a playlist", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun SmartPlaylistCard(title: String, count: Int, onPlay: () -> Unit, onSave: () -> Unit) {
    val symbol = when (title) {
        "Most replayed" -> Icons.Default.Repeat
        "Played to the end" -> Icons.Default.CheckCircle
        else -> Icons.Default.History
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) { Icon(symbol, null) }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text("$count tracks", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onClick = onPlay) { Icon(Icons.Default.PlayArrow, "Play $title") }
            IconButton(onClick = onSave) { Icon(Icons.Default.BookmarkBorder, "Save $title") }
        }
    }
}
