package com.example.laya.ui.common

import android.content.Context
import android.content.Intent
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.ui.theme.LocalAccentColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenuSheet(
    song: Song?,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onAddLyrics: () -> Unit,
    onRemoveLyrics: () -> Unit,
    onDownload: () -> Unit,
    downloadStatus: com.example.laya.playback.download.OnlineDownloadStatus? = null,
    onShowSongInfo: () -> Unit,
    onWhyThisSong: (() -> Unit)? = null,
    onNotInterested: (() -> Unit)? = null,
    onMoreLikeThis: (() -> Unit)? = null,
    onRestoreRecommendation: (() -> Unit)? = null,
    onPlayNow: (() -> Unit)? = null,
    onRadio: (() -> Unit)? = null
) {
    if (song == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val view = LocalView.current
    val accent = LocalAccentColor.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(artworkUri = song.artworkUri, size = 52.dp)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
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
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
            )

            if (onPlayNow != null && song.isAvailable) TrackMenuItem(
                icon = Icons.Default.PlayArrow,
                title = "Play Now",
                onClick = { onPlayNow(); onDismiss() }
            )

            TrackMenuItem(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = "Play Next",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onPlayNext()
                    onDismiss()
                }
            )

            TrackMenuItem(
                icon = Icons.Default.Queue,
                title = "Add to Queue",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAddToQueue()
                    onDismiss()
                }
            )

            TrackMenuItem(
                icon = if (song.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                title = if (song.isLiked) "Remove from Liked Songs" else "Save to Liked Songs",
                iconTint = if (song.isLiked) accent else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onToggleLike()
                    onDismiss()
                }
            )

            TrackMenuItem(
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                title = "Add to Playlist",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAddToPlaylist()
                    onDismiss()
                }
            )

            TrackMenuItem(
                icon = Icons.Default.Album,
                title = "Go to Album",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onGoToAlbum(song.album)
                    onDismiss()
                }
            )

            TrackMenuItem(
                icon = Icons.Default.Person,
                title = "Go to Artist",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onGoToArtist(song.artist)
                    onDismiss()
                }
            )

            if (!song.isOnline) {
                TrackMenuItem(
                    icon = Icons.Default.Subtitles,
                    title = "Add / Replace Lyrics (.lrc / .txt)",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onAddLyrics()
                        onDismiss()
                    }
                )
            }

            TrackMenuItem(
                icon = Icons.Outlined.Delete,
                title = "Remove Lyrics",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onRemoveLyrics()
                    onDismiss()
                }
            )

            if (song.isOnline && song.isDownloadPermitted()) {
                val label = when (downloadStatus) {
                    com.example.laya.playback.download.OnlineDownloadStatus.QUEUED,
                    com.example.laya.playback.download.OnlineDownloadStatus.DOWNLOADING -> "Cancel Download"
                    com.example.laya.playback.download.OnlineDownloadStatus.COMPLETED -> "Remove Download"
                    com.example.laya.playback.download.OnlineDownloadStatus.FAILED -> "Retry Download"
                    null, com.example.laya.playback.download.OnlineDownloadStatus.CANCELLED -> "Download for Offline"
                }
                TrackMenuItem(
                    icon = Icons.Default.Download,
                    title = label,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onDownload()
                        onDismiss()
                    }
                )
            }

            TrackMenuItem(
                icon = Icons.Default.Share,
                title = "Share Song",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, song.title)
                        putExtra(Intent.EXTRA_TEXT, "Listening to \"${song.title}\" by ${song.artist} on LAYA")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Song"))
                    onDismiss()
                }
            )

            if (onWhyThisSong != null) {
                TrackMenuItem(
                    icon = Icons.Default.Info,
                    title = "Why this song?",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onWhyThisSong()
                        onDismiss()
                    }
                )
            }

            if (onRadio != null && song.isAvailable) TrackMenuItem(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = "Start song radio",
                onClick = { onRadio(); onDismiss() }
            )

            if (onMoreLikeThis != null) {
                TrackMenuItem(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    title = "More like this",
                    onClick = {
                        onMoreLikeThis()
                        onDismiss()
                    }
                )
            }

            if (onNotInterested != null) {
                TrackMenuItem(
                    icon = Icons.Outlined.Delete,
                    title = "Not interested",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onNotInterested()
                        onDismiss()
                    }
                )
            }

            if (onRestoreRecommendation != null) {
                TrackMenuItem(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    title = "Restore recommendations",
                    onClick = {
                        onRestoreRecommendation()
                        onDismiss()
                    }
                )
            }

            TrackMenuItem(
                icon = Icons.Default.Info,
                title = "Song Info",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onShowSongInfo()
                    onDismiss()
                }
            )
        }
    }
}

@Composable
fun TrackMenuItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
