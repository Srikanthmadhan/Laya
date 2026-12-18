package com.example.laya.ui.online

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.laya.data.repository.OnlinePlaylist
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage

@Composable
internal fun ResultHeading(title: String, count: Int, hasMore: Boolean = false, seeAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$title ($count${if (hasMore) "+" else ""})", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (seeAll != null && count > 0) TextButton(onClick = seeAll) { Text("See all") }
    }
}

@Composable
internal fun OnlineTrackRail(title: String, songs: List<Song>, play: (Song) -> Unit) {
    Column {
        Text(title, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(songs, key = Song::stableSongKey) { song ->
                Column(Modifier.width(126.dp).clip(RoundedCornerShape(12.dp)).clickable { play(song) }) {
                    ArtworkImage(song.artworkUri, size = 126.dp, shape = RoundedCornerShape(10.dp))
                    Text(song.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun SelectableOnlineTrack(
    song: Song,
    selected: Boolean,
    toggle: () -> Unit,
    onMove: ((Int) -> Unit)? = null,
    onDragFinished: (() -> Unit)? = null,
    onDragCancelled: (() -> Unit)? = null
) {
    val move by rememberUpdatedState(onMove)
    val complete by rememberUpdatedState(onDragFinished)
    val cancel by rememberUpdatedState(onDragCancelled)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = toggle).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        ArtworkImage(song.artworkUri, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMove != null) Icon(
            Icons.Default.DragHandle, contentDescription = "Hold to reorder",
            modifier = Modifier.size(44.dp).padding(9.dp).pointerInput(song.stableSongKey) {
                var delta = 0f
                val step = 56.dp.toPx()
                detectDragGesturesAfterLongPress(
                    onDragStart = { delta = 0f },
                    onDragEnd = { complete?.invoke() },
                    onDragCancel = { cancel?.invoke() }
                ) { change, amount ->
                    change.consume()
                    delta += amount.y
                    while (delta >= step) {
                        move?.invoke(1)
                        delta -= step
                    }
                    while (delta <= -step) {
                        move?.invoke(-1)
                        delta += step
                    }
                }
            }
        )
    }
}

@Composable
internal fun PlaylistMosaic(artwork: String?, songs: List<Song>, size: Dp) {
    val images = songs.mapNotNull(Song::artworkUri).distinct().take(4)
    if (artwork != null || images.size < 4) {
        ArtworkImage(artwork ?: images.firstOrNull(), size = size, shape = RoundedCornerShape(14.dp))
    } else {
        Column(Modifier.size(size).clip(RoundedCornerShape(14.dp))) {
            images.chunked(2).forEach { pair ->
                Row { pair.forEach { ArtworkImage(it, size = size / 2, shape = RoundedCornerShape(0.dp)) } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistMetadataDialog(
    playlist: OnlinePlaylist?,
    dismiss: () -> Unit,
    initialName: String = "",
    save: (String, String, String?) -> Unit
) {
    var name by rememberSaveable(playlist?.id, initialName) { mutableStateOf(playlist?.name ?: initialName) }
    var description by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.description.orEmpty()) }
    var artwork by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.artwork) }
    var artworkError by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val pickArtwork = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            artworkError = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isFailure
            if (!artworkError) artwork = uri.toString()
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.align(Alignment.CenterHorizontally).width(540.dp).fillMaxWidth()
            .imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (playlist == null) "Create playlist" else "Edit playlist",
                style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PlaylistMosaic(artwork, emptyList(), 88.dp)
                Column {
                    TextButton(onClick = { pickArtwork.launch(arrayOf("image/*")) }) { Text("Choose artwork") }
                    if (artwork != null) TextButton(onClick = { artwork = null }) { Text("Remove artwork") }
                }
            }
            OutlinedTextField(name, { name = it.take(100) }, label = { Text("Playlist name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it.take(500) }, label = { Text("Description (optional)") },
                maxLines = 3, modifier = Modifier.fillMaxWidth())
            if (artworkError) Text("This image could not be saved. Choose another.", color = MaterialTheme.colorScheme.error)
            Button(enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = { save(name, description, artwork) }) {
                Text(if (playlist == null) "Create playlist" else "Save changes")
            }
        }
    }
}

@Composable
internal fun PlaylistPicker(
    playlists: List<OnlinePlaylist>, count: Int, onDismiss: () -> Unit, onExisting: (String) -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add $count tracks to playlist") }, text = {
        Column {
            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                items(playlists, key = { it.id }) { entry ->
                    TextButton(onClick = { onExisting(entry.id) }) { Text(entry.name) }
                }
            }
            OutlinedTextField(name, { name = it.take(100) }, label = { Text("Or create a playlist") }, singleLine = true)
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name) }) { Text("Create") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
