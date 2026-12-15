package com.example.laya.ui.lyrics

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.LocalReducedMotion
import kotlinx.coroutines.launch

@Composable
fun LyricsPage(
    song: Song?,
    lyrics: Lyrics?,
    currentPositionMs: Long,
    onSeekTo: (Long) -> Unit,
    onAddLyricsClick: () -> Unit,
    onOffsetChange: (Long) -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (song == null) return
    val accent = LocalAccentColor.current
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    if (lyrics == null || lyrics.lines.isEmpty()) {
        EmptyStateView(
            title = "No Lyrics Available",
            subtitle = "Add synced (.lrc) or unsynced (.txt) lyrics for \"${song.title}\"",
            buttonText = "Add Lyrics",
            onButtonClick = onAddLyricsClick,
            modifier = modifier.fillMaxSize()
        )
        return
    }

    var manualOffsetMs by remember(lyrics.songKey) { mutableLongStateOf(lyrics.offsetMs) }
    var showOffsetControls by remember { mutableStateOf(false) }

    val effectiveTimeMs = currentPositionMs + manualOffsetMs

    // Find active line index
    val activeLineIndex by remember(effectiveTimeMs, lyrics.lines) {
        derivedStateOf {
            if (!lyrics.isSynced) -1
            else {
                var found = -1
                for (i in lyrics.lines.indices) {
                    val line = lyrics.lines[i]
                    if (effectiveTimeMs >= line.startMs) {
                        found = i
                    } else {
                        break
                    }
                }
                found
            }
        }
    }

    val listState = rememberLazyListState()
    var userScrolledManually by remember { mutableStateOf(false) }

    // Detect if user is scrolling manually
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userScrolledManually = true
        }
    }

    // Auto-scroll to active line if not scrolling manually
    LaunchedEffect(activeLineIndex, userScrolledManually) {
        if (!userScrolledManually && activeLineIndex in lyrics.lines.indices) {
            val targetScroll = (activeLineIndex - 2).coerceAtLeast(0)
            if (reducedMotion) {
                listState.scrollToItem(targetScroll)
            } else {
                listState.animateScrollToItem(targetScroll)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header with Offset adjustment toggle and actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (lyrics.isSynced) "Synced Lyrics" else "Lyrics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.weight(1f))

                if (lyrics.isSynced) {
                    IconButton(
                        onClick = { showOffsetControls = !showOffsetControls }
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

            // Offset Adjustment Slider / Stepper banner (+/- 100ms)
            AnimatedVisibility(visible = showOffsetControls) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
                        ) {
                            Text("-100ms", fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                manualOffsetMs = 0L
                                onOffsetChange(manualOffsetMs)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Reset", fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                manualOffsetMs += 100L
                                onOffsetChange(manualOffsetMs)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+100ms", fontSize = 11.sp)
                        }
                    }
                }
            }

            // Lyrics List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentPadding = PaddingValues(top = 80.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                itemsIndexed(lyrics.lines) { index, line ->
                    val isActive = index == activeLineIndex
                    val isPast = index < activeLineIndex

                    val scale by animateFloatAsState(
                        targetValue = if (isActive && !reducedMotion) 1.08f else 1.0f,
                        animationSpec = tween(if (reducedMotion) 0 else 300),
                        label = "scale"
                    )

                    val alpha by animateFloatAsState(
                        targetValue = if (!lyrics.isSynced) 0.95f else if (isActive) 1.0f else if (isPast) 0.45f else 0.3f,
                        animationSpec = tween(if (reducedMotion) 0 else 300),
                        label = "alpha"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .scale(scale)
                            .alpha(alpha)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                if (lyrics.isSynced) {
                                    onSeekTo(line.startMs)
                                    userScrolledManually = false
                                }
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        if (line.words.isNotEmpty() && isActive) {
                            // Word-by-word highlight
                            WordHighlightedLine(line = line, currentTimeMs = effectiveTimeMs, accentColor = accent)
                        } else {
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.displayMedium.copy(
                                    fontSize = 24.sp,
                                    lineHeight = 32.sp
                                ),
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isActive) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Floating "Jump to current" button when user scrolls away
        AnimatedVisibility(
            visible = userScrolledManually && activeLineIndex != -1,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        ) {
            FloatingActionButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    userScrolledManually = false
                    scope.launch {
                        listState.animateScrollToItem((activeLineIndex - 2).coerceAtLeast(0))
                    }
                },
                containerColor = accent,
                contentColor = Color.Black,
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Jump to current", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun WordHighlightedLine(
    line: LyricsLine,
    currentTimeMs: Long,
    accentColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        line.words.forEach { word ->
            val isWordActive = currentTimeMs in word.startMs..word.endMs
            val isWordPast = currentTimeMs > word.endMs

            Text(
                text = "${word.word} ",
                style = MaterialTheme.typography.displayMedium.copy(fontSize = 24.sp),
                fontWeight = FontWeight.Bold,
                color = when {
                    isWordActive -> accentColor
                    isWordPast -> Color.White
                    else -> Color.White.copy(alpha = 0.45f)
                }
            )
        }
    }
}
