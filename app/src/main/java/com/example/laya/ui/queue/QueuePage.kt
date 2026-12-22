package com.example.laya.ui.queue

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import com.example.laya.ui.common.SwipeActionRow
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.QueueEntryUi
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.EqualizerIndicator
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.player.PlayerColors

@Composable
fun QueuePage(
    currentSong: Song?,
    isPlaying: Boolean,
    userQueueEntries: List<QueueEntryUi>,
    contextQueueEntries: List<QueueEntryUi>,
    autoplayQueueEntries: List<QueueEntryUi> = emptyList(),
    contextSourceTitle: String = "Album",
    isAutoplayEnabled: Boolean = true,
    history: List<Song>,
    onJumpTo: (String) -> Unit,
    onRemove: (String) -> Unit,
    onReorder: (QueueOrigin, Int, Int) -> Unit = { _, _, _ -> },
    onReorderIds: (String, String) -> Unit = { _, _ -> },
    onMoveSelected: (Set<String>, Boolean) -> Unit = { _, _ -> },
    onRemoveSelected: (Set<String>) -> Unit = {},
    onClearQueue: () -> Unit,
    onToggleAutoplay: () -> Unit = {},
    onRefreshRecommendations: (() -> Unit)?,
    onClearRecommendations: () -> Unit,
    onExcludeRecommendation: (Song, Boolean) -> Unit,
    onSaveQueueAsPlaylist: () -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit = {},
    onToggleLike: (Song) -> Unit,
    onGoToAlbum: (Song) -> Unit,
    onGoToArtist: (Song) -> Unit = {},
    onTrackMoreClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    currentArtworkModifier: Modifier = Modifier
) {
    val accent = LocalAccentColor.current
    val view = LocalView.current

    val allEntries = userQueueEntries + contextQueueEntries + autoplayQueueEntries
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var lastTarget by remember { mutableStateOf<String?>(null) }
    val latestEntries by rememberUpdatedState(allEntries)
    val latestReorder by rememberUpdatedState(onReorderIds)
    val edge = with(LocalDensity.current) { 64.dp.toPx() }

    LaunchedEffect(allEntries) {
        selected = selected.intersect(allEntries.mapTo(hashSetOf()) { it.queueItem.queueItemId })
        if (draggingId != null && allEntries.none { it.queueItem.queueItemId == draggingId }) draggingId = null
    }

    fun reorderAtFinger() {
        val dragged = latestEntries.firstOrNull { it.queueItem.queueItemId == draggingId } ?: return
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            dragY >= item.offset && dragY <= item.offset + item.size && item.key != draggingId &&
                latestEntries.any { it.queueItem.queueItemId == item.key && it.queueItem.origin == dragged.queueItem.origin }
        }?.key as? String
        if (target != null && target != lastTarget) {
            lastTarget = target
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            latestReorder(dragged.queueItem.queueItemId, target)
        }
    }

    LaunchedEffect(draggingId) {
        while (draggingId != null) {
            val layout = listState.layoutInfo
            val delta = when {
                dragY < layout.viewportStartOffset + edge -> -12f
                dragY > layout.viewportEndOffset - edge -> 12f
                else -> 0f
            }
            if (delta != 0f) listState.scrollBy(delta)
            reorderAtFinger()
            delay(16)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Up next", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${allEntries.size} tracks | ${allEntries.sumOf { it.song.durationMs } / 60_000} min",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onToggleAutoplay) {
                        Icon(Icons.Default.AllInclusive, contentDescription = "Autoplay Toggle",
                            tint = if (isAutoplayEnabled) accent else PlayerColors.inactive)
                    }
                    IconButton(enabled = allEntries.isNotEmpty(), onClick = onSaveQueueAsPlaylist,
                        colors = IconButtonDefaults.iconButtonColors(disabledContentColor = PlayerColors.disabled)) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Save Queue as Playlist")
                    }
                    IconButton(enabled = allEntries.isNotEmpty(), onClick = onClearQueue,
                        colors = IconButtonDefaults.iconButtonColors(disabledContentColor = PlayerColors.disabled)) {
                        Icon(Icons.Default.ClearAll, contentDescription = "Clear upcoming queue")
                    }
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search queue") }, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { selecting = !selecting; selected = emptySet() }) {
                        Text(if (selecting) "Cancel" else "Select")
                    }
                    if (selecting) {
                        TextButton(enabled = selected.isNotEmpty(), onClick = { onMoveSelected(selected, true); selected = emptySet() }) { Text("Next") }
                        TextButton(enabled = selected.isNotEmpty(), onClick = { onMoveSelected(selected, false); selected = emptySet() }) { Text("End") }
                        TextButton(enabled = selected.isNotEmpty(), onClick = { onRemoveSelected(selected); selected = emptySet() }) { Text("Remove") }
                    }
                }
            }
        }
        currentSong?.let { song ->
            item {
                Text("Now Playing", style = MaterialTheme.typography.titleMedium, color = accent)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ArtworkImage(song.artworkUri, size = 48.dp, modifier = currentArtworkModifier, playerArtwork = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    EqualizerIndicator(isPlaying)
                }
                HorizontalDivider()
            }
        }

        for ((heading, entries) in listOf("Queue" to userQueueEntries, "Next from $contextSourceTitle" to contextQueueEntries,
            "Recommended next" to autoplayQueueEntries)) {
            val visibleEntries = entries.filter { query.isBlank() || it.song.title.contains(query, true) || it.song.artist.contains(query, true) }
            if (visibleEntries.isEmpty()) continue
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(heading, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (heading == "Recommended next") {
                        onRefreshRecommendations?.let { IconButton(onClick = it) { Icon(Icons.Default.Refresh, "Refresh recommendations") } }
                        IconButton(onClick = onClearRecommendations) { Icon(Icons.Default.ClearAll, "Clear recommendations") }
                    }
                }
            }
            itemsIndexed(visibleEntries, key = { _, entry -> entry.queueItem.queueItemId }) { index, entry ->
                val id = entry.queueItem.queueItemId
                val dragging = draggingId == id
                val dragState = rememberDraggableState { amount ->
                    if (draggingId == id) {
                        dragY += amount
                        reorderAtFinger()
                    }
                }
                val dragModifier = if (query.isBlank() && !selecting) Modifier.draggable(
                    state = dragState,
                    orientation = Orientation.Vertical,
                    startDragImmediately = true,
                    onDragStarted = {
                        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                        if (item != null) {
                            draggingId = id
                            dragY = item.offset + item.size / 2f
                            lastTarget = null
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    },
                    onDragStopped = { draggingId = null; lastTarget = null }
                ) else Modifier
                val toggleSelection = { selected = if (id in selected) selected - id else selected + id }
                QueueItemRow(
                    entry = entry,
                    modifier = Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                        if (dragging) {
                            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                            translationY = if (item != null) dragY - item.offset - item.size / 2f else 0f
                        }
                    }.then(if (dragging) Modifier else Modifier.animateItem()),
                    dragHandle = dragModifier,
                    selection = if (selecting) id in selected else null,
                    onSelect = toggleSelection,
                    onJumpTo = { if (selecting) toggleSelection() else onJumpTo(id) },
                    onRemove = { onRemove(id) },
                    onPlayNext = { onMoveSelected(setOf(id), true) },
                    onAddToQueue = { onMoveSelected(setOf(id), false) },
                    onToggleLike = { onToggleLike(entry.song) },
                    onGoToAlbum = { onGoToAlbum(entry.song) },
                    onGoToArtist = { onGoToArtist(entry.song) },
                    onExcludeTrack = if (entry.queueItem.origin == QueueOrigin.AUTOPLAY) { { onExcludeRecommendation(entry.song, false) } } else null,
                    onExcludeArtist = if (entry.queueItem.origin == QueueOrigin.AUTOPLAY && !entry.song.isOnline && entry.song.artist.isNotBlank()) {{ onExcludeRecommendation(entry.song, true) }} else null,
                    onMoveUp = if (index > 0) {{ onReorderIds(id, visibleEntries[index - 1].queueItem.queueItemId) }} else null,
                    onMoveDown = if (index < visibleEntries.lastIndex) {{ onReorderIds(id, visibleEntries[index + 1].queueItem.queueItemId) }} else null
                )
            }
        }

        if (history.isNotEmpty() && query.isBlank()) {
            item { Text("Recently Played in this Session", style = MaterialTheme.typography.titleMedium) }
            itemsIndexed(history.take(15)) { _, song ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ArtworkImage(song.artworkUri, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun QueueItemRow(
    entry: QueueEntryUi,
    modifier: Modifier = Modifier,
    dragHandle: Modifier = Modifier,
    selection: Boolean? = null,
    onSelect: () -> Unit = {},
    onJumpTo: () -> Unit,
    onRemove: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit = {},
    onToggleLike: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit = {},
    onExcludeTrack: (() -> Unit)? = null,
    onExcludeArtist: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null
) {
    val view = LocalView.current
    var showMenu by remember { mutableStateOf(false) }
    SwipeActionRow(
        enabled = selection == null,
        onRight = null,
        onLeft = onRemove,
        modifier = modifier,
        removal = true
    ) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onJumpTo() }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selection != null) Checkbox(checked = selection, onCheckedChange = { onSelect() })
        else Icon(
            imageVector = Icons.Default.DragHandle,
            contentDescription = "Reorder handle",
            tint = PlayerColors.inactive,
            modifier = Modifier.size(44.dp).then(dragHandle).padding(10.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        ArtworkImage(artworkUri = entry.song.artworkUri, size = 44.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.song.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = entry.song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Quick remove button
        IconButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRemove()
            }
        ) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Remove",
                tint = PlayerColors.inactive,
                modifier = Modifier.size(20.dp)
            )
        }

        // 3-dot menu with all 6 options
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Options",
                    tint = PlayerColors.inactive,
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Play Next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Move to end") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onAddToQueue()
                    }
                )
                onMoveUp?.let { move -> DropdownMenuItem(text = { Text("Move up") }, onClick = { showMenu = false; move() }) }
                onMoveDown?.let { move -> DropdownMenuItem(text = { Text("Move down") }, onClick = { showMenu = false; move() }) }
                DropdownMenuItem(
                    text = { Text(if (entry.song.isLiked) "Remove from Liked" else "Save to Liked") },
                    leadingIcon = {
                        Icon(
                            if (entry.song.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        showMenu = false
                        onToggleLike()
                    }
                )
                if (!entry.song.isOnline) DropdownMenuItem(
                    text = { Text("Go to Artist") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onGoToArtist()
                    }
                )
                if (!entry.song.isOnline) DropdownMenuItem(
                    text = { Text("Go to Album") },
                    leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onGoToAlbum()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Remove from Queue") },
                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onRemove()
                    }
                )
                if (onExcludeTrack != null) {
                    DropdownMenuItem(
                        text = { Text("Don’t recommend this song") },
                        onClick = {
                            showMenu = false
                            onExcludeTrack()
                        }
                    )
                }
                if (onExcludeArtist != null) {
                    DropdownMenuItem(
                        text = { Text("Don’t recommend this artist") },
                        onClick = {
                            showMenu = false
                            onExcludeArtist()
                        }
                    )
                }
            }
        }
    }
    }
}
