package com.example.laya.ui.player

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.theme.LocalReducedMotion

@Composable
internal fun MiniPlayer(
    song: Song?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    position: kotlinx.coroutines.flow.StateFlow<Long>,
    duration: kotlinx.coroutines.flow.StateFlow<Long>,
    onExpand: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleLike: () -> Unit,
    onQueueClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    playerTransition: Transition<Boolean>,
    sharedPlayerScope: SharedTransitionScope,
    artworkPalette: ArtworkSurface,
    backgroundMode: String
) {
    if (song == null) return
    // The slot never collapses when the shared panel leaves the Scaffold.
    Box(modifier.fillMaxWidth().height(72.dp)) {
    playerTransition.AnimatedVisibility(
        visible = { !it }, enter = EnterTransition.None, exit = ExitTransition.None
    ) {
        val panel = with(sharedPlayerScope) { playerPanel(this@AnimatedVisibility) }
        val cover = with(sharedPlayerScope) { playerCover(this@AnimatedVisibility, song.stableSongKey) }
        PlayerTheme {
        val accent = PlayerColors.primary
        val reducedMotion = LocalReducedMotion.current
        val view = LocalView.current
        val bgColor = if (backgroundMode == "AMOLED Black") Color.Black else artworkPalette.field

        var swipeOffset by remember { mutableFloatStateOf(0f) }
        val swipeThreshold = with(LocalDensity.current) { 64.dp.toPx() }
        val draggableState = rememberDraggableState { delta -> swipeOffset += delta }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .then(panel)
                .height(64.dp)
                .testTag("mini-player")
                .clip(RoundedCornerShape(16.dp))
                .background(bgColor)
                .border(1.dp, PlayerColors.divider, RoundedCornerShape(16.dp))
                .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onExpand()
                }
                .draggable(
                    state = draggableState,
                    orientation = Orientation.Horizontal,
                    onDragStarted = { swipeOffset = 0f },
                    onDragStopped = {
                        if (swipeOffset < -swipeThreshold) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSkipNext()
                        } else if (swipeOffset > swipeThreshold) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSkipPrevious()
                        }
                        swipeOffset = 0f
                    }
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Thin progress line isolated in its own composable so 300ms ticks skip MiniPlayer body.
                MiniPlayerProgressBar(
                    position = position,
                    duration = duration,
                    accent = accent
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        artworkUri = song.artworkUri,
                        modifier = cover,
                        playerArtwork = true,
                        size = 46.dp,
                        shape = RoundedCornerShape(10.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = if (!reducedMotion) Modifier.basicMarquee() else Modifier,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (song.isOnline) listOf("Online", song.artist).filter(String::isNotBlank).joinToString(" \u00B7 ") else song.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = if (!reducedMotion) Modifier.basicMarquee() else Modifier
                        )
                    }

                    // Like Button
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleLike()
                        },
                        modifier = Modifier.size(width = 40.dp, height = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (song.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (song.isLiked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Queue Button
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onQueueClick()
                        },
                        modifier = Modifier.size(width = 40.dp, height = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "Queue",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Play / Pause Button
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onPlayPause()
                        },
                        modifier = Modifier.size(width = 42.dp, height = 48.dp)
                    ) {
                        if (isBuffering) CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        ) else Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // Next Button
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSkipNext()
                        },
                        modifier = Modifier.size(width = 40.dp, height = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
    }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    position: kotlinx.coroutines.flow.StateFlow<Long>,
    duration: kotlinx.coroutines.flow.StateFlow<Long>,
    accent: Color
) {
    val currentPositionMs by position.collectAsState()
    val durationMs by duration.collectAsState()
    val progress = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
        color = accent,
        trackColor = Color.Transparent
    )
}
