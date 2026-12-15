package com.example.laya.ui.online

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.domain.model.Song
import java.util.Locale

internal enum class CollectionKind { ALBUM, ARTIST }

internal data class OnlineCollection(
    val key: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val songs: List<Song>,
    val kind: CollectionKind,
    val listenedMs: Long
)

internal fun knownCollections(library: OnlineLibrary, results: List<Song>, kind: CollectionKind): List<OnlineCollection> {
    val listened = library.listening.groupBy { it.key }.mapValues { (_, entries) -> entries.sumOf { it.listenedMs } }
    val known = (library.songs(library.recentTracks) + results + library.songs(library.tracks.keys.toList()))
        .distinctBy(Song::stableSongKey)
    return known.filter { (if (kind == CollectionKind.ALBUM) it.album else it.artist).isNotBlank() }
        .groupBy { song ->
            if (kind == CollectionKind.ALBUM) {
                val title = song.album.trim().lowercase(Locale.ROOT)
                val artist = song.artist.trim().lowercase(Locale.ROOT)
                "${title.length}:$title$artist"
            } else song.artist.trim().lowercase(Locale.ROOT)
        }.map { (key, songs) ->
            val first = songs.first()
            OnlineCollection(
                key, if (kind == CollectionKind.ALBUM) first.album else first.artist,
                if (kind == CollectionKind.ALBUM) first.artist else "",
                songs.firstNotNullOfOrNull(Song::artworkUri),
                songs, kind, songs.sumOf { listened[it.stableSongKey] ?: 0 }
            )
        }
}

@Composable
internal fun ArtworkRail(title: String, collections: List<OnlineCollection>, onOpen: (OnlineCollection) -> Unit) {
    Column {
        Text(title, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            style = MaterialTheme.typography.headlineSmall)
        BoxWithConstraints {
            val tileWidth = if (maxWidth >= 600.dp) 154.dp else 126.dp
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(collections, key = { it.key }) { entry ->
                    Column(Modifier.width(tileWidth).clip(RoundedCornerShape(12.dp)).clickable { onOpen(entry) },
                        horizontalAlignment = if (entry.kind == CollectionKind.ARTIST) Alignment.CenterHorizontally else Alignment.Start
                    ) {
                        com.example.laya.ui.common.ArtworkImage(entry.artwork, size = tileWidth,
                            shape = if (entry.kind == CollectionKind.ARTIST) CircleShape else RoundedCornerShape(10.dp))
                        Text(entry.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entry.subtitle.isNotBlank()) Text(entry.subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlineQuickLinks(favourites: () -> Unit, playlists: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(onClick = favourites, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FavoriteBorder, contentDescription = null)
                Text("Favourites", style = MaterialTheme.typography.labelLarge)
            }
        }
        Surface(onClick = playlists, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                Text("Playlists", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun ContinueListening(song: Song, onResume: () -> Unit) {
    Surface(onClick = onResume, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            com.example.laya.ui.common.ArtworkImage(song.artworkUri, size = 58.dp)
            Column(Modifier.weight(1f)) {
                Text("Continue listening", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.padding(8.dp)) { Icon(Icons.Default.PlayArrow, contentDescription = null) }
        }
    }
}
