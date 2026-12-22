package com.example.laya.ui.insights

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.LayaRecapData
import com.example.laya.data.repository.RecapTimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private enum class FilterPickerKind { SONGS, ARTISTS, ALBUMS, PLAYLISTS, LANGUAGES, GENRES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapStudioScreen(
    initialSource: InsightsSourceFilter = InsightsSourceFilter.BOTH,
    onBackClick: () -> Unit,
    viewModel: RecapStudioViewModel = hiltViewModel(),
    initialDates: Pair<LocalDate, LocalDate>? = null
) {
    LaunchedEffect(initialSource, initialDates) {
        viewModel.initializeSource(initialSource, initialDates)
    }

    val context = LocalContext.current
    val filter by viewModel.filter.collectAsState()
    val customization by viewModel.customization.collectAsState()
    val recap by viewModel.recap.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val exporting by viewModel.exporting.collectAsState()
    val pageIndex by viewModel.pageIndex.collectAsState()
    val pages = remember(recap, customization) { recap?.let { recapPages(it, customization) }.orEmpty() }
    val currentPageIndex = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val statusMessage by viewModel.statusMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissStatus()
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) viewModel.exportPngToUri(uri)
    }

    var storyOpen by remember { mutableStateOf(false) }
    var activePicker by remember { mutableStateOf<FilterPickerKind?>(null) }
    var customStartText by rememberSaveable(filter.range) {
        mutableStateOf((filter.customStart ?: LocalDate.now().minusDays(29)).toString())
    }
    var customEndText by rememberSaveable(filter.range) {
        mutableStateOf((filter.customEnd ?: LocalDate.now()).toString())
    }
    var customLimitText by rememberSaveable { mutableStateOf(filter.rankingLimit.takeIf { it != Int.MAX_VALUE }?.toString().orEmpty()) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Laya Rewind") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.savePngToGallery() },
                    enabled = recap != null && !loading && !exporting,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (exporting) "Rendering..." else "Save PNG")
                }
                OutlinedButton(
                    onClick = {
                        saveAsLauncher.launch("laya-recap-${customization.aspectRatio.name.lowercase(Locale.ROOT)}.png")
                    },
                    enabled = recap != null && !loading && !exporting
                ) {
                    Text("Save As")
                }
                Button(
                    onClick = {
                        viewModel.sharePng { uri ->
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Laya Recap"))
                        }
                    },
                    enabled = recap != null && !loading && !exporting,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "preview") {
                if (loading && recap == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Analyzing listening telemetry...", style = MaterialTheme.typography.bodySmall)
                } else {
                    recap?.let { data ->
                        val page = pages.getOrNull(currentPageIndex)
                        if (page != null) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                RecapRenderedPreview(data, customization, page)
                                Button(onClick = { viewModel.selectPage(0); storyOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Play your Rewind") }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(enabled = currentPageIndex > 0, onClick = { viewModel.selectPage(currentPageIndex - 1) }) { Text("Previous") }
                                    Text("Page ${currentPageIndex + 1} of ${pages.size}", style = MaterialTheme.typography.labelMedium)
                                    TextButton(enabled = currentPageIndex < pages.lastIndex, onClick = { viewModel.selectPage(currentPageIndex + 1) }) { Text("Next") }
                                }
                                Text(page.title, style = MaterialTheme.typography.titleSmall)
                                if (pages.size > 1) OutlinedButton(enabled = !exporting && !loading, onClick = { viewModel.savePngToGallery(allPages = true) }) {
                                    Text("Save all ${pages.size} pages")
                                }
                            }
                        }
                    }
                }
            }

            recap?.playlistMembershipNote?.let { note ->
                item(key = "playlist-note") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(note, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item(key = "source-range") {
                StudioSectionCard("1. Source & Date Range") {
                    Text("Listening source", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(InsightsSourceFilter.entries) { option ->
                            FilterChip(
                                selected = filter.source == option,
                                onClick = { viewModel.updateFilter { it.copy(source = option) } },
                                label = { Text(option.label) }
                            )
                        }
                    }
                    Text("Time range", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(RecapTimeRange.entries) { option ->
                            FilterChip(
                                selected = filter.range == option,
                                onClick = { viewModel.updateFilter { it.copy(range = option) } },
                                label = { Text(option.label) }
                            )
                        }
                    }
                    if (filter.range == RecapTimeRange.CUSTOM) {
                        val parsedStart = runCatching { LocalDate.parse(customStartText.trim()) }.getOrNull()
                        val parsedEnd = runCatching { LocalDate.parse(customEndText.trim()) }.getOrNull()
                        val valid = parsedStart != null && parsedEnd != null && !parsedStart.isAfter(parsedEnd)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = customStartText,
                                onValueChange = { customStartText = it },
                                label = { Text("Start (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = customEndText,
                                onValueChange = { customEndText = it },
                                label = { Text("End (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TextButton(
                            enabled = valid,
                            onClick = {
                                if (parsedStart != null && parsedEnd != null) {
                                    viewModel.updateFilter {
                                        it.copy(range = RecapTimeRange.CUSTOM, customStart = parsedStart, customEnd = parsedEnd)
                                    }
                                }
                            }
                        ) { Text("Apply custom dates") }
                    }
                }
            }

            item(key = "filters") {
                StudioSectionCard("2. Filters & Ranking Limit") {
                    val activeFilterCount = filter.selectedSongKeys.size + filter.selectedArtists.size +
                        filter.selectedAlbums.size + filter.selectedPlaylistIds.size +
                        filter.selectedLanguages.size + filter.selectedGenres.size
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (activeFilterCount == 0) "All listening included" else "$activeFilterCount filter item(s) active",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeFilterCount > 0) {
                            TextButton(onClick = viewModel::clearSelectionFilters) { Text("Clear filters") }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = filter.selectedArtists.isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.ARTISTS },
                                label = { Text("Artists${badge(filter.selectedArtists.size)}") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.selectedAlbums.isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.ALBUMS },
                                label = { Text("Albums${badge(filter.selectedAlbums.size)}") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.selectedSongsLabel().isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.SONGS },
                                label = { Text("Songs${badge(filter.selectedSongKeys.size)}") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.selectedPlaylistIds.isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.PLAYLISTS },
                                label = { Text("Playlists${badge(filter.selectedPlaylistIds.size)}") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.selectedLanguages.isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.LANGUAGES },
                                label = { Text("Languages${badge(filter.selectedLanguages.size)}") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filter.selectedGenres.isNotEmpty(),
                                onClick = { activePicker = FilterPickerKind.GENRES },
                                label = { Text("Genres${badge(filter.selectedGenres.size)}") }
                            )
                        }
                    }
                    Text("Ranking limit", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        items(listOf(5, 10, 20, Int.MAX_VALUE)) { limit ->
                            FilterChip(
                                selected = filter.rankingLimit == limit,
                                onClick = {
                                    customLimitText = if (limit == Int.MAX_VALUE) "" else limit.toString()
                                    viewModel.updateFilter { it.copy(rankingLimit = limit, rankingLimits = emptyMap()) }
                                },
                                label = { Text(if (limit == Int.MAX_VALUE) "All" else "Top $limit") }
                            )
                        }
                        item { OutlinedTextField(
                            value = customLimitText,
                            onValueChange = { raw ->
                                customLimitText = raw.filter(Char::isDigit).take(2)
                                customLimitText.toIntOrNull()?.takeIf { it in 1..50 }?.let { validLimit ->
                                    viewModel.updateFilter { it.copy(rankingLimit = validLimit, rankingLimits = emptyMap()) }
                                }
                            },
                            label = { Text("Custom") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.width(100.dp)
                        ) }
                    }
                    Text("Long rankings continue across cards.", style = MaterialTheme.typography.bodySmall)
                    recapStatSections.mapNotNull { section -> section.ranking()?.let { section to it } }.forEach { (section, category) ->
                        var custom by rememberSaveable(category.name, filter.rankingLimit, filter.rankingLimits[category]) { mutableStateOf(filter.limit(category).toString()) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(section.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(custom, { input ->
                                custom = input.filter(Char::isDigit).take(2)
                                custom.toIntOrNull()?.takeIf { it in 1..50 }?.let { limit ->
                                    viewModel.updateFilter { it.copy(rankingLimits = it.rankingLimits + (category to limit)) }
                                }
                            }, Modifier.width(86.dp), label = { Text("Limit") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            TextButton(onClick = {
                                custom = filter.rankingLimit.toString()
                                viewModel.updateFilter { it.copy(rankingLimits = it.rankingLimits - category) }
                            }) { Text("Default") }
                        }
                    }
                }
            }

            item(key = "template-ratio") {
                StudioSectionCard("3. Template, Aspect Ratio & Colors") {
                    Text("Template", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(RecapTemplate.ARTIST_SPOTLIGHT, RecapTemplate.MIDNIGHT_GLASS, RecapTemplate.ALBUM_MOSAIC, RecapTemplate.MINIMAL)) { tpl ->
                            FilterChip(
                                selected = customization.template == tpl,
                                onClick = { viewModel.updateCustomization {
                                        it.copy(template = tpl, artworkPalette = tpl == RecapTemplate.ALBUM_MOSAIC,
                                            texture = if (tpl == RecapTemplate.ARTIST_SPOTLIGHT) RecapTexture.FILM_GRAIN else RecapTexture.NONE)
                                    } },
                                label = { Text(tpl.label) }
                            )
                        }
                    }
                    Text(customization.template.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Text("Aspect ratio (${customization.aspectRatio.widthPx}×${customization.aspectRatio.heightPx} PNG)", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(RecapAspectRatio.entries) { ratio ->
                            FilterChip(
                                selected = customization.aspectRatio == ratio,
                                onClick = { viewModel.updateCustomization { it.copy(aspectRatio = ratio) } },
                                label = { Text(ratio.label) }
                            )
                        }
                    }

                    Text("Color theme", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recapColorPresets) { preset ->
                            val selected = customization.backgroundArgb == preset.backgroundArgb &&
                                customization.accentArgb == preset.accentArgb
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        viewModel.updateCustomization {
                                            it.copy(backgroundArgb = preset.backgroundArgb, accentArgb = preset.accentArgb)
                                        }
                                    }
                                    .padding(6.dp)
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape)
                                        .background(Color(preset.backgroundArgb))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) Color(preset.accentArgb) else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                ) {
                                    Box(Modifier.size(12.dp).align(Alignment.Center).clip(CircleShape).background(Color(preset.accentArgb)))
                                }
                                Text(preset.name, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }

            item(key = "stats-toggles") {
                StudioSectionCard("4. Included Statistics & Display") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Show album & artist artwork")
                        Switch(
                            checked = customization.showArtwork,
                            onCheckedChange = { checked -> viewModel.updateCustomization { it.copy(showArtwork = checked) } }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Artwork-derived palette")
                        Switch(checked = customization.artworkPalette, onCheckedChange = { checked -> viewModel.updateCustomization { it.copy(artworkPalette = checked) } })
                    }
                    Text("Texture", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(RecapTexture.entries) { texture ->
                            FilterChip(selected = customization.texture == texture,
                                onClick = { viewModel.updateCustomization { it.copy(texture = texture) } },
                                label = { Text(texture.label) })
                        }
                    }
                    if (customization.texture != RecapTexture.NONE) {
                        Text("Texture intensity ${(customization.textureIntensity * 100).toInt()}%")
                        Slider(value = customization.textureIntensity,
                            onValueChange = { value -> viewModel.updateCustomization { it.copy(textureIntensity = value) } },
                            valueRange = 0f..1f, steps = 9)
                    }
                    recapStatSections.forEach { sec ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                viewModel.updateCustomization { cur ->
                                    val next = if (sec in cur.includedStats) cur.includedStats - sec else cur.includedStats + sec
                                    cur.copy(includedStats = next)
                                }
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = sec in customization.includedStats,
                                onCheckedChange = { checked ->
                                    viewModel.updateCustomization { cur ->
                                        cur.copy(includedStats = if (checked) cur.includedStats + sec else cur.includedStats - sec)
                                    }
                                }
                            )
                            Text(sec.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            recap?.let { data ->
                item(key = "detailed-stats") {
                    StudioSectionCard("Recap highlights") {
                        Text(
                            "Duration: ${formatMinutesText(data.totalListeningMs)} · Plays: ${data.qualifiedPlayCount} · Avg/day: ${formatMinutesText(data.averageDailyListeningMs)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Unique: ${data.uniqueSongs} songs · ${data.uniqueArtists} artists · ${data.uniqueAlbums} albums",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Streaks: ${data.currentStreakDays}d current / ${data.longestStreakDays}d longest · Peak: " +
                                "${data.mostActiveDay?.getDisplayName(TextStyle.FULL, Locale.getDefault()) ?: "—"} " +
                                "${data.mostActiveHour?.let { String.format(Locale.ROOT, "%02d:00", it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Source split: Offline ${formatMinutesText(data.offlineListeningMs)} · Online ${formatMinutesText(data.onlineListeningMs)} · Peak hour ${data.mostActiveHour?.let { String.format(Locale.ROOT, "%02d:00", it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (data.topSongs.isNotEmpty()) {
                            Text("Top songs (${data.topSongs.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.topSongs.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${formatMinutesText(entry.listenedMs)} · ${entry.plays} plays", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.topArtists.isNotEmpty()) {
                            Text("Top artists (${data.topArtists.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.topArtists.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${formatMinutesText(entry.listenedMs)} · ${entry.plays} plays", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.topAlbums.isNotEmpty()) {
                            Text("Top albums (${data.topAlbums.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.topAlbums.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${formatMinutesText(entry.listenedMs)} · ${entry.plays} plays", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.newlyDiscoveredArtists.isNotEmpty()) {
                            Text("Newly discovered artists (${data.newlyDiscoveredArtists.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.newlyDiscoveredArtists.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${formatMinutesText(entry.listenedMs)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.mostReplayedTracks.isNotEmpty()) {
                            Text("Most replayed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.mostReplayedTracks.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${entry.plays} plays (${formatMinutesText(entry.listenedMs)})", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.mostSkippedTracks.isNotEmpty()) {
                            Text("Most skipped", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.mostSkippedTracks.take(10).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${entry.skips} skips", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (storyOpen && recap != null && pages.isNotEmpty()) {
        RewindStory(checkNotNull(recap), customization, pages, currentPageIndex,
            viewModel::selectPage, { storyOpen = false }, { viewModel.savePngToGallery() }, exporting)
    }

    val currentFacets = recap?.facets
    if (activePicker != null && currentFacets != null) {
        val kind = checkNotNull(activePicker)
        val (title, options, selectedSet, apply) = when (kind) {
            FilterPickerKind.SONGS -> Quadruple(
                "Filter by songs",
                currentFacets.songs,
                filter.selectedSongKeys
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedSongKeys = next) } }
            FilterPickerKind.ARTISTS -> Quadruple(
                "Filter by artists",
                currentFacets.artists.map { it to it },
                filter.selectedArtists
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedArtists = next) } }
            FilterPickerKind.ALBUMS -> Quadruple(
                "Filter by albums",
                currentFacets.albums.map { it to it },
                filter.selectedAlbums
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedAlbums = next) } }
            FilterPickerKind.PLAYLISTS -> Quadruple(
                "Filter by playlists (membership)",
                currentFacets.playlists.map { it.id to "${it.name} (${if (it.isOnline) "Online" else "Offline"})" },
                filter.selectedPlaylistIds
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedPlaylistIds = next) } }
            FilterPickerKind.LANGUAGES -> Quadruple(
                "Filter by languages",
                currentFacets.languages.map { it to it },
                filter.selectedLanguages
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedLanguages = next) } }
            FilterPickerKind.GENRES -> Quadruple(
                "Filter by genres",
                currentFacets.genres.map { it to it },
                filter.selectedGenres
            ) { next: Set<String> -> viewModel.updateFilter { it.copy(selectedGenres = next) } }
        }
        MultiSelectFilterDialog(
            title = title,
            options = options,
            initialSelected = selectedSet,
            disclaimer = if (kind == FilterPickerKind.PLAYLISTS) {
                "Matches songs currently inside selected playlists (historical playback context may differ)."
            } else null,
            onDismiss = { activePicker = null },
            onApply = { chosen ->
                apply(chosen)
                activePicker = null
            }
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private fun com.example.laya.data.repository.RecapFilter.selectedSongsLabel() = selectedSongKeys
private fun badge(count: Int) = if (count > 0) " ($count)" else ""

@Composable
private fun StudioSectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun RewindStory(
    data: LayaRecapData, style: RecapCustomization, pages: List<RecapPage>,
    index: Int, select: (Int) -> Unit, close: () -> Unit, save: () -> Unit, exporting: Boolean
) {
    var paused by remember { mutableStateOf(false) }
    var elapsedMs by remember(index) { mutableStateOf(0L) }
    var held by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    LaunchedEffect(index, paused, held, reducedMotion) {
        if (!paused && !held && !reducedMotion && index < pages.lastIndex) {
            while (elapsedMs < 6500L) {
                delay(100)
                elapsedMs += 100
            }
            select(index + 1)
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LinearProgressIndicator(progress = { (index + if (reducedMotion || index == pages.lastIndex) 1f else elapsedMs / 6500f) / pages.size }, modifier = Modifier.fillMaxWidth(),
                color = Color.White, trackColor = Color.DarkGray)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Laya Rewind \u00b7 ${index + 1}/${pages.size}", Modifier.weight(1f), color = Color.White)
                TextButton(onClick = close) { Text("Close", color = Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().pointerInput(index) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    held = true
                    val start = down.position
                    val time = down.uptimeMillis
                    var end = start
                    var elapsed = 0L
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        end = change.position
                        elapsed = change.uptimeMillis - time
                    } while (event.changes.any { it.pressed })
                    held = false
                    val delta = end.x - start.x
                    if (kotlin.math.abs(delta) > 60f) select((index + if (delta < 0) 1 else -1).coerceIn(0, pages.lastIndex))
                    else if (elapsed < 400L) select((index + if (start.x > size.width / 2f) 1 else -1).coerceIn(0, pages.lastIndex))
                }
            }, contentAlignment = Alignment.Center) {
                RecapRenderedPreview(data, style, pages[index], Modifier.fillMaxSize(), ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { select((index - 1).coerceAtLeast(0)) }) { Text("Back", color = Color.White) }
                TextButton(onClick = { paused = !paused }) { Text(if (paused) "Resume" else "Pause", color = Color.White) }
                TextButton(onClick = save, enabled = !exporting) { Text("Save PNG", color = Color.White) }
                TextButton(onClick = { select((index + 1).coerceAtMost(pages.lastIndex)) }) { Text("Next", color = Color.White) }
            }
        }
    }
}

@Composable
private fun RecapRenderedPreview(data: LayaRecapData, style: RecapCustomization, page: RecapPage,
    modifier: Modifier = Modifier.fillMaxWidth().aspectRatio(style.aspectRatio.widthPx.toFloat() / style.aspectRatio.heightPx),
    contentScale: ContentScale = ContentScale.Fit) {
    val context = LocalContext.current
    var retry by remember { mutableStateOf(0) }
    val result by produceState<Result<android.graphics.Bitmap>?>(null, data, style, page, retry) {
        value = null
        delay(60)
        try {
            value = Result.success(withContext(Dispatchers.IO) {
                val artwork = RecapArtworkRenderer.loadArtworkBitmaps(context, data, style, page)
                RecapArtworkRenderer.renderPageBitmap(data, style, page, artwork, resolutionScale = 0.5f)
            })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { value = Result.failure(failure) }
    }
    val bitmap = result?.getOrNull()
    if (bitmap != null) {
        Image(bitmap = remember(bitmap) { bitmap.asImageBitmap() }, contentDescription = page.title,
            modifier = modifier.testTag("recap-preview-card"), contentScale = contentScale)
    } else if (result?.isFailure == true) {
        Text("Could not prepare recap preview.")
        TextButton(onClick = { retry++ }) { Text("Retry preview") }
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Preparing preview...", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MultiSelectFilterDialog(
    title: String,
    options: List<Pair<String, String>>,
    initialSelected: Set<String>,
    disclaimer: String?,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit
) {
    var selected by remember(options, initialSelected) { mutableStateOf(initialSelected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                disclaimer?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
                if (options.isEmpty()) {
                    Text("No recorded entries available for this filter yet.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(options, key = { it.first }) { (key, label) ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    selected = if (key in selected) selected - key else selected + key
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = key in selected,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + key else selected - key
                                    }
                                )
                                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(selected) }) { Text("Apply") }
        },
        dismissButton = {
            Row {
                if (selected.isNotEmpty()) {
                    TextButton(onClick = { selected = emptySet() }) { Text("Clear") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

private fun formatMinutesText(ms: Long): String {
    val mins = ms / 60_000L
    return if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
}
