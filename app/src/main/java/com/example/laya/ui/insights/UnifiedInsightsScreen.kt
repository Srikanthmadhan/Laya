package com.example.laya.ui.insights

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.UnifiedRankedItem
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.harmonyAccent

@Composable
fun UnifiedInsightsScreen(
    viewModel: UnifiedInsightsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    onCreateRecap: (() -> Unit)? = null
) {
    val range by viewModel.range.collectAsState()
    val report by viewModel.report.collectAsState()
    val status by viewModel.status.collectAsState()
    val accent = LocalAccentColor.current
    val offlineLegendColor = harmonyAccent(online = false)
    val onlineLegendColor = harmonyAccent(online = true)
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    val exporting by viewModel.exporting.collectAsState()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.exportHistory(result.data?.data)
    }

    if (exportOpen && report != null) {
        AnalyticsExportDialog(checkNotNull(report), onClose = { exportOpen = false }) { options ->
            viewModel.prepareExport(options)
            exportOpen = false
            exportLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = options.format.mime
                putExtra(Intent.EXTRA_TITLE, "laya-insights-${options.start}-${options.end}.${options.format.extension}")
            })
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                "Unified Insights",
                style = MaterialTheme.typography.displayMedium.copy(fontSize = 26.sp),
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportOpen = true }, enabled = report != null && !exporting) {
                    Text(if (exporting) "Exporting..." else "Export analytics")
                }
                onCreateRecap?.let { openRecap ->
                    Button(onClick = openRecap) { Text("Create Recap") }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot("Offline", offlineLegendColor)
                LegendDot("Online", onlineLegendColor)
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(UnifiedInsightsRange.entries) { option ->
                    FilterChip(
                        selected = range == option,
                        onClick = { viewModel.setRange(option) },
                        label = { Text(option.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
            }
        }

        val data = report
        if (data == null) {
            item {
                if (status == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Loading listening analytics...")
                } else {
                    TextButton(onClick = viewModel::refresh) { Text("Retry") }
                }
            }
        } else if (data.totalListeningMs == 0L && data.totalPlays == 0) {
            item {
                EmptyStateView(
                    title = "No Combined Listening Data",
                    subtitle = "Play local or online tracks to unlock unified statistics, streaks and transport splits.",
                    modifier = Modifier.padding(top = 24.dp)
                )
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = data.shareableRecap
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${data.totalListeningMs / 60_000L} min • ${data.totalPlays} plays • ${data.uniqueTracks} tracks • ${data.uniqueArtists} artists",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        val total = data.totalListeningMs.coerceAtLeast(1L).toFloat()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Offline: ${data.offlineListeningMs / 60_000L}m", style = MaterialTheme.typography.bodySmall)
                            Text("Online: ${data.onlineListeningMs / 60_000L}m", style = MaterialTheme.typography.bodySmall)
                        }
                        LinearProgressIndicator(
                            progress = { (data.onlineListeningMs / total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = onlineLegendColor,
                            trackColor = offlineLegendColor.copy(alpha = 0.45f)
                        )
                        Text(
                            "Transport — Local: ${data.transportSplit.localMs / 60_000L}m • Streamed: ${data.transportSplit.streamedMs / 60_000L}m • Downloaded: ${data.transportSplit.downloadedMs / 60_000L}m",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Streaks — Current: ${data.currentStreakDays}d • Longest: ${data.longestStreakDays}d • Discovery: ${data.firstTimeTracks} new / ${data.repeatedTracks} replayed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (data.summaryBullets.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            data.summaryBullets.forEach { bullet ->
                                Text("• $bullet", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            if (data.recommendationSummary.impressions > 0) {
                val rec = data.recommendationSummary
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Resonance Outcomes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Impressions: ${rec.impressions} • Accepted: ${rec.acceptedPlays} • Completed: ${rec.completions} • Skips: ${rec.skips}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            rec.acceptanceRate?.let { rate ->
                                Text("Acceptance rate: ${(rate * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = accent)
                            }
                        }
                    }
                }
            }

            if (data.topTracks.isNotEmpty()) {
                item { Text("Top Tracks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.topTracks.take(5), key = { "track:${it.key}" }) { item ->
                    RankedRow(item)
                }
            }

            if (data.topArtists.isNotEmpty()) {
                item { Text("Top Artists", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.topArtists.take(5), key = { "artist:${it.key}" }) { item ->
                    RankedRow(item)
                }
            }

            if (data.topAlbums.isNotEmpty()) {
                item { Text("Top Albums", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.topAlbums.take(5), key = { "album:${it.key}" }) { item ->
                    RankedRow(item)
                }
            }

            if (data.knownLanguages.isNotEmpty() || data.knownGenres.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Known Metadata", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (data.knownLanguages.isNotEmpty()) {
                                Text(
                                    "Languages: " + data.knownLanguages.entries.sortedByDescending { it.value }.take(4)
                                        .joinToString(", ") { "${it.key} (${it.value / 60_000L}m)" },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (data.knownGenres.isNotEmpty()) {
                                Text(
                                    "Genres: " + data.knownGenres.entries.sortedByDescending { it.value }.take(4)
                                        .joinToString(", ") { "${it.key} (${it.value / 60_000L}m)" },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, data.shareableRecap)
                            }
                            context.startActivity(Intent.createChooser(send, "Share LAYA Recap"))
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Share Recap") }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { confirmClear = true }) {
                    Text("Clear listening history")
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear listening history?") },
            text = { Text("Deletes recorded offline, online and Resonance play events. Playlists and favourites remain intact.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearHistory()
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun RankedRow(item: UnifiedRankedItem) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(item.artworkUri, size = 44.dp, shape = RoundedCornerShape(8.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${item.listenedMs / 60_000L}m • ${item.plays}x", style = MaterialTheme.typography.labelSmall)
    }
}
