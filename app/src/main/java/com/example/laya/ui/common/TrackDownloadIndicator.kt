package com.example.laya.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.OnlineDownloadRecord
import com.example.laya.playback.download.OnlineDownloadStatus
import java.util.Locale

@Composable
internal fun TrackDownloadButton(
    song: Song,
    record: OnlineDownloadRecord?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) = TrackDownloadStatusButton(
    song = song,
    status = record?.status,
    progressFraction = record?.progressFraction,
    onDownload = onDownload,
    onCancel = onCancel,
    onRetry = onRetry,
    onRemove = onRemove,
    modifier = modifier
)

@Composable
fun TrackDownloadStatusButton(
    song: Song,
    status: OnlineDownloadStatus?,
    progressFraction: Float?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!song.isDownloadPermitted()) return
    IconButton(
        onClick = {
            when (status) {
                OnlineDownloadStatus.QUEUED, OnlineDownloadStatus.DOWNLOADING -> onCancel()
                OnlineDownloadStatus.COMPLETED -> onRemove()
                OnlineDownloadStatus.FAILED -> onRetry()
                null, OnlineDownloadStatus.CANCELLED -> onDownload()
            }
        },
        modifier = modifier
    ) {
        when (status) {
            OnlineDownloadStatus.QUEUED, OnlineDownloadStatus.DOWNLOADING -> {
                Box(contentAlignment = Alignment.Center) {
                    if (progressFraction != null) {
                        CircularProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp
                        )
                    }
                }
            }
            OnlineDownloadStatus.COMPLETED -> {
                Icon(
                    imageVector = Icons.Default.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            OnlineDownloadStatus.FAILED -> {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Retry download",
                    tint = MaterialTheme.colorScheme.error
                )
            }
            null, OnlineDownloadStatus.CANCELLED -> {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Download",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

internal fun formatBytesSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.ROOT, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.ROOT, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.ROOT, "%.2f GB", gb)
}
