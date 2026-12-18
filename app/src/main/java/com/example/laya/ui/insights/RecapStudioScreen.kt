package com.example.laya.ui.insights

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.LayaRecapData
import com.example.laya.data.repository.RecapRankedEntry
import com.example.laya.data.repository.RecapTimeRange
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.theme.LocalReducedMotion
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private enum class FilterPickerKind { SONGS, ARTISTS, ALBUMS, PLAYLISTS, LANGUAGES, GENRES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapStudioScreen(
    initialSource: InsightsSourceFilter = InsightsSourceFilter.BOTH,
    onBackClick: () -> Unit,
    viewModel: RecapStudioViewModel = hiltViewModel()
) {
    LaunchedEffect(initialSource) {
        viewModel.initializeSource(initialSource)
    }

    val context = LocalContext.current
    val filter by viewModel.filter.collectAsState()
    val customization by viewModel.customization.collectAsState()
    val recap by viewModel.recap.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val exporting by viewModel.exporting.collectAsState()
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

    var activePicker by remember { mutableStateOf<FilterPickerKind?>(null) }
    var customStartText by rememberSaveable(filter.range) {
        mutableStateOf((filter.customStart ?: LocalDate.now().minusDays(29)).toString())
    }
    var customEndText by rememberSaveable(filter.range) {
        mutableStateOf((filter.customEnd ?: LocalDate.now()).toString())
    }
    var customLimitText by rememberSaveable { mutableStateOf(filter.rankingLimit.toString()) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Laya Recap Studio") },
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
                    enabled = recap != null && !exporting,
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
                    enabled = recap != null && !exporting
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
                    enabled = recap != null && !exporting,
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
                        RecapLivePreviewCard(
                            recap = data,
                            customization = customization
                        )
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(3, 5, 10).forEach { limit ->
                            FilterChip(
                                selected = filter.rankingLimit == limit,
                                onClick = {
                                    customLimitText = limit.toString()
                                    viewModel.updateFilter { it.copy(rankingLimit = limit) }
                                },
                                label = { Text("Top $limit") }
                            )
                        }
                        OutlinedTextField(
                            value = customLimitText,
                            onValueChange = { raw ->
                                customLimitText = raw.filter(Char::isDigit).take(2)
                                customLimitText.toIntOrNull()?.takeIf { it in 1..25 }?.let { validLimit ->
                                    viewModel.updateFilter { it.copy(rankingLimit = validLimit) }
                                }
                            },
                            label = { Text("Custom") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.width(86.dp)
                        )
                    }
                }
            }

            item(key = "template-ratio") {
                StudioSectionCard("3. Template, Aspect Ratio & Colors") {
                    Text("Template", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(RecapTemplate.entries) { tpl ->
                            FilterChip(
                                selected = customization.template == tpl,
                                onClick = { viewModel.updateCustomization { it.copy(template = tpl) } },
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
                        Text("Show Laya branding")
                        Switch(
                            checked = customization.showBranding,
                            onCheckedChange = { checked -> viewModel.updateCustomization { it.copy(showBranding = checked) } }
                        )
                    }
                    RecapStatSection.entries.forEach { sec ->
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
                    StudioSectionCard("Full Recap Breakdown") {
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
                        if (data.mostReplayedTracks.isNotEmpty()) {
                            Text("Most replayed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.mostReplayedTracks.take(3).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${entry.plays} plays (${formatMinutesText(entry.listenedMs)})", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (data.mostSkippedTracks.isNotEmpty()) {
                            Text("Most skipped", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            data.mostSkippedTracks.take(3).forEachIndexed { i, entry ->
                                Text("${i + 1}. ${entry.title} — ${entry.skips} skips", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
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
private fun RecapLivePreviewCard(
    recap: LayaRecapData,
    customization: RecapCustomization
) {
    val reducedMotion = LocalReducedMotion.current
    val animDuration = if (reducedMotion) 0 else 480
    val targetMinutes = (recap.totalListeningMs / 60_000L).toInt()
    var cardsVisible by remember(recap.startDay, recap.endDay, customization.template) {
        mutableStateOf(reducedMotion)
    }
    LaunchedEffect(recap, customization.template, reducedMotion) {
        cardsVisible = true
    }

    val bgColor = Color(customization.backgroundArgb)
    val accentColor = Color(customization.accentArgb)
    val isLight = bgColor.luminance() > 0.55f
    val primaryInk = if (isLight) Color(0xFF121216) else Color(0xFFF5F5F7)
    val secondaryInk = if (isLight) Color(0xFF585862) else Color(0xFFA8ACB6)
    val ratio = customization.aspectRatio.widthPx.toFloat() / customization.aspectRatio.heightPx.toFloat()
    val locale = LocalConfiguration.current.locales[0]
    val fmt = remember(locale) { DateTimeFormatter.ofPattern("MMM d, yyyy", locale) }
    val bgBrush = remember(bgColor, accentColor, customization.template) {
        Brush.verticalGradient(
            listOf(
                if (customization.template == RecapTemplate.MIDNIGHT_GLASS) accentColor.copy(alpha = 0.16f) else bgColor,
                bgColor
            )
        )
    }
    val heading = when (customization.template) {
        RecapTemplate.ARTIST_SPOTLIGHT -> recap.topArtists.firstOrNull()?.title ?: "Laya Recap"
        RecapTemplate.ALBUM_MOSAIC -> "Album Mosaic"
        RecapTemplate.LISTENING_PORTRAIT -> "Listening Portrait"
        RecapTemplate.LANGUAGE_MIX -> "Language Mix"
        RecapTemplate.MIDNIGHT_GLASS -> "Midnight Recap"
        RecapTemplate.MINIMAL -> "Laya Recap"
    }

    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val cardWidth = if (ratio > 1f) maxWidth else minOf(maxWidth * 0.88f, 360.dp)
        Box(
            Modifier
                .width(cardWidth)
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(20.dp))
                .background(bgBrush)
                .background(bgColor.copy(alpha = if (customization.template == RecapTemplate.MIDNIGHT_GLASS) 0.84f else 1f))
                .border(1.dp, primaryInk.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                .padding(16.dp)
                .testTag("recap-preview-card")
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (customization.showBranding) {
                    Text(
                        "LAYA RECAP · ${customization.template.label.uppercase(Locale.ROOT)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(heading, style = MaterialTheme.typography.titleLarge, color = primaryInk, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${recap.startDay.format(fmt)} — ${recap.endDay.format(fmt)} · ${recap.filter.source.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryInk
                )

                if (recap.isEmpty) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No listening recorded for this selection.", color = secondaryInk, style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    AnimatedVisibility(
                        visible = cardsVisible,
                        enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 6 }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PreviewHeroBlock(
                                recap = recap,
                                customization = customization,
                                targetMinutes = targetMinutes,
                                animDurationMs = animDuration,
                                chartAnimDurationMs = if (reducedMotion) 0 else 650,
                                accentColor = accentColor,
                                primaryInk = primaryInk,
                                secondaryInk = secondaryInk
                            )
                            if (RecapStatSection.TOP_SONGS in customization.includedStats && recap.topSongs.isNotEmpty()) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                        .background(primaryInk.copy(alpha = 0.06f)).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("TOP SONGS", style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.Bold)
                                    recap.topSongs.take(3).forEachIndexed { idx, entry ->
                                        PreviewRankedLine(idx + 1, entry, customization.showArtwork, primaryInk, secondaryInk)
                                    }
                                }
                            }
                            if (RecapStatSection.TOP_ARTISTS in customization.includedStats &&
                                recap.topArtists.isNotEmpty() &&
                                customization.aspectRatio != RecapAspectRatio.SQUARE_1_1
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                        .background(primaryInk.copy(alpha = 0.06f)).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("TOP ARTISTS", style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.Bold)
                                    recap.topArtists.take(3).forEachIndexed { idx, entry ->
                                        PreviewRankedLine(idx + 1, entry, customization.showArtwork, primaryInk, secondaryInk, circular = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewHeroBlock(
    recap: LayaRecapData,
    customization: RecapCustomization,
    targetMinutes: Int,
    animDurationMs: Int,
    chartAnimDurationMs: Int,
    accentColor: Color,
    primaryInk: Color,
    secondaryInk: Color
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(primaryInk.copy(alpha = 0.07f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (customization.template) {
            RecapTemplate.ALBUM_MOSAIC -> {
                val tiles = remember(recap.topAlbums, recap.topSongs) {
                    recap.topAlbums.ifEmpty { recap.topSongs }.take(4)
                }
                if (customization.showArtwork && tiles.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tiles.forEach { entry ->
                            ArtworkImage(entry.artworkUri, size = 48.dp, shape = RoundedCornerShape(8.dp))
                        }
                    }
                }
                AnimatedMetricsSummary(
                    targetMinutes = targetMinutes,
                    targetPlays = recap.qualifiedPlayCount,
                    animDurationMs = animDurationMs,
                    textColor = accentColor
                )
            }
            RecapTemplate.ARTIST_SPOTLIGHT -> {
                val artist = recap.topArtists.firstOrNull()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (customization.showArtwork) ArtworkImage(artist?.artworkUri, size = 48.dp, shape = CircleShape)
                    Column {
                        Text(artist?.title ?: "—", color = primaryInk, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatMinutesText(artist?.listenedMs ?: 0L)} · ${artist?.plays ?: 0} plays", style = MaterialTheme.typography.bodySmall, color = secondaryInk)
                    }
                }
            }
            RecapTemplate.LISTENING_PORTRAIT -> {
                AnimatedPortraitStreakHeader(targetMinutes, recap.currentStreakDays, animDurationMs, accentColor)
                val pts = remember(recap.timeline) { recap.timeline.takeLast(10) }
                if (pts.isNotEmpty()) {
                    AnimatedPortraitBars(pts, recap.isEmpty, chartAnimDurationMs, accentColor)
                }
            }
            RecapTemplate.LANGUAGE_MIX -> {
                Text("Language mix", style = MaterialTheme.typography.labelLarge, color = accentColor, fontWeight = FontWeight.Bold)
                AnimatedLanguageMixBars(
                    languages = recap.topLanguages.take(3),
                    isEmpty = recap.isEmpty,
                    chartAnimDurationMs = chartAnimDurationMs,
                    primaryInk = primaryInk,
                    accentColor = accentColor
                )
            }
            RecapTemplate.MINIMAL, RecapTemplate.MIDNIGHT_GLASS -> {
                AnimatedMinimalHeroStats(
                    targetMinutes = targetMinutes,
                    targetPlays = recap.qualifiedPlayCount,
                    uniqueSongs = recap.uniqueSongs,
                    uniqueArtists = recap.uniqueArtists,
                    showOverview = RecapStatSection.OVERVIEW in customization.includedStats,
                    animDurationMs = animDurationMs,
                    accentColor = accentColor,
                    primaryInk = primaryInk
                )
            }
        }
    }
}

@Composable
private fun AnimatedMetricsSummary(
    targetMinutes: Int,
    targetPlays: Int,
    animDurationMs: Int,
    textColor: Color
) {
    val animatedMinutes by animateIntAsState(targetMinutes, tween(animDurationMs), label = "recap-minutes")
    val animatedPlays by animateIntAsState(targetPlays, tween(animDurationMs), label = "recap-plays")
    Text("${animatedMinutes}m · $animatedPlays plays", style = MaterialTheme.typography.titleMedium, color = textColor, fontWeight = FontWeight.Bold)
}

@Composable
private fun AnimatedPortraitStreakHeader(
    targetMinutes: Int,
    streakDays: Int,
    animDurationMs: Int,
    accentColor: Color
) {
    val animatedMinutes by animateIntAsState(targetMinutes, tween(animDurationMs), label = "recap-minutes")
    Text("${animatedMinutes}m · ${streakDays}d streak", style = MaterialTheme.typography.titleSmall, color = accentColor, fontWeight = FontWeight.Bold)
}

@Composable
private fun AnimatedPortraitBars(
    pts: List<com.example.laya.data.repository.RecapTimelinePoint>,
    isEmpty: Boolean,
    chartAnimDurationMs: Int,
    accentColor: Color
) {
    val chartProgress by animateFloatAsState(if (isEmpty) 0f else 1f, tween(chartAnimDurationMs), label = "recap-chart")
    val maxMs = remember(pts) { pts.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L)?.toFloat() ?: 1f }
    Row(Modifier.fillMaxWidth().height(42.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        pts.forEach { pt ->
            val frac = ((pt.totalMs / maxMs) * chartProgress).coerceIn(0.08f, 1f)
            Box(Modifier.weight(1f).fillMaxHeight(frac).clip(RoundedCornerShape(3.dp)).background(accentColor))
        }
    }
}

@Composable
private fun AnimatedLanguageMixBars(
    languages: List<com.example.laya.data.repository.RecapDistributionEntry>,
    isEmpty: Boolean,
    chartAnimDurationMs: Int,
    primaryInk: Color,
    accentColor: Color
) {
    val chartProgress by animateFloatAsState(if (isEmpty) 0f else 1f, tween(chartAnimDurationMs), label = "recap-chart")
    languages.forEach { lang ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(lang.label, Modifier.width(74.dp), style = MaterialTheme.typography.labelSmall, color = primaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(primaryInk.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth((lang.share * chartProgress).coerceIn(0.05f, 1f)).fillMaxHeight().background(accentColor))
            }
        }
    }
}

@Composable
private fun AnimatedMinimalHeroStats(
    targetMinutes: Int,
    targetPlays: Int,
    uniqueSongs: Int,
    uniqueArtists: Int,
    showOverview: Boolean,
    animDurationMs: Int,
    accentColor: Color,
    primaryInk: Color
) {
    val animatedMinutes by animateIntAsState(targetMinutes, tween(animDurationMs), label = "recap-minutes")
    Text("${animatedMinutes} min", style = MaterialTheme.typography.headlineMedium, color = accentColor, fontWeight = FontWeight.Bold)
    if (showOverview) {
        val animatedPlays by animateIntAsState(targetPlays, tween(animDurationMs), label = "recap-plays")
        Text(
            "$animatedPlays plays · $uniqueSongs songs · $uniqueArtists artists",
            style = MaterialTheme.typography.bodySmall,
            color = primaryInk
        )
    }
}

@Composable
private fun PreviewRankedLine(
    rank: Int,
    entry: RecapRankedEntry,
    showArtwork: Boolean,
    primaryInk: Color,
    secondaryInk: Color,
    circular: Boolean = false
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showArtwork) {
            ArtworkImage(entry.artworkUri, size = 24.dp, shape = if (circular) CircleShape else RoundedCornerShape(4.dp))
        }
        Text(
            "$rank. ${entry.title}",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = primaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(formatMinutesText(entry.listenedMs), style = MaterialTheme.typography.labelSmall, color = secondaryInk)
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
