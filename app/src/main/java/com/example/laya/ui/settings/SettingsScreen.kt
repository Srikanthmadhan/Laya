package com.example.laya.ui.settings

import android.net.Uri
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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

private enum class SettingsCategory(val title: String, val description: String, val icon: ImageVector) {
    APPEARANCE("Appearance", "Theme, colors and motion", Icons.Default.Settings),
    PLAYER("Player", "Layouts, artwork and progress", Icons.Default.MusicNote),
    LYRICS("Lyrics", "Focus, Classic and lyric sources", Icons.Default.LibraryMusic),
    AUDIO("Audio & Playback", "Sound Studio, gapless and sleep timer", Icons.Default.Tune),
    STREAMING("Streaming & Downloads", "Network quality and downloads", Icons.Default.Download),
    LIBRARY("Library & Playlists", "Scanning, track filters and playlists", Icons.Default.LibraryMusic),
    RESONANCE("Resonance", "Autoplay and personalized recommendations", Icons.Default.Tune),
    NOTIFICATIONS("Notifications & Widgets", "Android notification controls", Icons.Default.Settings),
    INSIGHTS("Insights & Recap", "Listening history and analytics", Icons.Default.BarChart),
    DATA("Data & Storage", "Portable backup and restore", Icons.Default.History),
    ABOUT("About Laya", "Version, diagnostics and credits", Icons.Default.Info)
}

private data class SettingsSearchEntry(val category: SettingsCategory, val title: String, val description: String = "")

