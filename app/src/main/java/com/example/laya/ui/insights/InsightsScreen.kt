package com.example.laya.ui.insights

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.data.repository.DayHourHeatmap
import com.example.laya.data.repository.InsightsRange
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.common.formatDuration
import com.example.laya.ui.theme.LocalAccentColor

@Composable
fun InsightsScreen(
    viewModel: InsightsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    applyStatusBarPadding: Boolean = true
) {
    val selectedRange by viewModel.selectedRange.collectAsState()
    val insights by viewModel.insights.collectAsState()
    val history by viewModel.fullHistory.collectAsState()
    val historyQuery by viewModel.historySearchQuery.collectAsState()

    val accent = LocalAccentColor.current
    val view = LocalView.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Title
        item {
            Text(
                text = "Listening Insights",
                style = MaterialTheme.typography.displayMedium.copy(fontSize = 28.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Range Selector Chips (Week, Month, Year, All time)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InsightsRange.entries.forEach { range ->
                    val selected = selectedRange == range
                    FilterChip(
                        selected = selected,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.setRange(range)
                        },
                        label = { Text(range.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = MaterialTheme.colorScheme.background
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
                }
            }
        }

        if (insights == null || insights?.totalPlays == 0) {
            item {
                EmptyStateView(
                    title = "No Listening Data Yet",
                    subtitle = "Play songs for at least 30 seconds to record your listening stats and unlock analytics.",
                    modifier = Modifier.padding(top = 40.dp)
                )
            }
        } else {
            val data = insights!!

            // Overview Metric Tiles (2x2 Grid)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            icon = Icons.Default.Schedule,
                            label = "Listening Time",
                            value = formatListeningTime(data.totalListeningMs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            icon = Icons.Default.MusicNote,
                            label = "Total Plays",
                            value = "${data.totalPlays}",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            icon = Icons.Default.LocalFireDepartment,
                            label = "Current Streak",
                            value = "${data.currentStreakDays} days",
                            accentTint = accent,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            icon = Icons.Default.BarChart,
                            label = "Unique Songs",
                            value = "${data.uniqueSongsCount}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Completion vs Skip Rate
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Listening Behavior", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Completion Rate: ${(data.completionRate * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                            Text("Skip Rate: ${(data.skipRate * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { data.completionRate },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = accent,
                            trackColor = Color(0xFF333333)
                        )
                    }
                }
            }

            // Auto-Generated Text Insights
            if (data.textInsights.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Personalized Insights", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            data.textInsights.forEach { insight ->
                                Text(
                                    text = "• $insight",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Day-Hour Heatmap (Canvas drawn in monochrome style)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Day-Hour Listening Heatmap", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Intensity across days of week and hours of day", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(14.dp))

                        HeatmapCanvas(
                            heatmap = data.dayHourHeatmap,
                            accentColor = accent,
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        )
                    }
                }
            }

            // Taste Evolution Timeline
            if (data.evolutionTimeline.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Music-Taste Evolution", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(10.dp))
                            data.evolutionTimeline.forEach { period ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(period.periodLabel, fontWeight = FontWeight.Bold, color = accent, fontSize = 13.sp)
                                        Text("${period.topArtist} • ${period.topGenre}", style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Text("${period.playCount} plays", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Top Songs
            if (data.topSongs.isNotEmpty()) {
                item {
                    Text("Top Songs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }

                items(data.topSongs) { stat ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stat.songTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stat.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${stat.playCount} plays", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = accent)
                    }
                }
            }

            // Listening History Section with search
            item {
                Spacer(modifier = Modifier.height(12.dp))
                Text("Listening History", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = historyQuery,
                    onValueChange = { viewModel.historySearchQuery.value = it },
                    placeholder = { Text("Search history...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
            }

            val filteredHistory = if (historyQuery.isBlank()) history else {
                history.filter {
                    it.songTitle.contains(historyQuery, ignoreCase = true) || it.artist.contains(historyQuery, ignoreCase = true)
                }
            }

            items(filteredHistory.take(20)) { event ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(event.songTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(event.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        text = if (event.isCompleted) "Completed" else "Listened ${formatDuration(event.listenedMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (event.isCompleted) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun MetricCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentTint: Color? = null
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentTint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun HeatmapCanvas(
    heatmap: DayHourHeatmap,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val days = 7
        val hours = 24
        val maxVal = heatmap.grid.maxOfOrNull { it.maxOrNull() ?: 1 } ?: 1
        val safeMax = if (maxVal <= 0) 1 else maxVal

        val cellWidth = (size.width / hours) - 2f
        val cellHeight = (size.height / days) - 2f

        for (d in 0 until days) {
            for (h in 0 until hours) {
                val value = heatmap.grid[d][h]
                val alpha = if (value == 0) 0.08f else (0.2f + 0.8f * (value.toFloat() / safeMax.toFloat())).coerceIn(0.2f, 1f)

                val x = h * (cellWidth + 2f)
                val y = d * (cellHeight + 2f)

                drawRoundRect(
                    color = if (value > 0) accentColor.copy(alpha = alpha) else Color(0xFF282828),
                    topLeft = Offset(x, y),
                    size = Size(cellWidth, cellHeight),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
        }
    }
}

fun formatListeningTime(ms: Long): String {
    val totalSec = ms / 1000
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
