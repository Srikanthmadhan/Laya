package com.example.laya.ui.player

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import com.example.laya.ui.theme.ThemeMode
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.AudioMetadataExtractor
import com.example.laya.playback.player.RepeatMode
import com.example.laya.ui.common.SongInfoDialog
import com.example.laya.ui.lyrics.LyricsPage
import com.example.laya.ui.queue.QueuePage
import com.example.laya.ui.theme.LocalAccentColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingSheet(
    visible: Boolean,
    song: Song?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    onlineBitrate: Int? = null,
    artworkTintEnabled: Boolean = true,
    bufferedPosition: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    position: kotlinx.coroutines.flow.StateFlow<Long>,
    duration: kotlinx.coroutines.flow.StateFlow<Long>,
    repeatMode: RepeatMode,
    isShuffle: Boolean,
    playbackSpeed: Float,
    playerLayout: PlayerLayout,
    equalizer: com.example.laya.playback.audiofx.EqualizerManager,
    lyrics: Lyrics?,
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
    onSleepTimerCancel: () -> Unit,
    onAddLyricsClick: () -> Unit,
    onLyricsOffsetChange: (Long) -> Unit,
    onJumpToSong: (Song) -> Unit,
    onJumpToQueueId: (String) -> Unit = {},
    onRemovePriority: (Int) -> Unit,
    onRemoveBase: (Int) -> Unit,
    onRemoveQueueId: (String) -> Unit = {},
    onReorderQueue: (QueueOrigin, Int, Int) -> Unit = { _, _, _ -> },
    onPlayNextSong: (Song) -> Unit = {},
    onAddToQueueSong: (Song) -> Unit = {},
    onGoToAlbum: (Song) -> Unit = {},
    onGoToArtist: (Song) -> Unit = {},
    onClearQueue: () -> Unit,
    onSaveQueueAsPlaylist: () -> Unit,
    onTrackMoreClick: (Song) -> Unit
) {
    BackHandler(enabled = visible) {
        onCollapse()
    }

    AnimatedVisibility(
        visible = visible && song != null,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it })
    ) {
        if (song == null) return@AnimatedVisibility
        val currentPositionMs by position.collectAsState()
        val durationMs by duration.collectAsState()

        val pages = listOf(0, 1, 2)
        val requestedPage = pages.indexOf(initialPage).coerceAtLeast(0)
        val pagerState = rememberPagerState(initialPage = requestedPage, pageCount = { pages.size })
        val scope = rememberCoroutineScope()
        val accent = LocalAccentColor.current
        val view = LocalView.current

        androidx.compose.runtime.LaunchedEffect(initialPage, visible, pages) {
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

        // Find mini lyrics preview string
        val miniLyricsText = remember(lyrics, currentPositionMs) {
            lyrics?.lines?.lastOrNull { currentPositionMs >= it.startMs }?.text
        }

        val themeConfig = LocalThemeConfig.current
        val backgroundColor = if (themeConfig.themeMode == ThemeMode.AMOLED) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.background

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    // Consume all touch events so nothing reaches underlying screen
                }
        ) {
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
                            val tabs = pages.map { listOf("Player", "Lyrics", "Queue")[it] }
                            tabs.forEachIndexed { index, title ->
                                val selected = pagerState.currentPage == index
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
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
                    when (pages.getOrNull(page)) {
                        0 -> PlayerPage(
                            song = song,
                            isBuffering = isBuffering,
                            onlineBitrate = onlineBitrate,
                            artworkTintEnabled = artworkTintEnabled,
                            bufferedPosition = bufferedPosition,
                            isPlaying = isPlaying,
                            currentPositionMs = currentPositionMs,
                            durationMs = durationMs,
                            repeatMode = repeatMode,
                            isShuffle = isShuffle,
                            playerLayout = playerLayout,
                            miniLyricsText = miniLyricsText,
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
                                scope.launch { pagerState.animateScrollToPage(pages.lastIndex) }
                            },
                            onGoToArtist = { onGoToArtist(song) }
                        )

                        1 -> LyricsPage(
                            song = song,
                            lyrics = lyrics,
                            currentPositionMs = currentPositionMs,
                            onSeekTo = onSeekTo,
                            onAddLyricsClick = onAddLyricsClick,
                            onOffsetChange = onLyricsOffsetChange,
                            onMoreClick = { showOptionsMenu = true }
                        )

                        2 -> QueuePage(
                            currentSong = song,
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
                        if (audioSession > 0) OptionDialogRow("Audio effects") {
                            showOptionsMenu = false
                            showAudioEffects = true
                        }
                        if (song.isOnline) {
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
                        OptionDialogRow("Sleep Timer") {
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
