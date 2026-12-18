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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.data.repository.LyricsFetchStatus
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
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
private const val LYRICS_RESIDUAL_ANIMATION_MS = 160
private const val LYRICS_SMOOTH_JUMP_THRESHOLD_ITEMS = 8

/**
 * Binary-searches sorted lyric lines for the active index at [effectiveTimeMs],
 * returning -1 when no line has started yet or [lines] is empty.
 */
internal fun findActiveLyricIndex(lines: List<LyricsLine>, effectiveTimeMs: Long): Int {
    if (lines.isEmpty() || effectiveTimeMs < lines[0].startMs) return -1
    var low = 0
    var high = lines.lastIndex
    var result = -1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        if (lines[mid].startMs <= effectiveTimeMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}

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
    val viewportCenter = (viewportStartOffset + viewportEndOffset) / 2f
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

internal fun lyricLineTargetAlpha(
    isSynced: Boolean,
    index: Int,
    activeLineIndex: Int
): Float {
    if (!isSynced) return 0.90f
    if (activeLineIndex < 0) {
        return when (index) {
            0 -> 0.58f
            1 -> 0.44f
            2 -> 0.34f
            else -> 0.26f
        }
    }
    if (index == activeLineIndex) return 1.0f
    val distance = abs(index - activeLineIndex)
    return when (distance) {
        1 -> if (index < activeLineIndex) 0.52f else 0.58f
        2 -> if (index < activeLineIndex) 0.36f else 0.42f
        3 -> 0.28f
        else -> 0.22f
    }
}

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
    modifier: Modifier = Modifier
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

        val initialLayout = listState.layoutInfo
        val initialItem = initialLayout.visibleItemsInfo.firstOrNull { it.index == targetIndex }

        if (initialItem == null) {
            val firstVisible = initialLayout.visibleItemsInfo.firstOrNull()?.index ?: listState.firstVisibleItemIndex
            val lastVisible = initialLayout.visibleItemsInfo.lastOrNull()?.index ?: firstVisible
            val itemDistance = when {
                targetIndex < firstVisible -> firstVisible - targetIndex
                targetIndex > lastVisible -> targetIndex - lastVisible
                else -> 0
            }
            if (animate && !reducedMotion && itemDistance in 1..LYRICS_SMOOTH_JUMP_THRESHOLD_ITEMS) {
                listState.animateScrollToItem(targetIndex, 0)
            } else {
                listState.scrollToItem(targetIndex, 0)
            }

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
            if (animate && !reducedMotion) {
                listState.animateScrollBy(
                    value = residualDelta,
                    animationSpec = tween(
                        durationMillis = LYRICS_RESIDUAL_ANIMATION_MS,
                        easing = LinearOutSlowInEasing
                    )
                )
            } else {
                listState.scrollBy(residualDelta)
            }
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
                        contentDescription = "Search Lyrics",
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
                val edgeFadeModifier = if (lyrics.isSynced) {
                    Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to if (listState.canScrollBackward) Color.Transparent else Color.Black,
                                    0.08f to Color.Black,
                                    0.92f to Color.Black,
                                    1.0f to if (listState.canScrollForward) Color.Transparent else Color.Black
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                } else {
                    Modifier
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection)
                        .then(edgeFadeModifier)
                        .testTag("lyrics-list"),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    itemsIndexed(
                        items = lyrics.lines,
                        key = { index, line -> "${lyrics.songKey}_${index}_${line.startMs}" }
                    ) { index, line ->
                        val isActive = lyrics.isSynced && index == activeLineIndex
                        val targetAlpha = lyricLineTargetAlpha(
                            isSynced = lyrics.isSynced,
                            index = index,
                            activeLineIndex = activeLineIndex
                        )

                        val alpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = tween(if (reducedMotion) 0 else 280),
                            label = "lyricAlpha"
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(alpha)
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
                            if (line.words.isNotEmpty()) {
                                WordHighlightedLine(
                                    line = line,
                                    currentTimeMs = effectiveTimeMs,
                                    accentColor = accent,
                                    highlight = isActive
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.displayMedium.copy(
                                        fontSize = 24.sp,
                                        lineHeight = 34.sp,
                                        textDirection = TextDirection.Content
                                    ),
                                    textAlign = TextAlign.Start,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isActive) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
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
fun WordHighlightedLine(
    line: LyricsLine,
    currentTimeMs: Long,
    accentColor: Color,
    highlight: Boolean = true
) {
    val activeBaseColor = MaterialTheme.colorScheme.onBackground
    val upcomingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val styledLine = buildAnnotatedString {
        line.words.forEachIndexed { idx, word ->
            val isWordActive = currentTimeMs in word.startMs..word.endMs
            val isWordPast = currentTimeMs > word.endMs
            val color = when {
                !highlight -> activeBaseColor
                isWordActive -> accentColor
                isWordPast -> activeBaseColor
                else -> upcomingColor
            }
            withStyle(SpanStyle(color = color)) {
                append(word.word)
                if (idx < line.words.lastIndex) append(" ")
            }
        }
    }
    Text(
        text = styledLine,
        style = MaterialTheme.typography.displayMedium.copy(
            fontSize = 24.sp,
            lineHeight = 34.sp,
            textDirection = TextDirection.Content
        ),
        textAlign = TextAlign.Start,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth()
    )
}
