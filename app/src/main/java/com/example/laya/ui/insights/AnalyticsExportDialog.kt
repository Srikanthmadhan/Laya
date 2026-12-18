package com.example.laya.ui.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.laya.data.repository.InsightsSelection
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsReport
import java.time.LocalDate

@Composable
internal fun AnalyticsExportDialog(
    report: UnifiedInsightsReport,
    onClose: () -> Unit,
    onExport: (AnalyticsExportOptions) -> Unit
) {
    var source by remember { mutableStateOf(report.filter) }
    var start by remember { mutableStateOf(report.startDay.toString()) }
    var end by remember { mutableStateOf(report.endDay.toString()) }
    var selection by remember { mutableStateOf(InsightsSelection()) }
    var sections by remember { mutableStateOf(AnalyticsSection.entries.toSet()) }
    var format by remember { mutableStateOf(AnalyticsFormat.HTML) }
    var artwork by remember { mutableStateOf(true) }
    var fetchArtwork by remember { mutableStateOf(false) }
    val from = runCatching { LocalDate.parse(start) }.getOrNull()
    val through = runCatching { LocalDate.parse(end) }.getOrNull()
    val datesValid = from != null && through != null && from <= through && through <= LocalDate.now()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Export listening analytics") },
        text = {
            Column(Modifier.heightIn(max = 530.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Listening source", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    InsightsSourceFilter.entries.forEach { item ->
                        FilterChip(selected = source == item, onClick = { source = item }, label = { Text(item.label) })
                    }
                }
                Text("Date range (inclusive)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("From") },
                        placeholder = { Text("YYYY-MM-DD") }, singleLine = true, isError = !datesValid)
                    OutlinedTextField(end, { end = it }, Modifier.weight(1f), label = { Text("Through") },
                        placeholder = { Text("YYYY-MM-DD") }, singleLine = true, isError = !datesValid)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { start = report.startDay.toString(); end = report.endDay.toString() }) { Text("Dashboard") }
                    TextButton(onClick = { start = LocalDate.now().minusDays(6).toString(); end = LocalDate.now().toString() }) { Text("7 days") }
                    TextButton(onClick = { start = LocalDate.now().minusDays(29).toString(); end = LocalDate.now().toString() }) { Text("30 days") }
                }
                Text("Filter by (optional)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(selection.song, { selection = selection.copy(song = it) }, Modifier.fillMaxWidth(), label = { Text("Song title") }, singleLine = true)
                OutlinedTextField(selection.artist, { selection = selection.copy(artist = it) }, Modifier.fillMaxWidth(), label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(selection.album, { selection = selection.copy(album = it) }, Modifier.fillMaxWidth(), label = { Text("Album") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(selection.genre, { selection = selection.copy(genre = it) }, Modifier.weight(1f), label = { Text("Genre") }, singleLine = true)
                    OutlinedTextField(selection.language, { selection = selection.copy(language = it) }, Modifier.weight(1f), label = { Text("Language") }, singleLine = true)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Include sections", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { sections = if (sections.size == AnalyticsSection.entries.size) emptySet() else AnalyticsSection.entries.toSet() }) {
                        Text(if (sections.size == AnalyticsSection.entries.size) "Clear all" else "Select all")
                    }
                }
                AnalyticsSection.entries.forEach { section ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = section in sections, onCheckedChange = {
                            sections = if (it) sections + section else sections - section
                        })
                        Text(section.label)
                    }
                }
                Text("File format", style = MaterialTheme.typography.titleSmall)
                AnalyticsFormat.entries.forEach { option ->
                    FilterChip(selected = format == option, onClick = { format = option }, label = { Text(option.label) })
                }
                if (format != AnalyticsFormat.CSV) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(artwork, { artwork = it })
                        Text("Embed cover artwork")
                    }
                    if (artwork) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(fetchArtwork, { fetchArtwork = it })
                            Text("Fetch uncached covers online")
                        }
                        Text("Up to 150 available covers. The visual report works offline.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = datesValid && sections.isNotEmpty(), onClick = {
                if (from != null && through != null) onExport(AnalyticsExportOptions(
                    source, from, through, selection, sections, format, artwork, fetchArtwork
                ))
            }) { Text("Export") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}
