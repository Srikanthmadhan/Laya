package com.example.laya.ui.online

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.laya.data.remote.LayaAlbumDetails
import com.example.laya.domain.model.Song

internal data class AlbumCollectionState(
    val key: String?,
    val details: LayaAlbumDetails? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

@Composable
internal fun rememberAlbumCollection(
    collection: OnlineCollection?,
    fetch: suspend (OnlineCollection) -> Result<LayaAlbumDetails>
): Pair<AlbumCollectionState, () -> Unit> {
    val album = collection?.takeIf { it.kind == CollectionKind.ALBUM }
    var attempt by remember(album?.key) { mutableIntStateOf(0) }
    val state by produceState(AlbumCollectionState(null), album?.key, attempt) {
        if (album == null) {
            value = AlbumCollectionState(null)
        } else {
            value = AlbumCollectionState(album.key, loading = true)
            val result = fetch(album)
            value = result.fold(
                onSuccess = { AlbumCollectionState(album.key, details = it) },
                onFailure = { AlbumCollectionState(album.key, failed = true) }
            )
        }
    }
    val current = state.takeIf { it.key == album?.key } ?: AlbumCollectionState(album?.key, loading = album != null)
    return current to { attempt++ }
}

@Composable
internal fun AlbumCollectionStatus(state: AlbumCollectionState, knownCount: Int, retry: () -> Unit) {
    if (state.key == null) return
    Column {
        when {
            state.loading -> {
                LinearProgressIndicator()
                Text("Loading complete album...", style = MaterialTheme.typography.bodySmall)
            }
            state.failed -> {
                Text("Album could not be loaded. $knownCount known tracks are available.")
                TextButton(onClick = retry) { Text("Retry album") }
            }
            state.details?.complete == false -> {
                Text("Partial album: ${state.details.songs.size} of ${state.details.album.trackCount ?: "unknown"} tracks")
                TextButton(onClick = retry) { Text("Retry album") }
            }
            state.details != null -> Text("${state.details.songs.size} tracks", style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun AlbumCollectionState.songs(fallback: List<Song>): List<Song> =
    details?.songs ?: fallback
