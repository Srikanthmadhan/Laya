package com.example.laya.ui.player

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Transition
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.navigationBarsPadding
import com.example.laya.ui.theme.LocalThemeConfig
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import com.example.laya.playback.player.QueueEntryUi
import com.example.laya.playback.player.QueueOrigin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.data.repository.LyricsFetchStatus
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.AudioMetadataExtractor
import com.example.laya.playback.player.RepeatMode
import com.example.laya.playback.player.SleepTimerMode
import com.example.laya.ui.common.SongInfoDialog
import com.example.laya.ui.lyrics.LyricsPage
import com.example.laya.ui.queue.QueuePage
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.launch

private val NOW_PLAYING_PAGES = listOf(0, 1, 2)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NowPlayingSheet(
    visible: Boolean,
    song: Song?,
    isPlaying: Boolean,
    artworkPalette: ArtworkSurface,
    playerTransition: Transition<Boolean>,
    sharedPlayerScope: SharedTransitionScope,
    isBuffering: Boolean = false,
    onlineBitrate: Int? = null,
    progressiveLyrics: Boolean = true,
    depthBlur: Boolean = true,
    lyricSize: Int = 24,
    appearance: com.example.laya.data.local.preferences.AppPreferences = com.example.laya.data.local.preferences.AppPreferences(),
    bufferedPosition: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    position: kotlinx.coroutines.flow.StateFlow<Long>,
    duration: kotlinx.coroutines.flow.StateFlow<Long>,
    repeatMode: RepeatMode,
    isShuffle: Boolean,
    playbackSpeed: Float,
    playerLayout: PlayerLayout,
    equalizer: com.example.laya.playback.audiofx.EqualizerManager,
    lyrics: Lyrics?,
    lyricsFetchStatus: LyricsFetchStatus = LyricsFetchStatus.Idle,
    priorityQueue: List<Song>,
    baseQueue: List<Song>,
    autoplayQueue: List<Song> = emptyList(),
    userQueueEntries: List<QueueEntryUi> = emptyList(),
    contextQueueEntries: List<QueueEntryUi> = emptyList(),
    autoplayQueueEntries: List<QueueEntryUi> = emptyList(),
    contextSourceTitle: String = "Album",
    isAutoplayEnabled: Boolean = true,
    history: List<Song>,
    audioMetadataExtractor: AudioMetadataExtractor,
    initialPage: Int = 0,
    onCollapse: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onToggleQueueLike: (Song) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit = {},
    onStartOnlineRadio: (Song) -> Unit,
    onHideOnlineTrack: (Song) -> Unit,
    onRefreshRecommendations: () -> Unit,
    onClearRecommendations: () -> Unit,
    onExcludeRecommendation: (Song, Boolean) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onLayoutChange: (PlayerLayout) -> Unit,
    onSleepTimerMinutes: (Int) -> Unit,
    onSleepTimerEndOfSong: () -> Unit,
    onSleepTimerEndOfQueue: () -> Unit = {},
    onSleepTimerCancel: () -> Unit,
    sleepTimerMode: SleepTimerMode = SleepTimerMode.None,
    sleepTimerRemainingSeconds: Int = 0,
    onOpenSoundStudio: (() -> Unit)? = null,
    onAddLyricsClick: () -> Unit,
    onSearchLyricsClick: () -> Unit = {},
    onRetryLyricsClick: () -> Unit = {},
    onLyricsOffsetChange: (Long) -> Unit,
    onJumpToSong: (Song) -> Unit,
    onJumpToQueueId: (String) -> Unit = {},
    onRemovePriority: (Int) -> Unit,
    onRemoveBase: (Int) -> Unit,
    onRemoveQueueId: (String) -> Unit = {},
    onReorderQueue: (QueueOrigin, Int, Int) -> Unit = { _, _, _ -> },
    onReorderIds: (String, String) -> Unit = { _, _ -> },
    onMoveSelected: (Set<String>, Boolean) -> Unit = { _, _ -> },
    onRemoveSelected: (Set<String>) -> Unit = {},
    onPlayNextSong: (Song) -> Unit = {},
    onAddToQueueSong: (Song) -> Unit = {},
    onGoToAlbum: (Song) -> Unit = {},
    onGoToArtist: (Song) -> Unit = {},
    loadArtistCredits: suspend (Song) -> List<com.example.laya.data.remote.ArtistCredit> = { com.example.laya.data.remote.parsedArtistCredits(it) },
    onOpenArtistCredit: suspend (Song, com.example.laya.data.remote.ArtistCredit) -> Boolean = { _, _ -> false },
    onClearQueue: () -> Unit,
    onSaveQueueAsPlaylist: () -> Unit,
    onTrackMoreClick: (Song) -> Unit,
    downloadStatus: com.example.laya.playback.download.OnlineDownloadStatus? = null,
    downloadProgress: Float? = null,
    onDownloadAction: ((Song) -> Unit)? = null,
    sleepTimerRemainingFlow: kotlinx.coroutines.flow.StateFlow<Int>? = null
) {
    BackHandler(enabled = visible) {
        onCollapse()
    }

    playerTransition.AnimatedVisibility(
        visible = { it }, enter = EnterTransition.None, exit = ExitTransition.None
    ) {
        if (song == null) return@AnimatedVisibility
        val panel = with(sharedPlayerScope) { playerPanel(this@AnimatedVisibility) }
        val cover = with(sharedPlayerScope) { playerCover(this@AnimatedVisibility, song.stableSongKey) }

        val sheetCorners by transition.animateDp(label = "Player sheet corners") { state ->
            if (state == EnterExitState.Visible) 0.dp else 16.dp
        }
        val requestedPage = NOW_PLAYING_PAGES.indexOf(initialPage).coerceAtLeast(0)
        val pagerState = rememberPagerState(initialPage = requestedPage, pageCount = { NOW_PLAYING_PAGES.size })
        val scope = rememberCoroutineScope()
        val mode = appearance.backgroundStyle
        val palette = artworkPalette
        val accent = PlayerColors.primary
        val view = LocalView.current
        run {

        androidx.compose.runtime.LaunchedEffect(initialPage, visible) {
            if (visible && initialPage in 0..2) {
                pagerState.scrollToPage(requestedPage)
            }
        }

        var showOptionsMenu by remember { mutableStateOf(false) }
        var showSpeedDialog by remember { mutableStateOf(false) }
        var showLayoutDialog by remember { mutableStateOf(false) }
        var showSleepTimerDialog by remember { mutableStateOf(false) }
        var showAudioEffects by remember { mutableStateOf(false) }
        val audioSession by equalizer.session.collectAsState()
        var showSongInfoDialog by remember { mutableStateOf(false) }

        val themeConfig = LocalThemeConfig.current
        val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val foreground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val context = view.context
        val power = remember(context) { context.getSystemService(android.os.PowerManager::class.java) }
        var savingPower by remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
        androidx.compose.runtime.DisposableEffect(context, power, visible) {
            if (!visible || power == null) return@DisposableEffect onDispose {}
            savingPower = power.isPowerSaveMode
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                    savingPower = power.isPowerSaveMode
                }
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
        val decorative = visible && foreground && !savingPower && !themeConfig.reducedMotion &&
            !appearance.effectsDisabled && android.animation.ValueAnimator.areAnimatorsEnabled()
        PlayerTheme(reducedMotion = !decorative) {

        Box(
            modifier = Modifier
                .then(panel)
                .fillMaxSize()
                .testTag("full-player")
                .clip(RoundedCornerShape(sheetCorners))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    // Consume all touch events so nothing reaches underlying screen
                }
        ) {
            if (mode != "AMOLED Black" && decorative) {
                androidx.compose.animation.Crossfade(palette, animationSpec = androidx.compose.animation.core.tween(250), label = "Artwork") {
                    AmbientLayer(mode, it)
                }
            } else AmbientLayer(mode, palette)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Navigation Bar (Collapse button, Tab titles, More button)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onCollapse()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Collapse",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    // 3 Page Tab indicator (Player | Lyrics | Queue)
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tabs = remember { listOf("Player", "Lyrics", "Queue") }
                            tabs.forEachIndexed { index, title ->
                                val selected = pagerState.currentPage == index
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) accent else PlayerColors.secondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Tab) {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            scope.launch { pagerState.animateScrollToPage(index) }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            showOptionsMenu = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Menu",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Swipeable Pages
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    when (NOW_PLAYING_PAGES.getOrNull(page)) {
                        0 -> PlayerPage(
                            song = song,
                            appearance = appearance,
                            playerAccent = accent,
                            pageVisible = pagerState.currentPage == page && visible && !sharedPlayerScope.isTransitionActive,
                            sharedArtworkModifier = if (pagerState.currentPage == page) cover else Modifier,
                            isBuffering = isBuffering,
                            onlineBitrate = onlineBitrate,
                            bufferedPosition = bufferedPosition,
                            isPlaying = isPlaying,
                            currentPositionMs = 0L,
                            durationMs = 0L,
                            repeatMode = repeatMode,
                            isShuffle = isShuffle,
                            playerLayout = playerLayout,
                            miniLyricsText = null,
                            onPlayPause = onPlayPause,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onSeekTo = onSeekTo,
                            onToggleLike = onToggleLike,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onLyricsPreviewClick = {
                                scope.launch { pagerState.animateScrollToPage(1) }
                            },
                            onMoreClick = { showOptionsMenu = true },
                            onQueueClick = {
                                scope.launch { pagerState.animateScrollToPage(NOW_PLAYING_PAGES.lastIndex) }
                            },
                            loadArtistCredits = loadArtistCredits,
                            onOpenArtistCredit = onOpenArtistCredit,
                            downloadStatus = downloadStatus,
                            downloadProgress = downloadProgress,
                            onDownloadAction = onDownloadAction?.let { handler -> { handler(song) } },
                            positionFlow = position,
                            durationFlow = duration,
                            lyrics = lyrics
                        )

                        1 -> {
                            val livePosMs by position.collectAsState()
                            LyricsPage(
                                song = song,
                                lyrics = lyrics,
                                fetchStatus = lyricsFetchStatus,
                                currentPositionMs = livePosMs,
                                depthBlur = depthBlur && !appearance.effectsDisabled,
                                activeScaling = appearance.activeScaling && !appearance.effectsDisabled,
                                lyricSize = lyricSize,
                                progressive = progressiveLyrics,
                                focusAppearance = appearance.focusAppearance,
                                glowColor = palette.glow,
                                onSeekTo = onSeekTo,
                                onAddLyricsClick = onAddLyricsClick,
                                onSearchLyricsClick = onSearchLyricsClick,
                                onRetryLyricsClick = onRetryLyricsClick,
                                onOffsetChange = onLyricsOffsetChange,
                                onMoreClick = { showOptionsMenu = true }
                            )
                        }

                        2 -> QueuePage(
                            currentSong = song,
                            currentArtworkModifier = if (pagerState.currentPage == page) cover else Modifier,
                            isPlaying = isPlaying,
                            userQueueEntries = userQueueEntries,
                            contextQueueEntries = contextQueueEntries,
                            autoplayQueueEntries = autoplayQueueEntries,
                            contextSourceTitle = contextSourceTitle,
                            isAutoplayEnabled = isAutoplayEnabled,
                            history = history,
                            onJumpTo = onJumpToQueueId,
                            onRemove = onRemoveQueueId,
                            onReorder = onReorderQueue,
                            onReorderIds = onReorderIds,
                            onMoveSelected = onMoveSelected,
                            onRemoveSelected = onRemoveSelected,
                            onClearQueue = onClearQueue,
                            onToggleAutoplay = onToggleAutoplay,
                            onRefreshRecommendations = onRefreshRecommendations.takeIf { repeatMode == RepeatMode.OFF },
                            onClearRecommendations = onClearRecommendations,
                            onExcludeRecommendation = onExcludeRecommendation,
                            onSaveQueueAsPlaylist = onSaveQueueAsPlaylist,
                            onPlayNext = onPlayNextSong,
                            onAddToQueue = onAddToQueueSong,
                            onToggleLike = onToggleQueueLike,
                            onGoToAlbum = onGoToAlbum,
                            onGoToArtist = onGoToArtist,
                            onTrackMoreClick = onTrackMoreClick
                        )
                    }
                }
            }
        }

        // More options dialog
        if (showOptionsMenu) {
            AlertDialog(
                onDismissRequest = { showOptionsMenu = false },
                shape = RoundedCornerShape(20.dp),
                title = { Text("Playback Options", fontWeight = FontWeight.Bold) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OptionDialogRow("Player Layout") {
                            showOptionsMenu = false
                            showLayoutDialog = true
                        }
                        OptionDialogRow("Playback Speed ($playbackSpeed x)") {
                            showOptionsMenu = false
                            showSpeedDialog = true
                        }
                        OptionDialogRow("Sound Studio") {
                            showOptionsMenu = false
                            if (onOpenSoundStudio != null) {
                                onOpenSoundStudio()
                            } else {
                                showAudioEffects = true
                            }
                        }
                        if (song.isOnline) {
                            if (song.isDownloadPermitted() && onDownloadAction != null) {
                                val dlLabel = when (downloadStatus) {
                                    com.example.laya.playback.download.OnlineDownloadStatus.QUEUED,
                                    com.example.laya.playback.download.OnlineDownloadStatus.DOWNLOADING -> "Cancel Download"
                                    com.example.laya.playback.download.OnlineDownloadStatus.COMPLETED -> "Remove Download"
                                    com.example.laya.playback.download.OnlineDownloadStatus.FAILED -> "Retry Download"
                                    null, com.example.laya.playback.download.OnlineDownloadStatus.CANCELLED -> "Download for Offline"
                                }
                                OptionDialogRow(dlLabel) {
                                    onDownloadAction(song)
                                    showOptionsMenu = false
                                }
                            }
                            OptionDialogRow("Online autoplay ${if (isAutoplayEnabled) "on" else "off"}") {
                                onToggleAutoplay()
                                showOptionsMenu = false
                            }
                            OptionDialogRow("Start Radio") {
                                onStartOnlineRadio(song)
                                showOptionsMenu = false
                            }
                            OptionDialogRow("Not interested") {
                                onHideOnlineTrack(song)
                                showOptionsMenu = false
                            }
                        }
                        val activeTimerSeconds = sleepTimerRemainingFlow?.collectAsState()?.value
                            ?: sleepTimerRemainingSeconds
                        val sleepLabel = when (sleepTimerMode) {
                            SleepTimerMode.None -> "Sleep Timer"
                            is SleepTimerMode.Minutes -> "Sleep Timer (${activeTimerSeconds / 60}m ${activeTimerSeconds % 60}s)"
                            SleepTimerMode.EndOfSong -> "Sleep Timer (End of Song)"
                            SleepTimerMode.EndOfQueue -> "Sleep Timer (End of Queue)"
                        }
                        OptionDialogRow(sleepLabel) {
                            showOptionsMenu = false
                            showSleepTimerDialog = true
                        }
                        OptionDialogRow("Song & Audio Info") {
                            showOptionsMenu = false
                            showSongInfoDialog = true
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showOptionsMenu = false }) {
                        Text("Close")
                    }
                }
            )
        }

        // Player Layout Dialog (Classic, Vinyl, Minimal)
        if (showLayoutDialog) {
            AlertDialog(
                onDismissRequest = { showLayoutDialog = false },
                shape = RoundedCornerShape(20.dp),
                title = { Text("Player Layout", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        PlayerLayout.entries.forEach { layout ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onLayoutChange(layout)
                                        showLayoutDialog = false
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = playerLayout == layout,
                                    onClick = {
                                        onLayoutChange(layout)
                                        showLayoutDialog = false
                                    },
                                    colors = RadioButtonDefaults.colors(selectedColor = accent)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    when (layout) {
                                        PlayerLayout.CLASSIC -> "Classic (Full Artwork)"
                                        PlayerLayout.VINYL -> "Vinyl (Spinning Record)"
                                        PlayerLayout.MINIMAL -> "Minimal (Compact Artwork)"
                                    }
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLayoutDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // Playback Speed Dialog (0.5x to 2.0x)
        if (showSpeedDialog) {
            var tempSpeed by remember { mutableFloatStateOf(playbackSpeed) }
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                shape = RoundedCornerShape(20.dp),
                title = { Text("Playback Speed: %.2fx".format(tempSpeed), fontWeight = FontWeight.Bold) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Slider(
                            value = tempSpeed,
                            onValueChange = { tempSpeed = it },
                            valueRange = 0.5f..2.0f,
                            steps = 14,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            TextButton(onClick = { tempSpeed = 0.75f }) { Text("0.75x") }
                            TextButton(onClick = { tempSpeed = 1.0f }) { Text("1.0x") }
                            TextButton(onClick = { tempSpeed = 1.25f }) { Text("1.25x") }
                            TextButton(onClick = { tempSpeed = 1.5f }) { Text("1.5x") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onSpeedChange(tempSpeed)
                            showSpeedDialog = false
                        }
                    ) {
                        Text("Apply")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSpeedDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // Sleep Timer Dialog
        if (showSleepTimerDialog) {
            AlertDialog(
                onDismissRequest = { showSleepTimerDialog = false },
                shape = RoundedCornerShape(20.dp),
                title = { Text("Sleep Timer", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        if (sleepTimerMode != SleepTimerMode.None) {
                            val activeTimerSeconds = sleepTimerRemainingFlow?.collectAsState()?.value
                                ?: sleepTimerRemainingSeconds
                            val activeText = when (sleepTimerMode) {
                                is SleepTimerMode.Minutes -> "Active: ${activeTimerSeconds / 60}m ${activeTimerSeconds % 60}s remaining"
                                SleepTimerMode.EndOfSong -> "Active: Stops after current song"
                                SleepTimerMode.EndOfQueue -> "Active: Stops at end of queue"
                                SleepTimerMode.None -> ""
                            }
                            Text(
                                text = activeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        val timerMinutes = listOf(15, 30, 45, 60)
                        timerMinutes.forEach { mins ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSleepTimerMinutes(mins)
                                        showSleepTimerDialog = false
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                Text("$mins Minutes", style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSleepTimerEndOfSong()
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text("End of Current Song", style = MaterialTheme.typography.bodyLarge)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSleepTimerEndOfQueue()
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text("End of Queue", style = MaterialTheme.typography.bodyLarge)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSleepTimerCancel()
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text("Turn Off Timer", color = Color.Red, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSleepTimerDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showAudioEffects) AudioEffectsDialog(equalizer) { showAudioEffects = false }

        // Audio Info Dialog
        if (showSongInfoDialog && song.isOnline) {
            AlertDialog(
                onDismissRequest = { showSongInfoDialog = false },
                title = { Text(song.title) },
                text = {
                    Column {
                        if (song.artist.isNotBlank()) Text(song.artist)
                        if (song.album.isNotBlank()) Text(song.album)
                        Text(onlineBitrate?.let { "Online \u00B7 $it kbps" } ?: "Online")
                    }
                },
                confirmButton = { TextButton(onClick = { showSongInfoDialog = false }) { Text("Done") } }
            )
        } else if (showSongInfoDialog) {
            SongInfoDialog(
                song = song,
                extractor = audioMetadataExtractor,
                onDismiss = { showSongInfoDialog = false }
            )
        }
        }
    }
        }
}

@Composable
fun OptionDialogRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}


@Composable
internal fun AmbientLayer(mode: String, palette: ArtworkSurface) {
    val background = when (mode) {
        "AMOLED Black" -> Modifier.background(Color.Black)
        "Solid Artwork Color" -> Modifier.background(palette.field)
        else -> Modifier.background(palette.background)
    }
    Box(Modifier.fillMaxSize().then(background))
}
