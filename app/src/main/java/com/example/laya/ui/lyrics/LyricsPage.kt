package com.example.laya.ui.lyrics

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.data.repository.LyricsFetchStatus
import com.example.laya.domain.model.Lyrics
import com.example.laya.playback.player.findActiveLyricIndex
import com.example.laya.domain.model.Song
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class LyricsScrollMode {
    FOLLOWING_PLAYBACK,
    MANUAL_SCROLL
}

internal const val LYRICS_MANUAL_SCROLL_TIMEOUT_MS = 3_000L
private const val LYRICS_CENTER_ANIMATION_MS = 350

/**
 * Computes the clamped scroll delta in pixels implementing adaptive three-phase anchoring:
 * `targetScroll = clamp(activeLyricCenter - viewportCenter, 0, maximumScrollOffset)`.
 *
 * - Beginning: returns 0f while the active item's midpoint sits above viewportCenter at scroll 0.
 * - Middle: returns the exact delta to align the item's measured midpoint with viewportCenter.
 * - Ending: clamps forward delta against remaining scrollable content so the final item rests naturally at bottom.
 */
internal fun computeClampedCenterScrollDelta(
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    afterContentPadding: Int,
    totalItemsCount: Int,
    firstVisibleIndex: Int,
    firstVisibleScrollOffset: Int,
    lastVisibleIndex: Int?,
    lastVisibleEndOffset: Int?,
    itemOffset: Int,
    itemSize: Int
): Float {
    if (totalItemsCount <= 0) return 0f
    val viewportCenter = viewportStartOffset + (viewportEndOffset - viewportStartOffset) * .36f
    val desiredDelta = itemOffset + itemSize / 2f - viewportCenter

    return when {
        desiredDelta < 0f -> {
            if (firstVisibleIndex == 0) {
                val maxBackward = firstVisibleScrollOffset.coerceAtLeast(0).toFloat()
                desiredDelta.coerceAtLeast(-maxBackward)
            } else {
                desiredDelta
            }
        }
        desiredDelta > 0f -> {
            if (lastVisibleIndex == totalItemsCount - 1 && lastVisibleEndOffset != null) {
                val maxContentBottom = viewportEndOffset - afterContentPadding
                val maxForward = (lastVisibleEndOffset - maxContentBottom).coerceAtLeast(0).toFloat()
                desiredDelta.coerceAtMost(maxForward)
            } else {
                desiredDelta
            }
        }
        else -> 0f
    }
}

internal data class LyricDepth(val opacity: Float, val blurDp: Float)

internal fun lyricDepth(isSynced: Boolean, index: Int, activeLineIndex: Int,
    appearance: com.example.laya.data.local.preferences.FocusAppearance = com.example.laya.data.local.preferences.FocusAppearance()): LyricDepth {
    if (!isSynced || activeLineIndex < 0 || index == activeLineIndex) return LyricDepth(1f, 0f)
    val position = when (index - activeLineIndex) {
        -1 -> com.example.laya.data.local.preferences.FocusPosition.PREVIOUS
        1 -> com.example.laya.data.local.preferences.FocusPosition.NEXT
        2 -> com.example.laya.data.local.preferences.FocusPosition.NEXT_TWO
        3 -> com.example.laya.data.local.preferences.FocusPosition.NEXT_THREE
        else -> if (index < activeLineIndex) com.example.laya.data.local.preferences.FocusPosition.EARLIER
            else com.example.laya.data.local.preferences.FocusPosition.REMAINING
    }
    val style = appearance[position]
    return LyricDepth(style.opacity, style.blurDp)
}

internal fun classicLyricDepth(isSynced: Boolean, index: Int, activeLineIndex: Int): LyricDepth {
    if (!isSynced || activeLineIndex < 0) return LyricDepth(1f, 0f)
    return LyricDepth(when (index - activeLineIndex) {
        0 -> 1f
        -1 -> .5f
        1 -> .8f
        2 -> .6f
        3 -> .4f
        else -> .2f
    }, 0f)
}

