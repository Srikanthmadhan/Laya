package com.example.laya.ui.common

import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.ui.online.PlaylistMosaic
import com.example.laya.ui.player.playerArtworkSurface

internal enum class PlaylistSort(val label: String) { ORIGINAL("Playlist order"), TITLE("Title"), ARTIST("Artist"), DURATION("Duration") }

internal fun playlistDurationLabel(ms: Long): String {
    val minutes = ms.coerceAtLeast(0) / 60_000L
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

internal fun playlistRows(songs: List<Song>, query: String, sort: PlaylistSort): List<IndexedValue<Song>> {
    val rows = songs.withIndex().filter { (_, song) ->
        query.isBlank() || listOf(song.title, song.artist, song.album).any { it.contains(query.trim(), true) }
    }
    return when (sort) {
        PlaylistSort.ORIGINAL -> rows
        PlaylistSort.TITLE -> rows.sortedBy { it.value.title.lowercase(java.util.Locale.ROOT) }
        PlaylistSort.ARTIST -> rows.sortedBy { it.value.artist.lowercase(java.util.Locale.ROOT) }
        PlaylistSort.DURATION -> rows.sortedByDescending { it.value.durationMs }
    }
}

@Composable
internal fun PlaylistToolbar(title: String, collapsed: Boolean, onBack: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            AnimatedVisibility(collapsed, enter = fadeIn(), exit = fadeOut()) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ImmersivePlaylistHeader(
    title: String, description: String, artwork: String?, tracks: List<Song>,
    onPlay: () -> Unit, onShuffle: () -> Unit, loading: Boolean = false, actions: @Composable RowScope.() -> Unit
) {
    val artworkKey = artwork ?: tracks.firstNotNullOfOrNull { it.artworkUri }
    val palette = key(artworkKey) { playerArtworkSurface(artworkKey) }
    val background = MaterialTheme.colorScheme.background
    val gradientTop by animateColorAsState(
        if (loading || palette.sourceKey == null) background else lerp(background, palette.field, .45f),
        animationSpec = tween(if (com.example.laya.ui.theme.LocalReducedMotion.current) 0 else 180),
        label = "Playlist gradient"
    )
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(gradientTop, background)))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PlaylistMosaic(artwork, tracks, minOf(maxWidth, 280.dp), fit = true)
        }
        Spacer(Modifier.height(18.dp))
        Text(title.ifBlank { " " }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (description.isNotBlank()) Text(description, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
        Text(if (loading) " " else "${tracks.size} tracks \u00b7 ${playlistDurationLabel(tracks.sumOf(Song::durationMs))}",
            Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            actions()
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onShuffle, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.Shuffle, "Shuffle") }
            FilledIconButton(onClick = onPlay, enabled = tracks.isNotEmpty(), modifier = Modifier.size(58.dp), shape = CircleShape) {
                Icon(Icons.Default.PlayArrow, "Play all", Modifier.size(32.dp))
            }
        }
    }
}

@Composable
internal fun PlaylistSearchSort(query: String, onQuery: (String) -> Unit, sort: PlaylistSort, onSort: (PlaylistSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(query, onQuery, label = { Text("Search playlist") }, singleLine = true, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) { Text(sort.label) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                PlaylistSort.entries.forEach { entry -> DropdownMenuItem(text = { Text(entry.label) }, onClick = { onSort(entry); open = false }) }
            }
        }
    }
}
