package com.example.laya.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.laya.data.repository.UnifiedCalendarDay
import com.example.laya.data.repository.UnifiedInsightsReport
import com.example.laya.ui.common.ArtworkImage
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun MemoriesCalendar(
    month: YearMonth,
    report: UnifiedInsightsReport?,
    onMonthChange: (YearMonth) -> Unit,
    onExport: (Boolean) -> Unit,
    exporting: Boolean
) {
    var artworkMode by remember { mutableStateOf(true) }
    var selected by remember(month, report?.filter) { mutableStateOf<LocalDate?>(null) }
    val days = report?.calendarDays.orEmpty()
    val accent = MaterialTheme.colorScheme.primary
    val peak = days.values.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Laya Memories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onExport(artworkMode) }, enabled = report != null && !exporting) { Text("Export PNG") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(artworkMode, { artworkMode = true }, label = { Text("Artwork Calendar") })
            FilterChip(!artworkMode, { artworkMode = false }, label = { Text("Heatmap") })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onMonthChange(month.minusYears(1)) }) { Text("−1 yr") }
            IconButton(onClick = { onMonthChange(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous month") }
            Text(month.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ROOT)), fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { onMonthChange(month.plusMonths(1)) }, enabled = month < YearMonth.now()) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next month")
            }
            TextButton(onClick = { onMonthChange(month.plusYears(1)) }, enabled = month.plusYears(1) <= YearMonth.now()) { Text("+1 yr") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.labelSmall) }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = ((maxWidth - 24.dp) / 7).coerceAtMost(130.dp)
            val offset = month.atDay(1).dayOfWeek.value - 1
            val weeks = (offset + month.lengthOfMonth() + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(weeks) { week ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(7) { weekday ->
                            val number = week * 7 + weekday - offset + 1
                            val date = if (number in 1..month.lengthOfMonth()) month.atDay(number) else null
                            val detail = days[date]
                            val intensity = (detail?.listenedMs ?: 0L).toFloat() / peak
                            val color = if (!artworkMode && intensity > 0f) accent.copy(alpha = .15f + .85f * intensity)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)
                            Box(Modifier.weight(1f).height(cell), contentAlignment = Alignment.Center) {
                                if (date != null) {
                                    Box(Modifier.fillMaxWidth().height(cell).clip(RoundedCornerShape(8.dp))
                                        .background(color).clickable { selected = date }.semantics {
                                            contentDescription = "$date, ${(detail?.listenedMs ?: 0) / 60_000} minutes"
                                        }) {
                                        if (artworkMode && detail?.artworkUri != null) {
                                            ArtworkImage(detail.artworkUri, size = cell, shape = RoundedCornerShape(8.dp))
                                        }
                                        Text(number.toString(), modifier = Modifier.align(Alignment.TopStart)
                                            .padding(3.dp).clip(RoundedCornerShape(4.dp))
                                            .background(if (artworkMode) Color.Black.copy(alpha = .7f) else Color.Transparent)
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                            color = if (artworkMode) Color.White else if (intensity > .55f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!artworkMode) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("No activity", style = MaterialTheme.typography.labelSmall)
            listOf(.15f, .35f, .6f, 1f).forEach { alpha ->
                Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(3.dp)).background(accent.copy(alpha = alpha)))
            }
            Text("Most active", style = MaterialTheme.typography.labelSmall)
        }
    }
    selected?.let { date ->
        val detail = days[date]
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(date.toString()) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${(detail?.listenedMs ?: 0L) / 60_000} min · ${detail?.plays ?: 0} plays")
                if (detail != null) {
                    DayRanking("Songs", detail.tracks)
                    DayRanking("Artists", detail.artists)
                    DayRanking("Albums", detail.albums)
                }
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Done") } })
    }
}

@Composable
private fun DayRanking(label: String, ranked: List<com.example.laya.data.repository.UnifiedRankedItem>) {
    if (ranked.isEmpty()) return
    Text(label, fontWeight = FontWeight.Bold)
    ranked.take(3).forEach { entry ->
        Text("${entry.title} · ${entry.listenedMs / 60_000}m", style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}
