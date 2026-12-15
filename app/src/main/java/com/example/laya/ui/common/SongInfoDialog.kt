package com.example.laya.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.AudioMetadata
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.AudioMetadataExtractor

@Composable
fun SongInfoDialog(
    song: Song?,
    extractor: AudioMetadataExtractor,
    onDismiss: () -> Unit
) {
    if (song == null) return
    var metadata by remember { mutableStateOf(AudioMetadata()) }

    LaunchedEffect(song) {
        metadata = extractor.extract(song)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = "Song & Audio Info",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                InfoRow("Title", song.title)
                InfoRow("Artist", song.artist)
                InfoRow("Album", song.album)
                InfoRow("Duration", formatDuration(song.durationMs))
                InfoRow("Codec / Format", metadata.codec)
                if (metadata.bitrateKbps > 0) {
                    InfoRow("Bitrate", "${metadata.bitrateKbps} kbps")
                }
                if (metadata.sampleRateHz > 0) {
                    InfoRow("Sample Rate", "${metadata.sampleRateHz} Hz")
                }
                if (metadata.bitDepth > 0) {
                    InfoRow("Bit Depth", "${metadata.bitDepth}-bit")
                }
                InfoRow("Channels", if (metadata.channels == 1) "Mono (1 ch)" else "Stereo (2 ch)")
                if (song.size > 0) {
                    InfoRow("File Size", "%.2f MB".format(song.size / (1024f * 1024f)))
                }
                if (song.path.isNotEmpty()) {
                    InfoRow("Location", song.path)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}
