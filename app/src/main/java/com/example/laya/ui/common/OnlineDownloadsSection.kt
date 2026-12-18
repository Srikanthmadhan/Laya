package com.example.laya.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.OnlineDownloadRecord
import com.example.laya.playback.download.OnlineDownloadStatus
import com.example.laya.playback.download.OnlineDownloadStore

/**
 * Shared Downloads section used inside both OnlineScreen (Library -> Downloads)
 * and LibraryScreen (Downloads tab) so active, failed, and completed downloads stay in sync.
 */
internal fun LazyListScope.onlineDownloadsContent(
    records: Map<String, OnlineDownloadRecord>,
    wifiOnly: Boolean,
    onToggleWifiOnly: (Boolean) -> Unit,
    selectingForDelete: Boolean,
    selectedKeys: Set<String>,
    onToggleSelectMode: () -> Unit,
    onToggleSelectKey: (String) -> Unit,
    onDeleteSelected: (Set<String>) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onPlaySong: (Song) -> Unit,
    onPlayAll: (List<Song>) -> Unit,
    songMenu: @androidx.compose.runtime.Composable (Song, () -> Unit) -> Unit
) {
    val active = records.values.filter {
        it.status == OnlineDownloadStatus.QUEUED || it.status == OnlineDownloadStatus.DOWNLOADING
    }.sortedByDescending { it.addedAt }
    val failed = records.values.filter { it.status == OnlineDownloadStatus.FAILED }
        .sortedByDescending { it.updatedAt }
    val completed = records.values.filter { it.status == OnlineDownloadStatus.COMPLETED }
        .mapNotNull { rec -> rec.toDomainSong()?.let { rec to it } }
        .sortedByDescending { it.first.addedAt }
    val totalStorageBytes = OnlineDownloadStore.totalStorageBytes(records)

    item(key = "downloads-header-card") {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Downloads", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${completed.size} song(s) · ${formatBytesSize(totalStorageBytes)} used",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (completed.isNotEmpty()) {
                        OutlinedButton(onClick = { onPlayAll(completed.map { it.second }) }) {
                            Text("Play all")
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Wi-Fi only downloads", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = wifiOnly, onCheckedChange = onToggleWifiOnly)
                }
                if (completed.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onToggleSelectMode) {
                            Text(if (selectingForDelete) "Done" else "Select to delete")
                        }
                        if (selectingForDelete && selectedKeys.isNotEmpty()) {
                            Button(onClick = { onDeleteSelected(selectedKeys) }) {
                                Text("Delete (${selectedKeys.size})")
                            }
                        }
                    }
                }
            }
        }
    }

    if (active.isNotEmpty()) {
        item(key = "downloads-active-heading") {
            Text(
                "Active downloads (${active.size})",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        items(active, key = { "active-${it.catalogueKey}" }) { rec ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rec.song.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            val sizeLabel = buildString {
                                append(if (rec.status == OnlineDownloadStatus.QUEUED) "Waiting" else "Downloading")
                                if (rec.downloadedBytes > 0) append(" · ${formatBytesSize(rec.downloadedBytes)}")
                                if (rec.totalBytes > 0) append(" / ${formatBytesSize(rec.totalBytes)}")
                            }
                            Text(sizeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onCancelDownload(rec.catalogueKey) }) { Text("Cancel") }
                    }
                    val fraction = rec.progressFraction
                    if (fraction != null) {
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    if (failed.isNotEmpty()) {
        item(key = "downloads-failed-heading") {
            Text(
                "Failed downloads (${failed.size})",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error
            )
        }
        items(failed, key = { "failed-${it.catalogueKey}" }) { rec ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(rec.song.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(
                            rec.errorMessage ?: "Download failed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2
                        )
                    }
                    IconButton(onClick = { onRetryDownload(rec.catalogueKey) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Retry download")
                    }
                    IconButton(onClick = { onDeleteDownload(rec.catalogueKey) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove failed download")
                    }
                }
            }
        }
    }

    if (completed.isEmpty() && active.isEmpty() && failed.isEmpty()) {
        item(key = "downloads-empty") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp)) {
                Text("No downloaded online songs yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Download songs, albums or playlists from Online Music to listen without internet access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    } else if (completed.isNotEmpty()) {
        item(key = "downloads-completed-heading") {
            Text(
                "Downloaded songs (${completed.size})",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        items(completed, key = { "dl-${it.first.catalogueKey}" }) { (rec, song) ->
            if (selectingForDelete) {
                val checked = rec.catalogueKey in selectedKeys
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = checked, onCheckedChange = { onToggleSelectKey(rec.catalogueKey) })
                    ArtworkImage(song.artworkUri, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${song.artist} · ${formatBytesSize(rec.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = { onToggleSelectKey(rec.catalogueKey) }) {
                        Icon(if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, contentDescription = "Select")
                    }
                }
            } else {
                songMenu(song) { onPlaySong(song) }
            }
        }
    }
}