internal fun lyricLineTargetAlpha(isSynced: Boolean, index: Int, activeLineIndex: Int): Float =
    lyricDepth(isSynced, index, activeLineIndex).opacity

internal const val ACTIVE_LYRIC_SCALE = 1.06f
private const val FOCUS_TRANSITION_MS = 220

@Composable
fun LyricsPage(
    song: Song?,
    lyrics: Lyrics?,
    fetchStatus: LyricsFetchStatus = LyricsFetchStatus.Idle,
    currentPositionMs: Long,
    onSeekTo: (Long) -> Unit,
    onAddLyricsClick: () -> Unit,
    onSearchLyricsClick: () -> Unit = {},
    onRetryLyricsClick: () -> Unit = {},
    onOffsetChange: (Long) -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    progressive: Boolean = true,
    activeScaling: Boolean = true,
    depthBlur: Boolean = true,
    lyricSize: Int = 24,
    glowColor: Color = Color.LightGray,
    focusAppearance: com.example.laya.data.local.preferences.FocusAppearance = com.example.laya.data.local.preferences.FocusAppearance()
) {
    if (song == null) return
    val accent = LocalAccentColor.current
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    if (lyrics?.isInstrumental == true) {
        LyricsEmptyState(
            title = "Instrumental Track",
            subtitle = "No vocals detected for \"${song.title}\".",
            isOnline = song.isOnline,
            showRetry = false,
            onSearchLyricsClick = onSearchLyricsClick,
            onRetryLyricsClick = onRetryLyricsClick,
            onAddLyricsClick = onAddLyricsClick,
            modifier = modifier
        )
        return
    }

    if (lyrics == null || lyrics.lines.isEmpty()) {
        if (fetchStatus is LyricsFetchStatus.Loading) {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = accent)
                    Text("Looking up lyrics...", style = MaterialTheme.typography.bodyMedium)
                }
            }
            return
        }
        val (title, subtitle, showRetry) = when (fetchStatus) {
            is LyricsFetchStatus.Offline -> Triple(
                "Offline",
                "Connect to the internet to fetch lyrics for \"${song.title}\".",
                true
            )
            is LyricsFetchStatus.RateLimited -> Triple(
                "Lyrics Service Busy",
                "LRCLIB asked to wait before retrying (${(fetchStatus.retryAfterMs / 1000L).coerceAtLeast(1)}s).",
                true
            )
            is LyricsFetchStatus.Timeout -> Triple(
                "Lyrics Request Timed Out",
                "The lyrics request timed out. You can retry or search manually.",
                true
            )
            is LyricsFetchStatus.Malformed -> Triple(
                "Lyrics Unavailable",
                "Received an invalid response while loading lyrics.",
                true
            )
            else -> Triple(
                "No Lyrics Available",
                if (song.isOnline) "Search LRCLIB to find or adjust lyrics for \"${song.title}\"."
                else "Search LRCLIB or upload .lrc / .txt lyrics for \"${song.title}\".",
                true
            )
        }
        LyricsEmptyState(
            title = title,
            subtitle = subtitle,
            isOnline = song.isOnline,
            showRetry = showRetry,
            onSearchLyricsClick = onSearchLyricsClick,
            onRetryLyricsClick = onRetryLyricsClick,
            onAddLyricsClick = onAddLyricsClick,
            modifier = modifier
        )
        return
    }

    var manualOffsetMs by remember(lyrics.songKey, lyrics.rawText) { mutableLongStateOf(lyrics.offsetMs) }
    LaunchedEffect(lyrics.songKey, lyrics.rawText, lyrics.offsetMs) {
        manualOffsetMs = lyrics.offsetMs
    }
    var showOffsetControls by remember { mutableStateOf(false) }
    val effectiveTimeMs = currentPositionMs + manualOffsetMs
    val latestEffectiveTimeMs by rememberUpdatedState(effectiveTimeMs)

    val activeLineIndex by remember(lyrics.lines, lyrics.isSynced) {
        derivedStateOf {
            if (!lyrics.isSynced) -1
            else findActiveLyricIndex(lyrics.lines, latestEffectiveTimeMs)
        }
    }

    val listState = key(lyrics.songKey, lyrics.rawText, lyrics.isSynced) { rememberLazyListState() }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var scrollMode by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableStateOf(LyricsScrollMode.FOLLOWING_PLAYBACK)
    }
    var isUserDragging by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableStateOf(false)
    }
    var manualInteractionToken by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableIntStateOf(0)
    }
    var manualCooldownElapsed by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableStateOf(false)
    }
    var indexAfterManualScroll by remember(listState) { mutableIntStateOf(-1) }
    var forceCenterToken by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableIntStateOf(0)
    }
    var hasCenteredOnce by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableStateOf(false)
    }
    var autoScrollJob by remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        mutableStateOf<Job?>(null)
    }

    DisposableEffect(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        onDispose {
            autoScrollJob?.cancel()
            autoScrollJob = null
        }
    }

    // Track real pointer drags without confusing programmatic animations for manual input.
    LaunchedEffect(listState, lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    autoScrollJob?.cancel()
                    isUserDragging = true
                    manualCooldownElapsed = false
                    manualInteractionToken++
                    if (lyrics.isSynced) {
                        scrollMode = LyricsScrollMode.MANUAL_SCROLL
                    }
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isUserDragging = false
                    manualInteractionToken++
                }
            }
        }
    }

    val nestedScrollConnection = remember(lyrics.songKey, lyrics.rawText, lyrics.isSynced) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (lyrics.isSynced && source == NestedScrollSource.UserInput && available.y != 0f) {
                    autoScrollJob?.cancel()
                    manualCooldownElapsed = false
                    manualInteractionToken++
                    scrollMode = LyricsScrollMode.MANUAL_SCROLL
                }
                return Offset.Zero
            }
        }
    }

    // Wait 3 seconds after the last manual drag/wheel interaction and fling have both ended.
    LaunchedEffect(
        scrollMode,
        isUserDragging,
        listState.isScrollInProgress,
        manualInteractionToken,
        lyrics.songKey,
        lyrics.rawText,
        lyrics.isSynced
    ) {
        if (!lyrics.isSynced) return@LaunchedEffect
        if (scrollMode == LyricsScrollMode.MANUAL_SCROLL && !isUserDragging && !listState.isScrollInProgress) {
            delay(LYRICS_MANUAL_SCROLL_TIMEOUT_MS)
            indexAfterManualScroll = activeLineIndex
            manualCooldownElapsed = true
        }
    }

    suspend fun centerLyricLine(targetIndex: Int, animate: Boolean) {
        if (!lyrics.isSynced || targetIndex !in lyrics.lines.indices) return
        if (listState.layoutInfo.viewportSize.height <= 0) {
            snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        }

        if (progressive) {
            val previousIndex = (targetIndex - 1).coerceAtLeast(0)
            val spacing = with(density) { 16.dp.toPx() }
            val measured = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == previousIndex }
            if (measured == null) {
                if (animate && !reducedMotion) listState.animateScrollToItem(previousIndex, 0)
                else listState.scrollToItem(previousIndex, 0)
            } else {
                val delta = measured.offset - listState.layoutInfo.viewportStartOffset - spacing
                if (abs(delta) > 1.5f) {
                    if (animate && !reducedMotion) listState.animateScrollBy(delta, tween(LYRICS_CENTER_ANIMATION_MS, easing = LinearOutSlowInEasing))
                    else listState.scrollBy(delta)
                }
            }
            return
        }

        val initialLayout = listState.layoutInfo
        val initialItem = initialLayout.visibleItemsInfo.firstOrNull { it.index == targetIndex }

        if (initialItem == null) {
            listState.scrollToItem(targetIndex, 0)

            if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                snapshotFlow {
                    listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
                }.filterNotNull().first()
            }
        }

        // Wait one frame so active-line bold/word-highlight layout measurement is reflected in layoutInfo.
        withFrameNanos { }
        val measuredLayout = listState.layoutInfo
        val measuredItem = measuredLayout.visibleItemsInfo.firstOrNull { it.index == targetIndex } ?: return
        val lastVisible = measuredLayout.visibleItemsInfo.lastOrNull()
        val scrollDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = measuredLayout.viewportStartOffset,
            viewportEndOffset = measuredLayout.viewportEndOffset,
            afterContentPadding = measuredLayout.afterContentPadding,
            totalItemsCount = measuredLayout.totalItemsCount,
            firstVisibleIndex = listState.firstVisibleItemIndex,
            firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
            lastVisibleIndex = lastVisible?.index,
            lastVisibleEndOffset = lastVisible?.let { it.offset + it.size },
            itemOffset = measuredItem.offset,
            itemSize = measuredItem.size
        )

        if (abs(scrollDelta) > 1.5f) {
            if (animate && !reducedMotion) {
                listState.animateScrollBy(
                    value = scrollDelta,
                    animationSpec = tween(
                        durationMillis = LYRICS_CENTER_ANIMATION_MS,
                        easing = LinearOutSlowInEasing
                    )
                )
            } else {
                listState.scrollBy(scrollDelta)
            }
        }

        // Correct any residual layout offset once after settling without creating a feedback loop.
        withFrameNanos { }
        val settledLayout = listState.layoutInfo
        val settledItem = settledLayout.visibleItemsInfo.firstOrNull { it.index == targetIndex } ?: return
        val settledLast = settledLayout.visibleItemsInfo.lastOrNull()
        val residualDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = settledLayout.viewportStartOffset,
            viewportEndOffset = settledLayout.viewportEndOffset,
            afterContentPadding = settledLayout.afterContentPadding,
            totalItemsCount = settledLayout.totalItemsCount,
            firstVisibleIndex = listState.firstVisibleItemIndex,
            firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
            lastVisibleIndex = settledLast?.index,
            lastVisibleEndOffset = settledLast?.let { it.offset + it.size },
            itemOffset = settledItem.offset,
            itemSize = settledItem.size
        )
        if (abs(residualDelta) > 2f) {
            listState.scrollBy(residualDelta)
        }
    }

    fun launchCentering(targetIndex: Int, animate: Boolean) {
        val obsoleteJob = autoScrollJob
        obsoleteJob?.cancel()
        autoScrollJob = scope.launch {
            obsoleteJob?.join()
            centerLyricLine(targetIndex = targetIndex, animate = animate)
        }
    }

    // Recenter on active lyric change, explicit return/seek, or viewport resize.
    LaunchedEffect(
        lyrics.songKey,
        lyrics.rawText,
        lyrics.isSynced,
        activeLineIndex,
        viewportHeightPx,
        viewportWidthPx,
        density.fontScale,
        lyricSize,
        progressive,
        forceCenterToken
    ) {
        if (!lyrics.isSynced || viewportHeightPx <= 0) return@LaunchedEffect

        if (scrollMode == LyricsScrollMode.MANUAL_SCROLL && manualCooldownElapsed &&
            activeLineIndex != indexAfterManualScroll
        ) {
            scrollMode = LyricsScrollMode.FOLLOWING_PLAYBACK
            manualCooldownElapsed = false
        }

        if (scrollMode == LyricsScrollMode.FOLLOWING_PLAYBACK) {
            val isInitialMidSongOpen = !hasCenteredOnce && activeLineIndex > 0 && forceCenterToken == 0
            hasCenteredOnce = true
            launchCentering(targetIndex = activeLineIndex.coerceAtLeast(0), animate = !isInitialMidSongOpen)
        }
    }

    // Recenter if the active lyric's measured height changes later (e.g., font scaling or resize).
    val activeItemMeasuredSize by remember(listState, activeLineIndex) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeLineIndex }?.size ?: 0
        }
    }
    LaunchedEffect(activeItemMeasuredSize) {
        if (!lyrics.isSynced ||
            scrollMode != LyricsScrollMode.FOLLOWING_PLAYBACK ||
            activeLineIndex !in lyrics.lines.indices ||
            activeItemMeasuredSize <= 0 ||
            viewportHeightPx <= 0 ||
            autoScrollJob?.isActive == true
        ) {
            return@LaunchedEffect
        }
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == activeLineIndex } ?: return@LaunchedEffect
        val lastVisible = layout.visibleItemsInfo.lastOrNull()
        val delta = computeClampedCenterScrollDelta(
            viewportStartOffset = layout.viewportStartOffset,
            viewportEndOffset = layout.viewportEndOffset,
            afterContentPadding = layout.afterContentPadding,
            totalItemsCount = layout.totalItemsCount,
            firstVisibleIndex = listState.firstVisibleItemIndex,
            firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
            lastVisibleIndex = lastVisible?.index,
            lastVisibleEndOffset = lastVisible?.let { it.offset + it.size },
            itemOffset = item.offset,
            itemSize = item.size
        )
        if (abs(delta) > 2f) {
            launchCentering(targetIndex = activeLineIndex, animate = true)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header with source label, Search, Offset toggle, and Options
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (lyrics.isSynced) "Synced Lyrics" else "Plain Lyrics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (lyrics.source == "LRCLIB" && lyrics.matchedTrackName.isNotBlank()) {
                        Text(
                            text = "LRCLIB • ${lyrics.matchedTrackName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onSearchLyricsClick) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Change Lyrics",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (lyrics.isSynced) {
                    IconButton(
                        onClick = { showOffsetControls = !showOffsetControls },
                        modifier = Modifier.testTag("lyrics-offset-toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Sync Offset",
                            tint = if (showOffsetControls) accent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = showOffsetControls) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("lyrics-offset-bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Offset: ${if (manualOffsetMs >= 0) "+$manualOffsetMs" else "$manualOffsetMs"} ms",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                manualOffsetMs -= 100L
                                onOffsetChange(manualOffsetMs)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("-100ms", fontSize = 11.sp) }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                manualOffsetMs = 0L
                                onOffsetChange(manualOffsetMs)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("Reset", fontSize = 11.sp) }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                manualOffsetMs += 100L
                                onOffsetChange(manualOffsetMs)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("+100ms", fontSize = 11.sp) }
                    }
                }
            }

            // Measured lyrics viewport excluding headers, insets, and offset controls.
            // Uses natural padding (no artificial viewport-sized empty buffers) for adaptive three-phase anchoring.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        if (size.height > 0) {
                            viewportWidthPx = size.width
                            viewportHeightPx = size.height
                        }
                    }
                    .testTag("lyrics-viewport")
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection)
                        .testTag("lyrics-list"),
                    contentPadding = PaddingValues(horizontal = with(density) { (viewportWidthPx.toDp() * 0.055f).coerceIn(20.dp, 80.dp) }, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    itemsIndexed(
                        items = lyrics.lines,
                        key = { index, line -> "${lyrics.songKey}_${index}_${line.startMs}" }
                    ) { index, line ->
                        val isActive = lyrics.isSynced && index == activeLineIndex
                        val focus = progressive && lyrics.isSynced && activeLineIndex >= 0 &&
                            scrollMode != LyricsScrollMode.MANUAL_SCROLL
                        val depth = if (focus) lyricDepth(true, index, activeLineIndex, focusAppearance)
                            else if (scrollMode == LyricsScrollMode.MANUAL_SCROLL && progressive) LyricDepth(if (isActive) 1f else .9f, 0f)
                            else classicLyricDepth(lyrics.isSynced, index, activeLineIndex)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = lyrics.isSynced) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    manualCooldownElapsed = false
                                    scrollMode = LyricsScrollMode.FOLLOWING_PLAYBACK
                                    forceCenterToken++
                                    onSeekTo((line.startMs - manualOffsetMs).coerceAtLeast(0L))
                                }
                                .padding(vertical = 4.dp)
                                .testTag("lyrics-line-$index")
                        ) {
                            val size = lyricSize + if (viewportWidthPx > with(density) { 600.dp.toPx() }) 6 else 0
                            FocusLyricLine(
                                text = line.text,
                                size = size,
                                depth = depth,
                                active = isActive,
                                enlarge = focus && activeScaling,
                                blurEnabled = focus && depthBlur,
                                reducedMotion = reducedMotion
                            )

                        }
                    }
                }
            }
        }

        val firstStart = lyrics.lines.first().startMs
        val gap = lyrics.isSynced && ((firstStart >= 4000 && effectiveTimeMs < firstStart) ||
            (lyrics.lines.getOrNull(activeLineIndex)?.let { it.text.isBlank() && it.endMs - it.startMs >= 4000 } == true))
        if (gap) {
            val count = if (reducedMotion) 3 else 1 + (effectiveTimeMs.coerceAtLeast(0) / 450 % 3).toInt()
            Text("\u2022".repeat(count), Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                color = glowColor, maxLines = 1)
        }

        AnimatedVisibility(
            visible = scrollMode == LyricsScrollMode.MANUAL_SCROLL && lyrics.isSynced,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        ) {
            FloatingActionButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    manualCooldownElapsed = false
                    scrollMode = LyricsScrollMode.FOLLOWING_PLAYBACK
                    forceCenterToken++
                },
                containerColor = accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.testTag("lyrics-return-button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Return to Current Line", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun LyricsEmptyState(
    title: String,
    subtitle: String,
    isOnline: Boolean,
    showRetry: Boolean,
    onSearchLyricsClick: () -> Unit,
    onRetryLyricsClick: () -> Unit,
    onAddLyricsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onSearchLyricsClick) {
            Text("Search Lyrics")
        }
        if (showRetry) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetryLyricsClick) {
                Text("Retry")
            }
        }
        // Online tracks must never expose local file upload controls
        if (!isOnline) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAddLyricsClick) {
                Text("Upload .lrc / .txt")
            }
        }
    }
}

