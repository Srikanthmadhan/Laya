package com.example.laya.ui.queue

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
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
    modifier: Modifier = Modifier
) {
    val accent = LocalAccentColor.current
    val view = LocalView.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Actions row: Title + Autoplay toggle + Save + Clear
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Up next",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleAutoplay()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.AllInclusive,
                            contentDescription = if (currentSong?.isOnline == true) "Online autoplay" else "Autoplay Toggle",
                            tint = if (isAutoplayEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        enabled = currentSong?.isOnline == true ||
                            userQueueEntries.isNotEmpty() || contextQueueEntries.isNotEmpty(),
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSaveQueueAsPlaylist()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = "Save Queue as Playlist",
                            tint = accent
                        )
                    }

                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onClearQueue()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.ClearAll,
                            contentDescription = "Clear User Queue",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Section 1: NOW PLAYING
        if (currentSong != null) {
            item {
                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(artworkUri = currentSong.artworkUri, size = 48.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentSong.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${currentSong.artist} • ${currentSong.album}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    EqualizerIndicator(isPlaying = isPlaying)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }
        }

        // Section 2: NEXT IN QUEUE (User Queue - Plays First)
        if (userQueueEntries.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Manually queued",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
            }

            itemsIndexed(
                items = userQueueEntries,
                key = { _, entry -> entry.queueItem.queueItemId }
            ) { index, entry ->
                QueueItemRow(
                    entry = entry,
                    modifier = Modifier.animateItem(),
                    onJumpTo = { onJumpTo(entry.queueItem.queueItemId) },
                    onRemove = { onRemove(entry.queueItem.queueItemId) },
                    onPlayNext = { onPlayNext(entry.song) },
                    onAddToQueue = { onAddToQueue(entry.song) },
                    onToggleLike = { onToggleLike(entry.song) },
                    onGoToAlbum = { onGoToAlbum(entry.song) },
                    onGoToArtist = { onGoToArtist(entry.song) },
                    onMoveUp = if (index > 0) { { onReorder(QueueOrigin.USER, index, index - 1) } } else null,
                    onMoveDown = if (index < userQueueEntries.lastIndex) { { onReorder(QueueOrigin.USER, index, index + 1) } } else null
                )
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }
        }

        // Section 3: NEXT FROM <SOURCE> (Context Queue)
        if (contextQueueEntries.isNotEmpty()) {
            item {
                Text(
                    text = "Next from $contextSourceTitle",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
            }

            itemsIndexed(
                items = contextQueueEntries,
                key = { _, entry -> entry.queueItem.queueItemId }
            ) { index, entry ->
                QueueItemRow(
                    entry = entry,
                    modifier = Modifier.animateItem(),
                    onJumpTo = { onJumpTo(entry.queueItem.queueItemId) },
                    onRemove = { onRemove(entry.queueItem.queueItemId) },
                    onPlayNext = { onPlayNext(entry.song) },
                    onAddToQueue = { onAddToQueue(entry.song) },
                    onToggleLike = { onToggleLike(entry.song) },
                    onGoToAlbum = { onGoToAlbum(entry.song) },
                    onGoToArtist = { onGoToArtist(entry.song) },
                    onMoveUp = if (index > 0) { { onReorder(QueueOrigin.CONTEXT, index, index - 1) } } else null,
                    onMoveDown = if (index < contextQueueEntries.lastIndex) { { onReorder(QueueOrigin.CONTEXT, index, index + 1) } } else null
                )
            }
        }

        // Section 4: AUTOPLAY SUGGESTIONS
        if (isAutoplayEnabled && currentSong != null &&
            (onRefreshRecommendations != null || (currentSong.isOnline && autoplayQueueEntries.isNotEmpty()))
        ) {
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AllInclusive,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Recommended next",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (onRefreshRecommendations != null) IconButton(onClick = onRefreshRecommendations) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh recommendations")
                    }
                    if (autoplayQueueEntries.isNotEmpty()) {
                        IconButton(onClick = onClearRecommendations) {
                            Icon(Icons.Default.ClearAll, contentDescription = "Clear recommendations")
                        }
                    }
                }
            }

            itemsIndexed(
                items = autoplayQueueEntries,
                key = { _, entry -> entry.queueItem.queueItemId }
            ) { index, entry ->
                QueueItemRow(
                    entry = entry,
                    modifier = Modifier.animateItem(),
                    onJumpTo = { onJumpTo(entry.queueItem.queueItemId) },
                    onRemove = { onRemove(entry.queueItem.queueItemId) },
                    onPlayNext = { onPlayNext(entry.song) },
                    onAddToQueue = { onAddToQueue(entry.song) },
                    onToggleLike = { onToggleLike(entry.song) },
                    onGoToAlbum = { onGoToAlbum(entry.song) },
                    onGoToArtist = { onGoToArtist(entry.song) },
                    onExcludeTrack = { onExcludeRecommendation(entry.song, false) },
                    onExcludeArtist = { onExcludeRecommendation(entry.song, true) }.takeUnless { entry.song.artist.isBlank() || entry.song.isOnline },
                    onMoveUp = null,
                    onMoveDown = null
                )
            }
        }

        // Section 5: QUEUE HISTORY
        if (history.isNotEmpty()) {
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "Recently Played in this Session",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
            }

            itemsIndexed(history.take(15)) { _, song ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(artworkUri = song.artworkUri, size = 40.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(120.dp))
        }
    }
}

@Composable
fun QueueItemRow(
    entry: QueueEntryUi,
    modifier: Modifier = Modifier,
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
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isPressed) 1.02f else 1.0f, label = "queue_row_scale")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .clickable { onJumpTo() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Drag Handle (Apple Music style)
        Icon(
            imageVector = Icons.Default.DragHandle,
            contentDescription = "Reorder handle",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
                .size(24.dp)
                .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    isPressed = true
                    if (onMoveDown != null) onMoveDown() else onMoveUp?.invoke()
                    view.postDelayed({ isPressed = false }, 250L)
                }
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }

        // 3-dot menu with all 6 options
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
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
                    text = { Text("Add to Queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onAddToQueue()
                    }
                )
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
