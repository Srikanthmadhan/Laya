package com.example.laya.ui.insights

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.LaunchedEffect
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.Instant
import java.time.YearMonth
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.platform.testTag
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
    onCreateRecap: (() -> Unit)? = null,
    sourceFilter: InsightsSourceFilter = InsightsSourceFilter.BOTH,
    onSourceChange: ((InsightsSourceFilter) -> Unit)? = null,
    onRankedClick: ((String, UnifiedRankedItem) -> Unit)? = null,
    onRecapPeriod: ((LocalDate, LocalDate) -> Unit)? = null
) {
    val range by viewModel.range.collectAsState()
    val calendarMonth by viewModel.calendarMonth.collectAsState()
    val calendar by viewModel.calendar.collectAsState()
    val customDates by viewModel.customDates.collectAsState()
    var showCustomDates by remember { mutableStateOf(false) }
    LaunchedEffect(sourceFilter) { viewModel.setFilter(sourceFilter) }
    val calendarExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        viewModel.exportCalendar(it)
    }
    if (showCustomDates) UnifiedDateDialog(customDates, onDismiss = { showCustomDates = false }) { start, end ->
        viewModel.setCustomRange(start, end)
        showCustomDates = false
    }
    val report by viewModel.report.collectAsState()
    val status by viewModel.status.collectAsState()
    val accent = LocalAccentColor.current
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var expandedRankings by remember { mutableStateOf(setOf<String>()) }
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
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Unified Insights", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                TextButton(onClick = { exportOpen = true }, enabled = report != null && !exporting) {
                    Text(if (exporting) "Exporting..." else "Export")
                }
            }
            onSourceChange?.let { change ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)) {
                    InsightsSourceFilter.entries.forEach { option ->
                        val selected = option == sourceFilter
                        Box(Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (selected) accent else Color.Transparent)
                            .selectable(selected = selected, role = Role.Tab, onClick = { change(option) }).testTag("insights-source-${option.name}").padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center) {
                            Text(option.label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }

        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(UnifiedInsightsRange.entries) { option ->
                    FilterChip(
                        selected = range == option,
                        onClick = { if (option == UnifiedInsightsRange.CUSTOM) showCustomDates = true else viewModel.setRange(option) },
                        label = { Text(option.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
            }
        }


        val data = report?.takeIf { it.filter == sourceFilter }
        if (data == null || (data.totalListeningMs == 0L && data.totalPlays == 0)) {
        item {
            MemoriesCalendar(calendarMonth, calendar?.takeIf { it.filter == sourceFilter },
                viewModel::setCalendarMonth, onExport = { artworkMode ->
                    viewModel.prepareCalendarExport(artworkMode)
                    calendarExport.launch("Laya-Memories-$calendarMonth.png")
                }, exporting = exporting)
        }

        }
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
                    title = "No listening data",
                    subtitle = "Play local or online tracks to unlock unified statistics, streaks and transport splits.",
                    modifier = Modifier.padding(top = 24.dp)
                )
            }
            item {
                if (onCreateRecap != null || onRecapPeriod != null) {
                    Text("Laya Rewind", style = MaterialTheme.typography.titleLarge)
                    Button(onClick = { if (onRecapPeriod != null) onRecapPeriod(data.startDay, data.endDay) else onCreateRecap?.invoke() }) { Text("Create Recap") }
                }
            }
        } else {
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Listening overview", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(listeningDuration(data.totalListeningMs), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("Qualified plays", data.totalPlays.toString())
                        Metric("Songs heard", data.uniqueTracks.toString())
                        Metric("Artists", data.uniqueArtists.toString())
                    }
                    if (data.filter == InsightsSourceFilter.BOTH) SourceBar(data.offlineListeningMs, data.onlineListeningMs)
                }
            }

            item { ListeningTrend(data) }
            item {
            MemoriesCalendar(calendarMonth, calendar?.takeIf { it.filter == sourceFilter },
                viewModel::setCalendarMonth, onExport = { artworkMode ->
                    viewModel.prepareCalendarExport(artworkMode)
                    calendarExport.launch("Laya-Memories-$calendarMonth.png")
                }, exporting = exporting)
        }

            if (data.topTracks.isNotEmpty()) {
                rankedSection("Top songs", data.topTracks, "Top songs" in expandedRankings,
                    { expandedRankings = if ("Top songs" in expandedRankings) expandedRankings - "Top songs" else expandedRankings + "Top songs" },
                    onRankedClick)
            }

            if (data.topArtists.isNotEmpty()) {
                rankedSection("Top artists", data.topArtists, "Top artists" in expandedRankings,
                    { expandedRankings = if ("Top artists" in expandedRankings) expandedRankings - "Top artists" else expandedRankings + "Top artists" },
                    onRankedClick)
            }

            if (data.topAlbums.isNotEmpty()) {
                rankedSection("Top albums", data.topAlbums, "Top albums" in expandedRankings,
                    { expandedRankings = if ("Top albums" in expandedRankings) expandedRankings - "Top albums" else expandedRankings + "Top albums" },
                    onRankedClick)
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Distribution("Playback transport", listOf("Local" to data.transportSplit.localMs,
                        "Downloaded" to data.transportSplit.downloadedMs, "Streamed" to data.transportSplit.streamedMs, "Unknown" to data.transportSplit.unknownMs).filter { it.first != "Unknown" || it.second > 0 })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("Current streak", "${data.currentStreakDays}d")
                        Metric("Longest streak", "${data.longestStreakDays}d")
                        Metric("Discoveries", data.firstTimeTracks.toString())
                    }
                    val weekdayTotals = data.dailyTrend.groupBy { it.day.dayOfWeek }
                        .mapValues { (_, rows) -> rows.sumOf { it.totalMs } }
                    val favouriteDay = weekdayTotals.maxByOrNull { it.value }?.takeIf { it.value > 0 }
                    favouriteDay?.let { Text("Most active weekday: ${it.key.getDisplayName(java.time.format.TextStyle.FULL, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])}") }
                    val maxHour = data.hourlyListeningMs.indices.maxByOrNull { data.hourlyListeningMs[it] }
                    if (maxHour != null && data.hourlyListeningMs[maxHour] > 0) {
                        Text("Most active hour: ${maxHour.toString().padStart(2, '0')}:00", style = MaterialTheme.typography.titleSmall)
                        ListeningHours(data.hourlyListeningMs, accent)
                    }
                }
            }
            if (data.knownLanguages.isNotEmpty()) item {
                Distribution("Languages", data.knownLanguages.entries.sortedByDescending { it.value }.map { it.key to it.value })
            }
            if (data.newTracks.isNotEmpty()) {
                item { Text("New discoveries", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.newTracks.take(5), key = { "new:${it.key}" }) { RankedRow(it) }
            }
            if (data.newArtists.isNotEmpty()) {
                item { Text("New artists", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.newArtists.take(5), key = { "new-artist:${it.key}" }) { RankedRow(it) }
            }
            if (data.rediscoveredTracks.isNotEmpty()) {
                item {
                    Text("Rediscovered music", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Heard again after at least 30 days", style = MaterialTheme.typography.bodySmall)
                }
                items(data.rediscoveredTracks.take(5), key = { "rediscovered:${it.key}" }) { RankedRow(it) }
            }
            if (data.replayedTracks.isNotEmpty()) {
                item { Text("Frequently replayed", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(data.replayedTracks.sortedByDescending { it.plays }.take(5), key = { "replayed:${it.key}" }) { RankedRow(it) }
            }

            if (data.recommendationSummary.impressions > 0) {
                item {
                    var expanded by remember { mutableStateOf(false) }
                    val rec = data.recommendationSummary
                    Column(Modifier.fillMaxWidth()) {
                        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide Resonance diagnostics" else "Resonance diagnostics") }
                        if (expanded) {
                            listOf("Accepted" to rec.acceptedPlays, "Completed" to rec.completions, "Skipped" to rec.skips).forEach { (label, count) ->
                                Text("$label: $count", style = MaterialTheme.typography.labelMedium)
                                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    if (count > 0) Box(Modifier.fillMaxWidth((count.toFloat() / rec.impressions).coerceIn(0f, 1f))
                                        .fillMaxHeight().background(accent))
                                }
                            }
                            Text("Acceptance ${((rec.acceptanceRate ?: 0f) * 100).toInt()}% | Completion ${rec.completions * 100 / rec.impressions}% | Skip ${rec.skips * 100 / rec.impressions}%")
                            Text("${rec.newDiscoveries} distinct accepted recommendations")
                            Text("${rec.impressions} recorded recommendation outcomes", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            item {
                if (onCreateRecap != null || onRecapPeriod != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                data.topTracks.take(4).forEach { track ->
                                    ArtworkImage(track.artworkUri, size = 48.dp, shape = RoundedCornerShape(8.dp))
                                }
                            }
                            Text("Laya Rewind", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("${data.startDay} \u2013 ${data.endDay}", style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { if (onRecapPeriod != null) onRecapPeriod(data.startDay, data.endDay) else onCreateRecap?.invoke() }) { Text("Create Recap") }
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
private fun RankedRow(item: UnifiedRankedItem, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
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

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
}

private fun listeningDuration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        ms == 0L -> "0 min"
        minutes == 0L -> "<1 min"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }
}

private fun LazyListScope.rankedSection(
    title: String, entries: List<UnifiedRankedItem>, expanded: Boolean,
    toggle: () -> Unit, onClick: ((String, UnifiedRankedItem) -> Unit)?
) {
    item(key = "$title-header") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (entries.size > 3) TextButton(onClick = toggle) { Text(if (expanded) "Show less" else "Show all") }
        }
    }
    items(entries.take(if (expanded) entries.size else 3), key = { "$title:${it.key}" }) { entry ->
        RankedRow(entry, if (onClick != null && entry.representativeSong != null) ({ onClick(title, entry) }) else null)
    }
}

@Composable
private fun SourceBar(offline: Long, online: Long) {
    if (offline + online <= 0) return
    val white = harmonyAccent(false)
    val blue = harmonyAccent(true)
    Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
        if (offline > 0) Box(Modifier.weight(offline.toFloat()).fillMaxHeight().background(white))
        if (online > 0) Box(Modifier.weight(online.toFloat()).fillMaxHeight().background(blue))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LegendDot("Offline \u00b7 ${listeningDuration(offline)}", white)
        LegendDot("Online \u00b7 ${listeningDuration(online)}", blue)
    }
}

@Composable
private fun Distribution(title: String, items: List<Pair<String, Long>>) {
    val total = items.sumOf { it.second }
    val exact = items.map { if (total > 0) it.second.toDouble() * 100 / total else 0.0 }
    val percentages = exact.map { it.toInt() }.toMutableList()
    if (total > 0) exact.indices.sortedByDescending { exact[it] - percentages[it] }
        .take(100 - percentages.sum()).forEach { percentages[it]++ }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        items.forEachIndexed { index, (label, amount) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label)
                Text("${percentages[index]}%")
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (amount > 0 && total > 0) Box(Modifier.fillMaxWidth(amount.toFloat() / total)
                    .fillMaxHeight().background(harmonyAccent(label == "Streamed" || label == "Downloaded")))
            }
        }
    }
}

@Composable
private fun ListeningHours(hours: List<Long>, accent: Color) {
    val peak = hours.maxOrNull()?.coerceAtLeast(1L) ?: return
    Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom) {
        hours.forEachIndexed { hour, value ->
            Box(Modifier.weight(1f).fillMaxHeight().semantics {
                contentDescription = "$hour:00, ${listeningDuration(value)}"
            }, contentAlignment = Alignment.BottomCenter) {
                if (value > 0) Box(Modifier.fillMaxWidth().fillMaxHeight(value.toFloat() / peak)
                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)).background(accent))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun ListeningTrend(data: com.example.laya.data.repository.UnifiedInsightsReport) {
    var granularity by remember { mutableStateOf("Daily") }
    val bars = remember(data, granularity) {
        fun bucket(day: LocalDate) = when (granularity) {
            "Weekly" -> day.minusDays((day.dayOfWeek.value - 1).toLong())
            "Monthly" -> day.withDayOfMonth(1)
            else -> day
        }
        val groups = data.dailyTrend.groupBy { bucket(it.day) }
        generateSequence(bucket(data.startDay)) {
            when (granularity) {
                "Weekly" -> it.plusWeeks(1)
                "Monthly" -> it.plusMonths(1)
                else -> it.plusDays(1)
            }.takeIf { next -> next <= bucket(data.endDay) }
        }.map { day ->
            val rows = groups[day].orEmpty()
            com.example.laya.data.repository.UnifiedDayStat(day, rows.sumOf { it.offlineMs }, rows.sumOf { it.onlineMs }, rows.sumOf { it.plays })
        }.toList()
    }
    val peak = bars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val white = harmonyAccent(false)
    val blue = harmonyAccent(true)
    var selected by remember(bars) { mutableStateOf<com.example.laya.data.repository.UnifiedDayStat?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Listening activity", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Daily", "Weekly", "Monthly").forEach { label ->
                FilterChip(granularity == label, { granularity = label }, label = { Text(label) })
            }
        }
        val state = rememberLazyListState()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val visible = (maxWidth / 42.dp).toInt().coerceAtLeast(1)
            LaunchedEffect(bars, visible) { state.scrollToItem((bars.size - visible).coerceAtLeast(0)) }
            Column {
                Text(listeningDuration(peak), style = MaterialTheme.typography.labelSmall)
                LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(bars, key = { it.day.toString() }) { bar ->
                        Column(Modifier.width(36.dp).clickable { selected = bar }
                            .semantics { contentDescription = "${bar.day}, ${listeningDuration(bar.totalMs)}" },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.height(140.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))) {
                                    if (bar.onlineMs > 0) Box(Modifier.fillMaxWidth().height((140 * bar.onlineMs.toFloat() / peak).dp).background(blue))
                                    if (bar.offlineMs > 0) Box(Modifier.fillMaxWidth().height((140 * bar.offlineMs.toFloat() / peak).dp).background(white))
                                }
                            }
                            Text(bar.day.format(java.time.format.DateTimeFormatter.ofPattern(if (granularity == "Monthly") "MMM" else "d MMM")),
                                style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
                Text("0 min", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (data.filter != InsightsSourceFilter.ONLINE) LegendDot("Offline", white)
            if (data.filter != InsightsSourceFilter.OFFLINE) LegendDot("Online", blue)
        }
        Text("${data.startDay} \u2013 ${data.endDay}", style = MaterialTheme.typography.labelSmall)
        selected?.let { Text("${it.day} \u00b7 ${listeningDuration(it.totalMs)} \u00b7 ${it.plays} plays (Offline ${listeningDuration(it.offlineMs)}, Online ${listeningDuration(it.onlineMs)})") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnifiedDateDialog(dates: Pair<LocalDate, LocalDate>?, onDismiss: () -> Unit,
    onApply: (LocalDate, LocalDate) -> Unit) {
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = dates?.first?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        initialSelectedEndDateMillis = dates?.second?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    )
    val start = picker.selectedStartDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    val end = picker.selectedEndDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = {
        TextButton(enabled = start != null && end != null && end <= LocalDate.now(), onClick = {
            if (start != null && end != null) onApply(start, end)
        }) { Text("Apply") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }) {
        DateRangePicker(state = picker, modifier = Modifier.height(460.dp))
    }
}