@Composable
internal fun FocusLyricLine(
    text: String,
    size: Int,
    depth: LyricDepth,
    active: Boolean,
    enlarge: Boolean,
    blurEnabled: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val duration = if (reducedMotion) 0 else FOCUS_TRANSITION_MS
    val canBlur = blurEnabled && !reducedMotion && android.os.Build.VERSION.SDK_INT >= 31
    val opacity = animateFloatAsState(depth.opacity, tween(duration), label = "Lyric opacity")
    val radius = animateFloatAsState(if (canBlur) depth.blurDp else 0f, tween(duration), label = "Lyric depth")
    val scale = animateFloatAsState(
        if (active && enlarge && !reducedMotion) ACTIVE_LYRIC_SCALE else 1f,
        tween(duration), label = "Lyric scale"
    )
    FocusLyricText(
        text = text,
        size = size,
        modifier = modifier.padding(end = if (enlarge) 16.dp else 0.dp).graphicsLayer {
            // A newly active line is immediately clear, even during a rapid seek.
            alpha = if (active) 1f else opacity.value
            scaleX = scale.value
            scaleY = scale.value
            transformOrigin = TransformOrigin(0f, .5f)
            val radiusPx = if (active || !canBlur) 0f else radius.value.dp.toPx()
            renderEffect = if (radiusPx > 0f) BlurEffect(radiusPx, radiusPx, TileMode.Decal) else null
        }
    )
}

@Composable
internal fun FocusLyricText(text: String, size: Int, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.displayMedium.copy(
            fontSize = size.sp,
            lineHeight = (size * 1.42f).sp,
            fontWeight = FontWeight.Bold,
            textDirection = TextDirection.Content,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Default
        ),
        modifier = modifier.fillMaxWidth()
    )
}