private val settingsSearchEntries = listOf(
        SettingsSearchEntry(SettingsCategory.APPEARANCE, "Theme", "Dark, light and system"),
        SettingsSearchEntry(SettingsCategory.APPEARANCE, "Accent Color", "Interface colors"),
        SettingsSearchEntry(SettingsCategory.APPEARANCE, "Reduced Motion", "Animations, rotation and blur"),
        SettingsSearchEntry(SettingsCategory.APPEARANCE, "Background", "Static artwork gradient, solid color and AMOLED"),
        SettingsSearchEntry(SettingsCategory.APPEARANCE, "Disable visual effects", "Artwork and player effects"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Player Layout", "Classic and vinyl"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Animate vinyl artwork", "Rotation during playback"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Progress style", "Minimal, capsule, classic, wave, segmented"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Track thickness", "Progress bar width"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Show seek handle", "Scrubbing control"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Show remaining time", "Player time labels"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Animate wave", "Progress motion"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Swipe on Artwork to Skip", "Player gesture"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Double Tap to Like", "Favorites gesture"),
        SettingsSearchEntry(SettingsCategory.PLAYER, "Reset appearance", "Player appearance defaults"),
        SettingsSearchEntry(SettingsCategory.LYRICS, "Focus Appearance", "Classic, opacity, blur, active scaling and text size"),
        SettingsSearchEntry(SettingsCategory.LYRICS, "Auto-fetch Synced Lyrics (LRCLIB)", "Automatically find time-synced lyrics"),
        SettingsSearchEntry(SettingsCategory.LYRICS, "Clear Cached Remote Lyrics", "Remote lyric storage"),
        SettingsSearchEntry(SettingsCategory.AUDIO, "Sound Studio", "Equalizer, DSP, spatial, compressor, limiter, bass"),
        SettingsSearchEntry(SettingsCategory.AUDIO, "Gapless Playback", "Continuous audio"),
        SettingsSearchEntry(SettingsCategory.AUDIO, "Sleep Timer", "Minutes or end of song or queue"),
        SettingsSearchEntry(SettingsCategory.STREAMING, "Streaming quality", "Wi-Fi, mobile data and bitrate"),
        SettingsSearchEntry(SettingsCategory.STREAMING, "Wi-Fi only downloads", "Defer downloads on mobile data"),
        SettingsSearchEntry(SettingsCategory.LIBRARY, "Swipe actions in song lists", "Play Next and Add to Queue"),
        SettingsSearchEntry(SettingsCategory.LIBRARY, "Minimum Track Duration", "Exclude short clips during scan"),
        SettingsSearchEntry(SettingsCategory.LIBRARY, "Open library", "Scan local music and browse folders"),
        SettingsSearchEntry(SettingsCategory.LIBRARY, "Online playlists", "Manage playlists, Spotify migration"),
        SettingsSearchEntry(SettingsCategory.RESONANCE, "Online autoplay", "Continue at queue end"),
        SettingsSearchEntry(SettingsCategory.RESONANCE, "Personalized Recommendations", "Discovery intensity and Reset personalization"),
        SettingsSearchEntry(SettingsCategory.NOTIFICATIONS, "Notification settings", "Media notification and lockscreen OS controls"),
        SettingsSearchEntry(SettingsCategory.INSIGHTS, "Clear Listening History", "Remove recorded analytics"),
        SettingsSearchEntry(SettingsCategory.INSIGHTS, "Open Unified Insights", "Calendar, analytics exports and Rewind"),
        SettingsSearchEntry(SettingsCategory.DATA, "Backup & Restore", "Export Backup, Import Backup, JSON, playlists, favorites and lyrics"),
        SettingsSearchEntry(SettingsCategory.ABOUT, "Software Update", "GitHub release, Check for Updates, download and install"),
        SettingsSearchEntry(SettingsCategory.ABOUT, "Diagnostics", "Playback route, format, logs, Export Diagnostics and GitHub Repository"),
        SettingsSearchEntry(SettingsCategory.ABOUT, "Icon Audit & Verification", "Inspect app icons"),
        SettingsSearchEntry(SettingsCategory.ABOUT, "About Laya", "Version and architecture")
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onOpenSoundStudio: () -> Unit,
    onNavigateIconAudit: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    onOpenInsights: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    onOpenOnlinePlaylists: (() -> Unit)? = null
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
    var category by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var selectedSetting by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmResetPersonalization by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showLyricsAppearance by rememberSaveable { mutableStateOf(false) }

    val accent = LocalAccentColor.current
    val view = LocalView.current
    val uriHandler = LocalUriHandler.current

    val context = LocalContext.current
    val appVersion = remember(context) { com.example.laya.installedAppVersion(context) }
    fun back() {
        if (category != null) { category = null; selectedSetting = null }
        else onBackClick()
    }
    BackHandler(enabled = category != null && !showLyricsAppearance) { back() }
    fun LazyListScope.setting(title: String, content: @Composable LazyItemScope.() -> Unit) {
        if (selectedSetting == null || selectedSetting == title) item(key = title, content = content)
    }
    fun openCategory(next: SettingsCategory, setting: String? = null) {
        category = next
        selectedSetting = setting
        if (setting == "Focus Appearance") showLyricsAppearance = true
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

    if (showLyricsAppearance) {
        LyricsAppearanceScreen(
            preferences = prefs,
            onModeChange = viewModel::setProgressiveLyrics,
            onBlurChange = viewModel::setDepthBlur,
            onScaleChange = viewModel::setActiveScaling,
            onSizeChange = viewModel::setLyricSize,
            onOpacityChange = viewModel::setFocusOpacity,
            onPositionBlurChange = viewModel::setFocusBlur,
            onResetFocus = viewModel::resetFocusAppearance,
            onBack = { showLyricsAppearance = false },
            modifier = modifier
        )
        return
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
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = category?.title ?: "Settings",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp),
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = { showAboutDialog = true }) {
                Icon(Icons.Default.Info, contentDescription = "About LAYA")
            }
        }

        if (category == null) OutlinedTextField(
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

        if (category != null && selectedSetting != null) {
            TextButton(onClick = { selectedSetting = null }, modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("Show all in ${category?.title}")
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (category == null) {
                val query = searchQuery.trim()
                if (query.isEmpty()) {
                    items(SettingsCategory.entries, key = { it.name }) { entry ->
                        SettingsCategoryRow(entry.title, entry.description, entry.icon) { openCategory(entry) }
                    }
                } else {
                    val categories = SettingsCategory.entries.filter {
                        "${it.title} ${it.description}".contains(query, ignoreCase = true)
                    }
                    val results = settingsSearchEntries.filter { entry ->
                        "${entry.title} ${entry.description}".contains(query, ignoreCase = true) &&
                            (entry.title != "Wi-Fi only downloads" || prefs.homeSource == HomeSource.ONLINE) &&
                            (entry.title != "Animate wave" || (prefs.progressStyle == "Wave" && !prefs.effectsDisabled)) &&
                            (entry.title != "Animate vinyl artwork" || !prefs.effectsDisabled) &&
                            (entry.title != "Icon Audit & Verification" || onNavigateIconAudit != null)
                    }
                    items(categories, key = { "category:${it.name}" }) { entry ->
                        SettingsCategoryRow(entry.title, entry.description, entry.icon) { openCategory(entry) }
                    }
                    items(results, key = { "setting:${it.title}" }) { entry ->
                        SettingsCategoryRow(entry.title, entry.category.title + "  /  " + entry.description, entry.category.icon) {
                            openCategory(entry.category, entry.title)
                        }
                    }
                    if (categories.isEmpty() && results.isEmpty()) item { Text("No matching settings") }
                }
            }

            // 3. Sound Studio (pinned at top so it is immediately reachable)
            if (category == SettingsCategory.AUDIO) {
                setting("Gapless Playback") {
                    SettingsSwitchRow(
                        title = "Gapless Playback",
                        subtitle = "Eliminate unnecessary silence between consecutive tracks whenever supported.",
                        checked = prefs.gaplessPlayback,
                        onCheckedChange = viewModel::setGaplessPlayback
                    )
                }
                setting("Sleep Timer") {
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
                setting("Sound Studio") {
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
            if (category == SettingsCategory.APPEARANCE) {
                item { SectionHeader("Appearance") }
                setting("Theme") {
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
                setting("Accent Color") {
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
                setting("Reduced Motion") {
                    SettingsSwitchRow(
                        title = "Reduced Motion",
                        subtitle = "Disables non-essential animations, rotation, and blur",
                        checked = prefs.reducedMotion,
                        onCheckedChange = { viewModel.setReducedMotion(it) }
                    )
                }
                setting("Background") { PlayerChoice("Background", prefs.backgroundStyle, listOf("Artwork Gradient", "Solid Artwork Color", "AMOLED Black"), viewModel::setBackgroundStyle) }
                setting("Disable visual effects") { SettingsSwitchRow(title = "Disable visual effects", subtitle = "", checked = prefs.effectsDisabled, onCheckedChange = viewModel::setEffectsDisabled) }
                item { HorizontalDivider() }
            }

            if (category == SettingsCategory.PLAYER) {
                item { SectionHeader("Player appearance") }
                if (!prefs.effectsDisabled) setting("Animate vinyl artwork") {
                    SettingsSwitchRow(
                        title = "Animate vinyl artwork",
                        subtitle = "Rotate the vinyl layout during playback",
                        checked = prefs.animatedArtwork,
                        onCheckedChange = viewModel::setAnimatedArtwork
                    )
                }
                if (selectedSetting == null || selectedSetting == "Progress style") item { com.example.laya.ui.player.ProgressTrack(prefs.progressStyle, .4f, .72f, accent, prefs.progressThickness, prefs.waveMotion && !prefs.reducedMotion && !prefs.effectsDisabled) }
                setting("Progress style") { PlayerChoice("Progress style", prefs.progressStyle, listOf("Minimal", "Capsule", "Classic", "Wave", "Segmented"), viewModel::setProgressStyle) }
                setting("Track thickness") { Column { Text("Track thickness (${prefs.progressThickness} dp)"); Slider(value = prefs.progressThickness.toFloat(), onValueChange = { viewModel.setProgressThickness(it.toInt()) }, valueRange = 2f..10f, steps = 7) } }
                setting("Show seek handle") { SettingsSwitchRow(title = "Show seek handle", subtitle = "", checked = prefs.seekHandle, onCheckedChange = viewModel::setSeekHandle) }
                setting("Show remaining time") { SettingsSwitchRow(title = "Show remaining time", subtitle = "", checked = prefs.remainingTime, onCheckedChange = viewModel::setRemainingTime) }
                if (!prefs.effectsDisabled && prefs.progressStyle == "Wave") setting("Animate wave") { SettingsSwitchRow(title = "Animate wave", subtitle = "", checked = prefs.waveMotion, onCheckedChange = viewModel::setWaveMotion) }
                setting("Reset appearance") { androidx.compose.material3.TextButton(onClick = {
                    viewModel.setBackgroundStyle("Artwork Gradient")
                    viewModel.setEffectsDisabled(false)
                    viewModel.setProgressStyle("Classic")
                    viewModel.setProgressThickness(4)
                    viewModel.setSeekHandle(true)
                    viewModel.setRemainingTime(false)
                    viewModel.setWaveMotion(true)
                    viewModel.setAnimatedArtwork(true)
                }) { Text("Reset appearance") } }
                item { HorizontalDivider() }
            }

            // 2. Playback
            if (category == SettingsCategory.PLAYER) {
                item { SectionHeader("Playback") }
                setting("Player Layout") {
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
                setting("Swipe on Artwork to Skip") {
                    SettingsSwitchRow(
                        title = "Swipe on Artwork to Skip",
                        subtitle = "Gesture control on player page",
                        checked = prefs.gestureArtworkSwipe,
                        onCheckedChange = { viewModel.setGestureArtworkSwipe(it) }
                    )
                }
                setting("Double Tap to Like") {
                    SettingsSwitchRow(
                        title = "Double Tap to Like",
                        subtitle = "Quickly add to favorites",
                        checked = prefs.gestureDoubleTapLike,
                        onCheckedChange = { viewModel.setGestureDoubleTapLike(it) }
                    )
                }
                item { HorizontalDivider() }
            }

            // 4. Streaming
            if (category == SettingsCategory.STREAMING) {
                item { SectionHeader("Streaming") }
                if (selectedSetting == null || selectedSetting == "Streaming quality") items(listOf(false, true)) { mobile ->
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
            if (prefs.homeSource == HomeSource.ONLINE && category == SettingsCategory.STREAMING) {
                item { SectionHeader("Downloads") }
                setting("Wi-Fi only downloads") {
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

            if (category == SettingsCategory.LYRICS) {
                item { SectionHeader("Lyrics appearance") }
                setting("Focus Appearance") {
                    Card(
                        onClick = { showLyricsAppearance = true },
                        modifier = Modifier.fillMaxWidth().testTag("settings-lyrics-appearance")
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Focus Appearance", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(if (prefs.progressiveLyrics) "Focus" else "Classic", color = accent)
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
                item { HorizontalDivider() }
            }

            // 6. Lyrics
            if (category == SettingsCategory.LYRICS) {
                item { SectionHeader("Lyrics sources") }
                setting("Auto-fetch Synced Lyrics (LRCLIB)") {
                    SettingsSwitchRow(
                        title = "Auto-fetch Synced Lyrics (LRCLIB)",
                        subtitle = "Automatically look up time-synced lyrics on LRCLIB when no manual or embedded lyrics exist",
                        checked = prefs.autoLyricsEnabled,
                        onCheckedChange = viewModel::setAutoLyricsEnabled
                    )
                }
                setting("Clear Cached Remote Lyrics") {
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
            if (category == SettingsCategory.LIBRARY) {
                item { SectionHeader("Library & Playlists") }
                setting("Swipe actions in song lists") { SettingsSwitchRow("Swipe actions in song lists", "Right: Play Next | Left: Add to Queue",
                    prefs.songListSwipeActions, viewModel::setSongListSwipeActions) }

                setting("Minimum Track Duration") {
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
            if (category == SettingsCategory.RESONANCE) {
                setting("Online autoplay") {
                    SettingsSwitchRow(
                        title = "Online autoplay",
                        subtitle = "Continue with related songs when the queue ends",
                        checked = onlineAutoplay,
                        onCheckedChange = viewModel::setOnlineAutoplay
                    )
                }
                setting("Personalized Recommendations") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionHeader("Resonance")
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
                        }
                        resonanceStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
                item { HorizontalDivider() }
            }

            if (category == SettingsCategory.INSIGHTS) {
                setting("Open Unified Insights") {
                    Button(onClick = { onOpenInsights?.invoke() }, enabled = onOpenInsights != null) { Text("Open Unified Insights") }
                    Text("Listening activity, calendar, export and Laya Rewind", style = MaterialTheme.typography.bodySmall)
                }
                setting("Clear Listening History") {
                    OutlinedButton(onClick = { confirmClearHistory = true }) { Text("Clear Listening History") }
                    insightsStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }
                }
            }
            if (category == SettingsCategory.NOTIFICATIONS) {
                setting("Notification settings") {
                    Text("Manage Laya media notifications and lockscreen visibility in Android settings.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }
                    }) { Text("Notification settings") }
                }
            }
            if (category == SettingsCategory.LIBRARY) {
                setting("Open library") {
                    OutlinedButton(onClick = { onOpenLibrary?.invoke() }, enabled = onOpenLibrary != null) { Text("Open library") }
                    Text("Scan music and browse the local library", style = MaterialTheme.typography.bodySmall)
                }
                setting("Online playlists") {
                    OutlinedButton(onClick = { onOpenOnlinePlaylists?.invoke() }, enabled = onOpenOnlinePlaylists != null) { Text("Online playlists") }
                    Text("Manage playlists and migrate Spotify playlists", style = MaterialTheme.typography.bodySmall)
                }
            }
            // 9. Backup & Restore
            if (category == SettingsCategory.DATA) {
                item { SectionHeader("Backup & Restore") }
                setting("Backup & Restore") {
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
            if (category == SettingsCategory.ABOUT) {
                setting("Software Update") { com.example.laya.update.SoftwareUpdatePanel() }
                item { SectionHeader("Diagnostics & About") }
                setting("Diagnostics") {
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
                            Text("Laya v${appVersion.name} (${appVersion.code}, ${BuildConfig.BUILD_TYPE})", fontWeight = FontWeight.SemiBold)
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
                    setting("Icon Audit & Verification") {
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

                setting("About Laya") {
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
                                    text = "Version ${appVersion.name} • Architecture & Credits",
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
private fun SettingsCategoryRow(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
        .padding(vertical = 12.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun PlayerChoice(label: String, selected: String, choices: List<String>, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label \u00B7 $selected") }
        androidx.compose.material3.DropdownMenu(expanded, { expanded = false }) {
            choices.forEach { choice ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(choice) }, onClick = {
                    select(choice)
                    expanded = false
                })
            }
        }
    }
}
