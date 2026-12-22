package com.example.laya.ui.common

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.domain.model.Song
import com.example.laya.ui.theme.LocalAccentColor

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    song: Song,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    hasLyrics: Boolean = false,
    detail: String = "",
    trailingAction: (@Composable () -> Unit)? = null,
    highlighted: Boolean = false
) {
    val accent = LocalAccentColor.current
    val view = LocalView.current
    val isEnabled = song.isAvailable
    val swipeAction = LocalSongSwipeAction.current
    val effectiveDetail = if (isEnabled) detail else listOf("Unavailable", detail).filter(String::isNotBlank).joinToString(" \u00B7 ")

    SwipeActionRow(
        enabled = isEnabled && swipeAction != null,
        onRight = swipeAction?.let { action -> { action(song, true) } },
        onLeft = swipeAction?.let { action -> { action(song, false) } },
        modifier = modifier
    ) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (highlighted) accent.copy(alpha = .12f) else androidx.compose.ui.graphics.Color.Transparent)
            .alpha(if (isEnabled) 1f else 0.45f)
            .combinedClickable(
                enabled = isEnabled,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onClick()
                },
                onLongClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onMoreClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (index != null) {
            Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                if (isCurrentSong) {
                    EqualizerIndicator(isPlaying = isPlaying)
                } else {
                    Text(
                        text = "$index",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                ArtworkImage(artworkUri = song.artworkUri, size = 48.dp)
                if (isCurrentSong) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EqualizerIndicator(isPlaying = isPlaying)
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrentSong || highlighted) accent else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isCurrentSong) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${song.artist} • ${song.album}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (effectiveDetail.isNotBlank()) {
                Text(
                    text = effectiveDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasLyrics) {
                Icon(
                    imageVector = Icons.Outlined.Subtitles,
                    contentDescription = "Has Lyrics",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(16.dp).padding(end = 4.dp)
                )
            }

            if (song.isLiked) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = "Liked",
                    tint = accent,
                    modifier = Modifier.size(16.dp).padding(end = 4.dp)
                )
            }

            trailingAction?.invoke()

            IconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onMoreClick()
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Song options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    }
}
