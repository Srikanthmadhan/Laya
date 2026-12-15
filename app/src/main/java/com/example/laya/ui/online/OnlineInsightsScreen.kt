package com.example.laya.ui.online

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.laya.data.repository.InsightDay
import com.example.laya.data.repository.InsightPeriod
import com.example.laya.data.repository.InsightRange
import com.example.laya.data.repository.InsightRanking
import com.example.laya.data.repository.InsightSlice
import com.example.laya.data.repository.OnlineInsightsReport
import com.example.laya.data.repository.RankedListening
import com.example.laya.data.repository.percent
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.theme.LocalAccentColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal sealed interface InsightsState {
    data object Loading : InsightsState
    data object Failed : InsightsState
    data class Ready(val report: OnlineInsightsReport) : InsightsState
}

private enum class TrendMode(val label: String) {
    DAILY("Daily"), WEEKLY("Weekly"), HOURLY("By hour"), COMPLETION("Completion"), SKIPS("Skips")
}

private data class ChartValue(val label: String, val detail: String, val value: Float)

@Composable
internal fun OnlineInsightsScreen(
    listState: LazyListState,
    observe: (InsightPeriod, InsightRange?) -> Flow<InsightsState>,
    onPlay: (Song) -> Unit,
    onCollection: (List<Song>, String) -> Unit,
    onRadio: (List<Song>, String) -> Unit,
    onSave: (String, List<Song>, String, String?) -> Unit
) {
    var period by rememberSaveable { mutableStateOf(InsightPeriod.WEEK) }
    var customStart by rememberSaveable { mutableStateOf<String?>(null) }
    var customEnd by rememberSaveable { mutableStateOf<String?>(null) }
    var showDates by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val custom = remember(customStart, customEnd) {
        customStart?.let { first -> customEnd?.let { InsightRange(LocalDate.parse(first), LocalDate.parse(it)) } }
    }
    val data = remember(period, custom, retry) { observe(period, custom) }
    val state by keyForRange(period, custom, retry, data)
    val report = (state as? InsightsState.Ready)?.report
    val lead = report?.rankings?.get(InsightRanking.SONGS)?.firstOrNull()
    val accent = artworkAccent(lead?.artwork)
    var mode by rememberSaveable { mutableStateOf(TrendMode.DAILY) }
    var ranking by rememberSaveable { mutableStateOf(InsightRanking.SONGS) }
    var saveTitle by remember { mutableStateOf<String?>(null) }
    var toSave by remember { mutableStateOf<List<Song>>(emptyList()) }

    LazyColumn(
        state = listState, modifier = Modifier.fillMaxSize().testTag("online-insights"),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item("insights-title") {
            InsightSection {
                Text("Listening insights", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            }
            ChoiceRail(InsightPeriod.entries, period, InsightPeriod::label) {
                if (it == InsightPeriod.CUSTOM) showDates = true else period = it
            }
        }
        when (state) {
            InsightsState.Loading -> item("insights-loading") { InsightSection { LinearProgressIndicator(Modifier.fillMaxWidth()) } }
            InsightsState.Failed -> item("insights-error") {
                InsightSection {
                    Text("Listening insights couldn't be loaded.")
                    TextButton(onClick = { retry++ }) { Text("Retry") }
                }
            }
            is InsightsState.Ready -> if (report != null) {
                item("insights-overview") {
                    InsightOverview(report, lead?.artwork, accent)
                }
                if (!report.windowHistory) item("insights-empty") {
                    InsightSection { Text("No online listening in this period. Try another range.") }
                } else {
                    item("insights-trends") {
                        InsightSection {
                            InsightHeading("Listening trends")
                            ChoiceRail(TrendMode.entries, mode, TrendMode::label, PaddingValues()) { mode = it }
                            val trend by key(report.range, mode) {
                                produceState<List<ChartValue>?>(null, report) {
                                    value = withContext(Dispatchers.Default) { trendValues(report, mode) }
                                }
                            }
                            when (val values = trend) {
                                null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                emptyList<ChartValue>() -> Text("Hourly detail is available for newer listening.")
                                else -> BarTrend(values, accent, mode == TrendMode.COMPLETION || mode == TrendMode.SKIPS)
                            }
                        }
                    }
                    item("insights-calendar") {
                        InsightSection {
                            InsightHeading("Activity calendar")
                            ActivityCalendar(report, accent)
                        }
                    }
                    item("insights-distribution") {
                        InsightSection {
                            var distribution by rememberSaveable { mutableIntStateOf(0) }
                            val options = listOf("Languages", "Artists", "Release decades", "Discovery")
                            InsightHeading("Listening breakdown")
                            ChoiceRail(options.indices.toList(), distribution, { options[it] }, PaddingValues()) { distribution = it }
                            val slices = when (distribution) {
                                0 -> report.languages
                                1 -> report.artistShares
                                2 -> report.decades
                                else -> report.discovery
                            }
                            InsightDistribution(slices, accent)
                        }
                    }
                    item("insights-ranking") {
                        InsightSection {
                            InsightHeading("Rankings")
                            ChoiceRail(InsightRanking.entries, ranking, InsightRanking::label, PaddingValues()) { ranking = it }
                            val tracks = report.rankings[ranking].orEmpty().flatMap(RankedListening::tracks)
                                .filter(Song::isAvailable).distinctBy(Song::stableSongKey)
                            if (tracks.isNotEmpty()) TextButton(onClick = {
                                saveTitle = ranking.label
                                toSave = tracks
                            }) { Text("Create playlist from ${ranking.label.lowercase()}") }
                        }
                    }
                    val rows = report.rankings[ranking].orEmpty()
                    if (rows.isEmpty()) item("insights-empty-ranking") {
                        InsightSection { Text("No ${ranking.label.lowercase()} in this period.") }
                    }
                    items(rows.mapIndexed { index, row -> index to row }, key = { "${ranking.name}-${it.second.key}" }) { (index, row) ->
                        InsightRankRow(index + 1, row, ranking, { tracks ->
                            if (tracks.size == 1) onPlay(tracks.first()) else onCollection(tracks, row.title)
                        }, { tracks -> onRadio(tracks.take(1), row.title) }, { tracks ->
                            saveTitle = row.title
                            toSave = tracks
                        })
                    }
                    item("insights-recommendations") {
                        InsightSection {
                            InsightHeading("Autoplay impact")
                            val stats = report.recommendations
                            MetricGrid(listOf(
                                InsightTile("Songs discovered", stats.songs.toString()),
                                InsightTile("New artists", stats.newArtists.toString()),
                                InsightTile("Completed", stats.completed.toString()),
                                InsightTile("Early skips", stats.skipped.toString()),
                                InsightTile("Added to favourites", stats.favourites.toString()),
                                InsightTile("Acceptance", rate(stats.acceptance))
                            ))
                            Text("Acceptance measures autoplay starts that qualified as streams.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item("insights-personality") {
                        InsightSection {
                            InsightHeading("Your listening habits")
                            if (report.personality.isEmpty()) Text("Listening habits appear after 15 streams across at least five days.")
                            else report.personality.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        }
                    }
                }
            }
        }
    }
    if (showDates) InsightDateDialog(custom, onDismiss = { showDates = false }) { range ->
        customStart = range.start.toString()
        customEnd = range.end.toString()
        period = InsightPeriod.CUSTOM
        showDates = false
    }
    saveTitle?.let { title ->
        PlaylistMetadataDialog(playlist = null, dismiss = { saveTitle = null }, initialName = title) { name, description, artwork ->
            onSave(name, toSave, description, artwork)
            saveTitle = null
        }
    }
}

@Composable
private fun keyForRange(period: InsightPeriod, range: InsightRange?, retry: Int, flow: Flow<InsightsState>) =
    androidx.compose.runtime.key(period, range, retry) { flow.collectAsStateWithLifecycle(initialValue = InsightsState.Loading) }

private data class InsightTile(val label: String, val value: String, val comparison: String? = null)

@Composable
private fun InsightOverview(report: OnlineInsightsReport, artwork: String?, accent: Color) {
    val data = report.totals
    val previous = report.previous
    InsightSection {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(accent.copy(alpha = 0.10f)).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(rangeLabel(report.range), style = MaterialTheme.typography.labelLarge)
                Text(timeLabel(data.listenedMs), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("Listening time", style = MaterialTheme.typography.bodyMedium)
                if (previous != null && report.comparisonRange != null) {
                    Text("${timeChange(data.listenedMs, previous.listenedMs)} vs ${rangeLabel(report.comparisonRange)}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (artwork != null) ArtworkImage(artwork, size = 76.dp)
        }
        MetricGrid(listOf(
            InsightTile("Streams", data.plays.toString(), previous?.let { numberChange(data.plays - it.plays) }),
            InsightTile("Unique songs", data.songs.toString(), previous?.let { numberChange(data.songs - it.songs) }),
            InsightTile("Unique artists", data.artists.toString(), previous?.let { numberChange(data.artists - it.artists) }),
            InsightTile("Unique albums", data.albums.toString(), previous?.let { numberChange(data.albums - it.albums) }),
            InsightTile("Daily average", timeLabel(data.averageMs), previous?.let { timeChange(data.averageMs, it.averageMs) }),
            InsightTile("Estimated audio data", byteLabel(data.bytes)),
            InsightTile("Current streak", "${report.streak} days"),
            InsightTile("Longest streak", "${report.longest} days"),
            InsightTile("Completion rate", rate(data.completion), rateChange(data.completion, previous?.completion)),
            InsightTile("Early skip rate", rate(data.skip), rateChange(data.skip, previous?.skip)),
            InsightTile("Discovery rate", rate(data.discovery), rateChange(data.discovery, previous?.discovery))
        ))
    }
}

@Composable
private fun MetricGrid(tiles: List<InsightTile>) = BoxWithConstraints {
    val columns = if (maxWidth >= 650.dp) 4 else 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(columns).forEach { batch ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                batch.forEach { tile ->
                    Column(Modifier.weight(1f)) {
                        HorizontalDivider(Modifier.padding(bottom = 8.dp))
                        Text(tile.value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(tile.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        tile.comparison?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                repeat(columns - batch.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BarTrend(values: List<ChartValue>, accent: Color, asPercent: Boolean) {
    var selected by remember(values) { mutableIntStateOf(values.indexOfLast { it.value > 0 }.coerceAtLeast(0)) }
    val max = if (asPercent) 100f else values.maxOf(ChartValue::value).coerceAtLeast(1f)
    val selectedValue = values[selected]
    Text("${selectedValue.label}  ${selectedValue.detail}", style = MaterialTheme.typography.titleSmall)
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), state = rememberLazyListState((selected - 4).coerceAtLeast(0)),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        items(values.size) { index ->
            val value = values[index]
            val opacity by animateFloatAsState(if (selected == index) 0.95f else 0.34f, label = "Chart selection")
            Column(Modifier.width(47.dp).selectable(selected == index, role = Role.Button) { selected = index }
                .semantics { contentDescription = "${value.label}, ${value.detail}" },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(100.dp).fillMaxWidth().padding(horizontal = 4.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height((90 * (value.value / max).coerceIn(0f, 1f)).dp.coerceAtLeast(2.dp))
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(accent.copy(alpha = opacity)))
                }
                Text(value.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

private fun trendValues(report: OnlineInsightsReport, mode: TrendMode): List<ChartValue> {
    if (mode == TrendMode.HOURLY) {
        if (report.hourly.none { it > 0 }) return emptyList()
        return report.hourly.mapIndexed { hour, ms -> ChartValue("%02d:00".format(Locale.ROOT, hour), timeLabel(ms), ms.toFloat()) }
    }
    val index = report.days.associateBy(InsightDay::day)
    val stride = if (mode == TrendMode.WEEKLY) 7L else 1L
    return generateSequence(report.range.start) { it.plusDays(stride).takeIf { next -> next <= report.range.end } }.map { start ->
        val rows = (0 until stride).mapNotNull { index[start.plusDays(it)] }
        val duration = rows.sumOf(InsightDay::listenedMs)
        val sessions = rows.sumOf(InsightDay::sessions)
        val result = when (mode) {
            TrendMode.COMPLETION -> percent(rows.sumOf(InsightDay::completed), sessions)
            TrendMode.SKIPS -> percent(rows.sumOf(InsightDay::skipped), sessions)
            else -> null
        }
        val isRate = mode == TrendMode.COMPLETION || mode == TrendMode.SKIPS
        ChartValue(shortDate(start), if (isRate) rate(result) else timeLabel(duration), if (isRate) result ?: 0f else duration.toFloat())
    }.toList()
}

@Composable
private fun ActivityCalendar(report: OnlineInsightsReport, accent: Color) {
    val active = remember(report) { report.days.associate { it.day to it.listenedMs } }
    val first = maxOf(report.range.start, report.range.end.minusDays(365))
    val start = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val max = active.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    var selected by remember(report.range) { mutableStateOf(report.range.end) }
    val weeks = remember(start, report.range.end) {
        generateSequence(start) { it.plusWeeks(1).takeIf { next -> next <= report.range.end } }.toList()
    }
    Text("${longDate(selected)}  ${timeLabel(active[selected] ?: 0L)}", style = MaterialTheme.typography.titleSmall)
    if (first > report.range.start) Text("Showing the last 366 days of this range.", style = MaterialTheme.typography.bodySmall)
    val inactive = MaterialTheme.colorScheme.surfaceContainerHigh
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(weeks) { monday ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val caption = (0L..6L).map(monday::plusDays).firstOrNull { it.dayOfMonth == 1 }
                Text(caption?.format(DateTimeFormatter.ofPattern("MMM")).orEmpty(),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.width(31.dp))
                repeat(7) { offset ->
                    val date = monday.plusDays(offset.toLong())
                    val elapsed = active[date] ?: 0L
                    val visible = date in first..report.range.end
                    val color = when {
                        date == selected -> accent
                        !visible -> Color.Transparent
                        elapsed == 0L -> inactive
                        else -> accent.copy(alpha = 0.23f + 0.61f * elapsed / max)
                    }
                    val selectable = if (visible) Modifier.selectable(date == selected, role = Role.Button) { selected = date }
                        .semantics { contentDescription = "${longDate(date)}, ${timeLabel(elapsed)}" } else Modifier
                    Box(Modifier.size(31.dp).clip(RoundedCornerShape(5.dp)).background(color).then(selectable))
                }
            }
        }
    }
}

@Composable
private fun InsightDistribution(slices: List<InsightSlice>, accent: Color) {
    if (slices.isEmpty()) {
        Text("No listening in this breakdown.")
        return
    }
    val total = slices.sumOf(InsightSlice::listenedMs).coerceAtLeast(1)
    val visible = if (slices.size > 8) slices.take(7) + InsightSlice("Other", slices.drop(7).sumOf(InsightSlice::listenedMs)) else slices
    var selected by remember(visible) { mutableIntStateOf(0) }
    Text("${visible[selected].label}  ${timeLabel(visible[selected].listenedMs)}", style = MaterialTheme.typography.titleSmall)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        visible.forEachIndexed { index, slice ->
            val fraction = slice.listenedMs.toFloat() / total
            Column(Modifier.fillMaxWidth().selectable(index == selected, role = Role.Button) { selected = index }
                .padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(slice.label, style = MaterialTheme.typography.bodyMedium)
                    Text(rate(fraction * 100), style = MaterialTheme.typography.labelMedium)
                }
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = accent.copy(alpha = if (index == selected) 0.95f else 0.45f))
            }
        }
    }
}

@Composable
private fun InsightRankRow(
    rank: Int, item: RankedListening, ranking: InsightRanking, play: (List<Song>) -> Unit,
    radio: (List<Song>) -> Unit, save: (List<Song>) -> Unit
) {
    val playable = item.tracks.filter(Song::isAvailable)
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = playable.isNotEmpty(), role = Role.Button) { play(playable) }
            .padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(rank.toString(), Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge)
            ArtworkImage(item.artwork, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(item.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                val detail = if (ranking == InsightRanking.SKIPS) "${item.skips} early skips" else "${item.plays} streams"
                Text("${timeLabel(item.listenedMs)}  ·  $detail", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (playable.isNotEmpty()) Box {
            IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Actions for ${item.title}") }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(text = { Text("Start radio") }, onClick = { expanded = false; radio(playable) })
                DropdownMenuItem(text = { Text("Create playlist") }, onClick = { expanded = false; save(playable) })
            }
        }
    }
}

@Composable
private fun InsightSection(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
private fun InsightHeading(text: String) {
    HorizontalDivider()
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun <T> ChoiceRail(
    options: List<T>, selected: T, label: (T) -> String,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp), choose: (T) -> Unit
) {
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option -> FilterChip(selected == option, onClick = { choose(option) }, label = { Text(label(option)) }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InsightDateDialog(range: InsightRange?, onDismiss: () -> Unit, onConfirm: (InsightRange) -> Unit) {
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = range?.start?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        initialSelectedEndDateMillis = range?.end?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    )
    val today = LocalDate.now()
    val start = picker.selectedStartDateMillis?.let(::utcDate)
    val end = picker.selectedEndDateMillis?.let(::utcDate)
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = {
        TextButton(enabled = start != null && end != null && end <= today, onClick = {
            if (start != null && end != null) onConfirm(InsightRange(start, end))
        }) { Text("Apply") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }) {
        DateRangePicker(state = picker, showModeToggle = true, modifier = Modifier.height(460.dp))
    }
}

@Composable
private fun artworkAccent(uri: String?): Color {
    val context = LocalContext.current
    val fallback = LocalAccentColor.current
    val accent by produceState(fallback, uri, fallback) {
        value = fallback
        if (uri != null) {
            try {
                val request = ImageRequest.Builder(context).data(uri).size(64).allowHardware(false).build()
                val result = context.imageLoader.execute(request)
                if (result is SuccessResult) {
                    value = withContext(Dispatchers.Default) {
                        val sample = Palette.from(result.drawable.toBitmap(64, 64)).generate()
                        val swatch = sample.mutedSwatch ?: sample.dominantSwatch
                        swatch?.let { lerp(fallback, Color(it.rgb), 0.45f) } ?: fallback
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                value = fallback
            }
        }
    }
    return accent
}

private fun utcDate(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).toLocalDate()
private fun shortDate(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("d MMM"))
private fun longDate(day: LocalDate) = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
private fun rangeLabel(range: InsightRange) = if (range.start == range.end) longDate(range.end)
    else "${shortDate(range.start)} – ${longDate(range.end)}"

private fun timeLabel(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
        minutes > 0 -> "$minutes min"
        else -> "${ms / 1_000} sec"
    }
}

private fun rate(value: Float?) = value?.let { "${it.roundToInt()}%" } ?: "—"
private fun byteLabel(bytes: Long) = when {
    bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes > 0L -> "%.1f MB".format(bytes / 1_000_000.0)
    else -> "—"
}
private fun timeChange(current: Long, previous: Long): String =
    (if (current >= previous) "+" else "−") + timeLabel(kotlin.math.abs(current - previous))
private fun numberChange(difference: Int) = if (difference >= 0) "+$difference" else "$difference"
private fun rateChange(current: Float?, previous: Float?): String? =
    if (current == null || previous == null) null else "${numberChange((current - previous).roundToInt())} pp"
