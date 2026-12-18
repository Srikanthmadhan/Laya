package com.example.laya.ui.player

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.theme.GlassBackgroundAmoled
import com.example.laya.ui.theme.GlassBackgroundDark
import com.example.laya.ui.theme.GlassBackgroundLight
import com.example.laya.ui.theme.GlassBorderDark
import com.example.laya.ui.theme.GlassBorderLight
import com.example.laya.ui.theme.harmonyAccent
import com.example.laya.ui.theme.LocalReducedMotion
import com.example.laya.ui.theme.LocalThemeConfig
import com.example.laya.ui.theme.ThemeMode
import com.example.laya.ui.theme.glassmorphic

@Composable
fun MiniPlayer(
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
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = song != null,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = modifier
    ) {
        if (song == null) return@AnimatedVisibility

        val themeConfig = LocalThemeConfig.current
        val accent = harmonyAccent(song?.isOnline == true)
        val reducedMotion = LocalReducedMotion.current
        val view = LocalView.current

        val isDark = when (themeConfig.themeMode) {
            ThemeMode.SYSTEM -> MaterialTheme.colorScheme.background.red < 0.5f
            ThemeMode.DARK, ThemeMode.AMOLED -> true
            ThemeMode.LIGHT -> false
        }

        val bgColor = when (themeConfig.themeMode) {
            ThemeMode.AMOLED -> GlassBackgroundAmoled
            ThemeMode.LIGHT -> GlassBackgroundLight
            else -> GlassBackgroundDark
        }

        val borderColor = if (isDark) GlassBorderDark else GlassBorderLight

        var swipeOffset by remember { mutableFloatStateOf(0f) }
        val draggableState = rememberDraggableState { delta ->
            swipeOffset += delta
            if (swipeOffset < -80f) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSkipNext()
                swipeOffset = 0f
            } else if (swipeOffset > 80f) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSkipPrevious()
                swipeOffset = 0f
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .height(64.dp)
                .glassmorphic(
                    backgroundColor = bgColor,
                    borderColor = borderColor,
                    blurRadius = 24.dp,
                    shape = RoundedCornerShape(16.dp),
                    borderWidth = 1.dp,
                    reducedMotion = reducedMotion
                )
                .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onExpand()
                }
                .draggable(
                    state = draggableState,
                    orientation = Orientation.Horizontal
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
