package com.example.laya.ui.player

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.data.local.preferences.PlayerLayout
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.download.OnlineDownloadStatus
import com.example.laya.playback.player.RepeatMode as LayaRepeatMode
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.TrackDownloadStatusButton
import com.example.laya.ui.theme.harmonyAccent
import com.example.laya.ui.theme.LocalReducedMotion
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Now Playing > Player page.
 *
 * Layout (top to bottom): artwork area (takes ALL remaining height, artwork is a square sized to
 * fit it), title/artist + heart, seek bar, transport controls, lyrics preview + queue button.
 * Solid colours only: no gradients are drawn in this file.
 *
 * The public signature is unchanged so existing callers keep compiling. [onMoreClick] is kept for
 * compatibility but no longer rendered here, because the Now Playing top bar already has the same
 * overflow button. Wire the top bar's menu to the same action if it is not already.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun PlayerPage(
    song: Song?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    onlineBitrate: Int? = null,
    artworkTintEnabled: Boolean = true,
    bufferedPosition: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    currentPositionMs: Long,
    durationMs: Long,
    repeatMode: LayaRepeatMode,
    isShuffle: Boolean,
    playerLayout: PlayerLayout,
    miniLyricsText: String?,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onLyricsPreviewClick: () -> Unit,
    onMoreClick: () -> Unit,
    onQueueClick: () -> Unit = {},
    onGoToArtist: (String) -> Unit = {},
    downloadStatus: OnlineDownloadStatus? = null,
    downloadProgress: Float? = null,
    onDownloadAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    positionFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    durationFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    lyrics: com.example.laya.domain.model.Lyrics? = null
) {
    if (song == null) return
    val accent = harmonyAccent(song?.isOnline == true)
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val tick: () -> Unit = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    val ambient = if (song.isOnline && artworkTintEnabled) playerArtworkSurface(song.artworkUri) else Color.Transparent
    var showArtistDialog by remember { mutableStateOf(false) }
    val parsedArtists = remember(song.artist, song.title) {
        ArtistCreditParser.parse(song.artist, song.title)
    }

    if (showArtistDialog) {
        AlertDialog(
            onDismissRequest = { showArtistDialog = false },
            title = {
                Text(
                    text = "Artists in this track",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    parsedArtists.forEach { artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showArtistDialog = false
                                    onGoToArtist(artist.key)
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = artist.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (artist.isPrimary) "Primary Artist" else "Featured Artist",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showArtistDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().background(ambient),
        contentAlignment = Alignment.TopCenter
    ) {
        val compact = maxHeight < 450.dp || LocalDensity.current.fontScale >= 1.3f
        val compactArtwork = minOf(maxHeight * 0.45f, 235.dp)
        val heightModifier = if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier.fillMaxHeight()
        Column(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().then(heightModifier).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ---- Artwork area: takes every pixel the other rows don't need, no stray gaps ----
            BoxWithConstraints(
                modifier = (if (compact) Modifier.height(compactArtwork) else Modifier.weight(1f))
                    .fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                // Square that fits the area: full width on phones, shrinks on short screens, capped on tablets.
                val artSize: Dp = maxOf(minOf(maxWidth, maxHeight, 420.dp), 0.dp)

                when (playerLayout) {
                    PlayerLayout.CLASSIC -> {
                        ArtworkImage(
                            artworkUri = song.artworkUri,
                            size = artSize,
                            shape = RoundedCornerShape(24.dp)
                        )
                    }

                    PlayerLayout.VINYL -> {
                        VinylRecord(
                            song = song,
                            size = artSize,
                            isPlaying = isPlaying,
                            reducedMotion = reducedMotion
                        )
                    }

                    PlayerLayout.MINIMAL -> {
                        ArtworkImage(
                            artworkUri = song.artworkUri,
                            size = artSize * 0.7f,
                            shape = RoundedCornerShape(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Title / artist + heart (queue and more live elsewhere, see below) ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        // lineHeight is set explicitly: displayMedium's default line height is ~52sp,
                        // which left a big empty band above/below a 24sp title.
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 24.sp,
                            lineHeight = 30.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${song.artist} \u2022 ${song.album}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .heightIn(min = 24.dp)
                            .clickable(enabled = song.artist.isNotBlank()) {
                                tick()
                                if (parsedArtists.size == 1) {
                                    onGoToArtist(parsedArtists[0].key)
                                } else {
                                    showArtistDialog = true
                                }
                            }
                    )
                }

                if (onDownloadAction != null && song.isDownloadPermitted()) {
                    TrackDownloadStatusButton(
                        song = song,
                        status = downloadStatus,
                        progressFraction = downloadProgress,
                        onDownload = onDownloadAction,
                        onCancel = onDownloadAction,
                        onRetry = onDownloadAction,
                        onRemove = onDownloadAction
                    )
                }

                IconButton(
                    onClick = {
                        tick()
                        onToggleLike()
                    }
                ) {
                    Icon(
                        imageVector = if (song.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (song.isLiked) "Unlike" else "Like",
                        tint = if (song.isLiked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (song.isOnline) {
                Text(onlineBitrate?.let { "Online \u00B7 $it kbps" } ?: "Online",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ---- Seek bar (self-contained, collects position/duration directly when flow provided) ----
            PlayerSeekBar(
                currentPositionMs = currentPositionMs,
                durationMs = durationMs,
                onSeekTo = onSeekTo,
                accent = accent,
                bufferedPosition = bufferedPosition.takeIf { song.isOnline },
                positionFlow = positionFlow,
                durationFlow = durationFlow
            )

            Spacer(modifier = Modifier.height(8.dp))

            // ---- Transport controls ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        tick()
                        onToggleShuffle()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (isShuffle) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }

                IconButton(
                    onClick = {
                        tick()
                        onSkipPrevious()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous",
                        modifier = Modifier.size(36.dp)
                    )
                }

                val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            onPlayPause()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isBuffering) CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        color = onAccent,
                        strokeWidth = 3.dp
                    ) else Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = onAccent,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(
                    onClick = {
                        tick()
                        onSkipNext()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next",
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(
                    onClick = {
                        tick()
                        onCycleRepeat()
                    }
                ) {
                    Icon(
                        imageVector = if (repeatMode == LayaRepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (repeatMode != LayaRepeatMode.OFF) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Bottom row: lyrics preview (fills the width) + queue button ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .clickable {
                            tick()
                            onLyricsPreviewClick()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val liveLyricsLine = if (lyrics != null && positionFlow != null) {
                        val livePosMs by positionFlow.collectAsState()
                        remember(lyrics, livePosMs) {
                            val idx = com.example.laya.ui.lyrics.findActiveLyricIndex(
                                lyrics.lines,
                                livePosMs + lyrics.offsetMs
                            )
                            if (idx >= 0) lyrics.lines[idx].text else null
                        }
                    } else {
                        miniLyricsText
                    }
                    Text(
                        text = liveLyricsLine ?: "Tap to view lyrics",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (liveLyricsLine != null) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(
                    onClick = {
                        tick()
                        onQueueClick()
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "Queue",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/**
 * Rotating vinyl. Uses an Animatable + graphicsLayer so that:
 *  - pausing freezes the record at its current angle (it no longer snaps back to 0),
 *  - the rotation does not recompose the whole page every frame.
 */
@Composable
private fun VinylRecord(
    song: Song,
    size: Dp,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    onlineBitrate: Int? = null,
    artworkTintEnabled: Boolean = true,
    bufferedPosition: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    reducedMotion: Boolean
) {
    val angle = remember { Animatable(0f) }

    LaunchedEffect(isPlaying, reducedMotion) {
        if (isPlaying && !reducedMotion) {
            while (true) {
                angle.animateTo(
                    targetValue = angle.value + 360f,
                    animationSpec = tween(durationMillis = 12000, easing = LinearEasing)
                )
                angle.snapTo(angle.value % 360f)
            }
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = angle.value }
            .clip(CircleShape)
            .background(Color(0xFF111111))
            .border(6.dp, Color(0xFF222222), CircleShape)
            .border(16.dp, Color(0xFF181818), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        ArtworkImage(
            artworkUri = song.artworkUri,
            size = size * 0.38f,
            shape = CircleShape
        )
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color(0xFF000000))
        )
    }
}

/**
 * Seek bar with elapsed / total labels.
 *
 * Robustness rules (the old bar rendered a thick bar at the start and a dot at the far end with
 * 0:00 / 0:00, which is what a negative or zero duration does):
 *  - Media3 reports C.TIME_UNSET (a huge negative number) until an item is prepared, so duration
 *    and position are clamped here; with an unknown duration the slider is disabled at 0.
 *  - While dragging, the thumb follows the finger and the label shows the target time; the seek
 *    happens on release, and the thumb is held at the target briefly so it does not jump back.
 */
@Composable
private fun PlayerSeekBar(
    currentPositionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
    bufferedPosition: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    positionFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    durationFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null
) {
    val activePosMs = if (positionFlow != null) positionFlow.collectAsState().value else currentPositionMs
    val activeDurMs = if (durationFlow != null) durationFlow.collectAsState().value else durationMs
    val safeDuration = activeDurMs.coerceAtLeast(0L)
    val safePosition = if (safeDuration > 0L) activePosMs.coerceIn(0L, safeDuration) else 0L
    val playedFraction =
        if (safeDuration > 0L) safePosition.toFloat() / safeDuration.toFloat() else 0f

    var dragFraction by remember { mutableFloatStateOf(-1f) }
    var pendingFraction by remember { mutableFloatStateOf(-1f) }

    LaunchedEffect(pendingFraction) {
        if (pendingFraction >= 0f) {
            delay(700)
            pendingFraction = -1f
        }
    }

    val shownFraction = when {
        dragFraction >= 0f -> dragFraction
        pendingFraction >= 0f -> pendingFraction
        else -> playedFraction
    }.coerceIn(0f, 1f)

    val shownPositionMs =
        if (safeDuration > 0L) (shownFraction * safeDuration).toLong() else 0L

    val inactiveTrack = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)

    Column(modifier = modifier.fillMaxWidth()) {
        Slider(
            value = shownFraction,
            onValueChange = { dragFraction = it },
            onValueChangeFinished = {
                if (dragFraction >= 0f && safeDuration > 0L) {
                    pendingFraction = dragFraction
                    onSeekTo((dragFraction * safeDuration).toLong())
                }
                dragFraction = -1f
            },
            enabled = safeDuration > 0L,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = inactiveTrack,
                disabledThumbColor = accent.copy(alpha = 0.38f),
                disabledActiveTrackColor = accent.copy(alpha = 0.38f),
                disabledInactiveTrackColor = inactiveTrack
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (bufferedPosition != null) {
            val buffered by bufferedPosition.collectAsState()
            if (safeDuration > 0) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { (buffered.toFloat() / safeDuration).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(2.dp)
                )
            }
        }
        // 10dp lines the labels up with the ends of the slider track (half the thumb width).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatPlaybackTime(shownPositionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (bufferedPosition != null) "-${formatPlaybackTime(safeDuration - shownPositionMs)}" else formatPlaybackTime(safeDuration),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}