package com.example.laya.ui.settings

import android.net.Uri
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.BuildConfig
import com.example.laya.data.local.preferences.HomeSource
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.data.local.preferences.StreamingQuality
import com.example.laya.playback.player.SleepTimerMode
import com.example.laya.ui.theme.AccentColor
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.ThemeMode
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onOpenSoundStudio: () -> Unit,
    onNavigateIconAudit: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.preferences.collectAsState()
    val onlineAutoplay by viewModel.onlineAutoplay.collectAsState()
    val backupStatus by viewModel.backupStatus.collectAsState()
    val personalizationEnabled by viewModel.personalizationEnabled.collectAsState()
    val discoveryIntensity by viewModel.discoveryIntensity.collectAsState()
    val resonanceStatus by viewModel.resonanceStatus.collectAsState()
    val lyricsStatus by viewModel.lyricsStatus.collectAsState()
    val insightsStatus by viewModel.insightsStatus.collectAsState()
    val streamingStatus by viewModel.streamingStatus.collectAsState()
    val soundStudioState by viewModel.soundStudioState.collectAsState()
    val telemetry by viewModel.audioTelemetry.collectAsState()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsState()
    val currentSong by viewModel.currentSong.collectAsState()
    val confirmedBitrates by viewModel.confirmedBitrates.collectAsState()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var confirmResetPersonalization by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val accent = LocalAccentColor.current
    val view = LocalView.current
    val uriHandler = LocalUriHandler.current

    fun matchesCategory(vararg terms: String): Boolean {
        val q = searchQuery.trim()
        if (q.isEmpty()) return true
        return terms.any { it.contains(q, ignoreCase = true) }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportBackup(it) }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.importBackup(it) }
    }

    val exportDiagnosticsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportDiagnostics(it) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp),
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = { showAboutDialog = true }) {
                Icon(Icons.Default.Info, contentDescription = "About LAYA")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search settings, Sound Studio, lyrics, downloads...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .testTag("settings-search")
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 3. Sound Studio (pinned at top so it is immediately reachable)
            if (matchesCategory("Sound Studio", "Equalizer", "EQ", "DSP", "Spatial", "Compressor", "Limiter", "Bass", "Audio")) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Output Route: ${soundStudioState.capabilities.activeRoute.label} (${soundStudioState.capabilities.deviceName})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Chain: ${soundStudioState.chainSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Button(
                                onClick = onOpenSoundStudio,
                                modifier = Modifier.testTag("settings-open-sound-studio")
                            ) {
                                Text("Sound Studio")
                            }
                        }
                    }
                }
                item { HorizontalDivider() }
            }

            // 1. Appearance
            if (matchesCategory("Appearance", "Theme", "Accent", "Motion", "Dark", "Light", "Animated", "Artwork")) {
                item { SectionHeader("Appearance") }
                item {
                    Text("Theme", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = prefs.themeMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    viewModel.setThemeMode(mode)
                                },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent,
                                    selectedLabelColor = if (accent == AccentColor.MINIMAL_WHITE.color) Color.Black else Color.White
                                )
                            )
                        }
                    }
                }
                item {
                    Text("Accent Color", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(AccentColor.entries, key = { it.name }) { item ->
                            val isSelected = prefs.accentColor == item
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(item.color)
                                    .border(
                                        width = if (isSelected) 3.dp else 0.dp,
                                        color = if (isSelected) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        viewModel.setAccentColor(item)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (item == AccentColor.MINIMAL_WHITE) Color.Black else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    SettingsSwitchRow(
                        title = "Reduced Motion",
                        subtitle = "Disables non-essential animations, rotation, and blur",
                        checked = prefs.reducedMotion,
                        onCheckedChange = { viewModel.setReducedMotion(it) }
                    )
                }
                item {
                    SettingsSwitchRow(
                        title = "Animated Artwork",
                        subtitle = "Subtle vinyl and artwork transitions when Reduced Motion is off",
                        checked = prefs.animatedArtwork,
                        onCheckedChange = { viewModel.setAnimatedArtwork(it) }
                    )
                }
                item { HorizontalDivider() }
            }

            // 2. Playback
            if (matchesCategory("Playback", "Player Layout", "Swipe", "Double Tap", "Gestures", "Sleep Timer", "Timer", "Gapless")) {
                item { SectionHeader("Playback") }
                item {
                    SettingsSwitchRow(
                        title = "Gapless Playback",
                        subtitle = "Eliminate unnecessary silence between consecutive tracks whenever supported.",
                        checked = prefs.gaplessPlayback,
                        onCheckedChange = viewModel::setGaplessPlayback
                    )
                }
                item {
                    Text("Player Layout", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerLayout.entries.forEach { layout ->
                            val selected = prefs.playerLayout == layout
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    viewModel.setPlayerLayout(layout)
                                },
                                label = { Text(layout.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent,
                                    selectedLabelColor = if (accent == AccentColor.MINIMAL_WHITE.color) Color.Black else Color.White
                                )
                            )
                        }
                    }
                }
                item {
                    SettingsSwitchRow(
                        title = "Swipe on Artwork to Skip",
                        subtitle = "Gesture control on player page",
                        checked = prefs.gestureArtworkSwipe,
                        onCheckedChange = { viewModel.setGestureArtworkSwipe(it) }
                    )
                }
                item {
                    SettingsSwitchRow(
                        title = "Double Tap to Like",
                        subtitle = "Quickly add to favorites",
                        checked = prefs.gestureDoubleTapLike,
                        onCheckedChange = { viewModel.setGestureDoubleTapLike(it) }
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SleepTimerStatusTitle(
                            sleepTimerMode = sleepTimerMode,
                            remainingFlow = viewModel.sleepTimerRemainingSeconds
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = sleepTimerMode is SleepTimerMode.Minutes && (sleepTimerMode as SleepTimerMode.Minutes).totalMinutes == 15,
                                onClick = { viewModel.startSleepTimerMinutes(15) },
                                label = { Text("15m") }
                            )
                            FilterChip(
                                selected = sleepTimerMode is SleepTimerMode.Minutes && (sleepTimerMode as SleepTimerMode.Minutes).totalMinutes == 30,
                                onClick = { viewModel.startSleepTimerMinutes(30) },
                                label = { Text("30m") }
                            )
                            FilterChip(
                                selected = sleepTimerMode == SleepTimerMode.EndOfSong,
                                onClick = { viewModel.setSleepTimerEndOfSong() },
                                label = { Text("End of Song") }
                            )
                            FilterChip(
                                selected = sleepTimerMode == SleepTimerMode.EndOfQueue,
                                onClick = { viewModel.setSleepTimerEndOfQueue() },
                                label = { Text("End of Queue") }
                            )
                            if (sleepTimerMode != SleepTimerMode.None) {
                                FilterChip(
                                    selected = false,
                                    onClick = { viewModel.cancelSleepTimer() },
                                    label = { Text("Turn Off") }
                                )
                            }
                        }
                    }
                }
                item { HorizontalDivider() }
            }

            // 4. Streaming
            if (matchesCategory("Streaming", "Quality", "Bitrate", "Wi-Fi", "Mobile", "Autoplay", "Online")) {
                item { SectionHeader("Streaming") }
                item {
                    SettingsSwitchRow(
                        title = "Online autoplay",
                        subtitle = "Continue with related songs when the queue ends",
                        checked = onlineAutoplay,
                        onCheckedChange = viewModel::setOnlineAutoplay
                    )
                }
                items(listOf(false, true)) { mobile ->
                    Text(if (mobile) "Mobile data quality" else "Wi-Fi quality", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(StreamingQuality.entries) { quality ->
                            val selected = if (mobile) prefs.mobileStreamingQuality else prefs.wifiStreamingQuality
                            FilterChip(
                                selected = selected == quality,
                                onClick = { viewModel.setStreamingQuality(quality, mobile) },
                                label = { Text(quality.label) }
                            )
                        }
                    }
                }
                item { HorizontalDivider() }
            }

            // 5. Downloads (Explicitly hidden in Offline mode)
            if (prefs.homeSource == HomeSource.ONLINE && matchesCategory("Downloads", "Offline", "Wi-Fi", "Cache")) {
                item { SectionHeader("Downloads") }
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings-downloads-section"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SettingsSwitchRow(
                            title = "Wi-Fi only downloads",
                            subtitle = "Pause or defer online song downloads while on mobile data",
                            checked = prefs.wifiOnlyDownloads,
                            onCheckedChange = viewModel::setWifiOnlyDownloads
                        )
                    }
                }
                item { HorizontalDivider() }
            }

            // 6. Lyrics
            if (matchesCategory("Lyrics", "LRCLIB", "Synced", "LRC", "Cache", "Upload")) {
                item { SectionHeader("Lyrics") }
                item {
                    SettingsSwitchRow(
                        title = "Auto-fetch Synced Lyrics (LRCLIB)",
                        subtitle = "Automatically look up time-synced lyrics on LRCLIB when no manual or embedded lyrics exist",
                        checked = prefs.autoLyricsEnabled,
                        onCheckedChange = viewModel::setAutoLyricsEnabled
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = viewModel::clearRemoteLyricsCache) {
                            Text("Clear Cached Remote Lyrics")
                        }
                        lyricsStatus?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = accent)
                        }
                        Text(
                            text = "Manual .lrc / .txt file upload applies to local tracks only; online tracks rely on LRCLIB lookup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item { HorizontalDivider() }
            }

            // 7. Library / Playlists
            if (matchesCategory("Library", "Playlists", "Duration", "Folders", "Filter")) {
                item { SectionHeader("Library & Playlists") }
                item {
                    Column {
                        Text(
                            text = "Minimum Track Duration (${prefs.minDurationSec}s)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Exclude short voice notes or system sound clips during local library scan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = prefs.minDurationSec.toFloat(),
                            onValueChange = { viewModel.setMinDurationSec(it.toInt()) },
                            valueRange = 0f..120f,
                            steps = 11,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                    }
                }
                item { HorizontalDivider() }
            }

            // 8. Insights / Privacy
            if (matchesCategory("Insights", "Privacy", "Resonance", "Recommendations", "Personalization", "Discovery", "History")) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionHeader("Insights & Privacy")
                        Text(
                            text = "Resonance Recommendations",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        SettingsSwitchRow(
                            title = "Personalized Recommendations",
                            subtitle = "Learn taste on-device from completions, skips and favourites",
                            checked = personalizationEnabled,
                            onCheckedChange = viewModel::setPersonalizationEnabled
                        )
                        Text(
                            text = "Discovery intensity (${(discoveryIntensity * 100).roundToInt()}%)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Balance familiar favourites with adjacent discoveries",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = discoveryIntensity,
                            onValueChange = viewModel::setDiscoveryIntensity,
                            valueRange = 0f..1f,
                            enabled = personalizationEnabled,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { confirmResetPersonalization = true }) {
                                Text("Reset personalization")
                            }
                            OutlinedButton(onClick = { confirmClearHistory = true }) {
                                Text("Clear Listening History")
                            }
                        }
                        resonanceStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent, modifier = Modifier.padding(top = 6.dp)) }
                        insightsStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
                item { HorizontalDivider() }
            }

            // 9. Backup & Restore
            if (matchesCategory("Backup", "Restore", "Export", "Import", "JSON")) {
                item { SectionHeader("Backup & Restore") }
                item {
                    Text(
                        text = "Export or restore device playlists, favorites, imported lyrics and song bookmarks as JSON.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                exportBackupLauncher.launch("laya_backup_${System.currentTimeMillis()}.json")
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Export Backup") }
                        OutlinedButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Import Backup") }
                    }
                    backupStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = accent, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                item { HorizontalDivider() }
            }

            // 10. Diagnostics / About
            if (matchesCategory("Diagnostics", "About", "Version", "Route", "Format", "GitHub", "Logs", "Export")) {
                item { SectionHeader("Diagnostics & About") }
                item {
                    val bitrateText = currentSong?.let { active ->
                        confirmedBitrates[active.stableSongKey]?.let { "$it kbps" }
                    }
                    val activeFormat = buildString {
                        if (telemetry.sampleRateHz > 0) {
                            append("${telemetry.sampleRateHz} Hz • ${telemetry.channelCount} ch")
                            if (bitrateText != null) append(" • $bitrateText")
                        } else if (bitrateText != null) {
                            append(bitrateText)
                        } else {
                            append("Idle (no active stream)")
                        }
                    }
                    val recentEvents = remember(soundStudioState.telemetry) { viewModel.recentDiagnosticEvents() }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Laya v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})", fontWeight = FontWeight.SemiBold)
                            Text("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.SUPPORTED_ABIS.joinToString()}", style = MaterialTheme.typography.bodySmall)
                            Text("Output Route: ${soundStudioState.capabilities.activeRoute.label} (${soundStudioState.capabilities.deviceName})", style = MaterialTheme.typography.bodySmall)
                            Text("Effects: ${soundStudioState.capabilities.supportedEffectsSummary}", style = MaterialTheme.typography.bodySmall)
                            Text("Playback Format: $activeFormat", style = MaterialTheme.typography.bodySmall)
                            if (recentEvents.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Recent Redacted Events:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                recentEvents.take(5).forEach { line ->
                                    Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { exportDiagnosticsLauncher.launch("laya-diagnostics.txt") }) {
                                    Text("Export Diagnostics")
                                }
                                OutlinedButton(onClick = {
                                    runCatching { uriHandler.openUri("https://github.com/Srikanthmadhan/Laya") }
                                }) {
                                    Text("GitHub Repository")
                                }
                            }
                            streamingStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }
                        }
                    }
                }

                if (onNavigateIconAudit != null) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateIconAudit() },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Icon Audit & Verification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("Inspect every vector icon in the app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.Info, contentDescription = null, tint = accent)
                            }
                        }
                    }
                }

                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAboutDialog = true },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("About LAYA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} • Architecture & Credits",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Default.Info, contentDescription = null, tint = accent)
                        }
                    }
                }
            }
        }
    }

    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
    if (confirmResetPersonalization) {
        AlertDialog(
            onDismissRequest = { confirmResetPersonalization = false },
            title = { Text("Reset personalization?") },
            text = { Text("Clears learned Resonance feedback, bandit weights and Not Interested exclusions on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetPersonalization()
                    confirmResetPersonalization = false
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetPersonalization = false }) { Text("Cancel") }
            }
        )
    }
    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear listening history?") },
            text = { Text("Clears recorded local and online listening stats and Resonance event history on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearListeningHistory()
                    confirmClearHistory = false
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LocalAccentColor.current
            )
        )
    }
}

@Composable
private fun SleepTimerStatusTitle(
    sleepTimerMode: SleepTimerMode,
    remainingFlow: kotlinx.coroutines.flow.StateFlow<Int>
) {
    val timerStatus = when (sleepTimerMode) {
        SleepTimerMode.None -> "Off"
        is SleepTimerMode.Minutes -> {
            val remaining by remainingFlow.collectAsState()
            "${remaining / 60}m ${remaining % 60}s remaining"
        }
        SleepTimerMode.EndOfSong -> "Stops after current song"
        SleepTimerMode.EndOfQueue -> "Stops at end of queue"
    }
    Text(
        text = "Sleep Timer ($timerStatus)",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.testTag("settings-sleep-timer-status")
    )
}
