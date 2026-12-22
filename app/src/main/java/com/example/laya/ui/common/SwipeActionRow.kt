package com.example.laya.ui.common

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import kotlin.math.abs

internal val LocalSongSwipeAction = staticCompositionLocalOf<((Song, Boolean) -> Unit)?> { null }

@Composable
internal fun SwipeActionRow(
    enabled: Boolean,
    onRight: (() -> Unit)?,
    onLeft: (() -> Unit)?,
    modifier: Modifier = Modifier,
    removal: Boolean = false,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val view = LocalView.current
    val threshold = with(LocalDensity.current) { 84.dp.toPx() }
    val limit = threshold * 1.5f
    val right by rememberUpdatedState(onRight)
    val left by rememberUpdatedState(onLeft)
    var dragging by remember { mutableStateOf(false) }
    var offset by remember { mutableFloatStateOf(0f) }
    val translation by animateFloatAsState(offset, if (dragging) snap() else tween(180), label = "Song swipe")
    Box(modifier.fillMaxWidth().clipToBounds().pointerInput(threshold, limit) {
        detectHorizontalDragGestures(
            onDragStart = { dragging = true; offset = 0f },
            onDragCancel = { offset = 0f; dragging = false },
            onDragEnd = {
                val action = when {
                    offset >= threshold -> right
                    offset <= -threshold -> left
                    else -> null
                }
                offset = 0f
                dragging = false
                if (action != null) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    action()
                }
            }
        ) { change, amount ->
            change.consume()
            offset = (offset + amount).coerceIn(if (left != null) -limit else 0f, if (right != null) limit else 0f)
        }
    }) {
        if (abs(translation) > 1f) {
            val next = translation > 0f
            val color = if (removal) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
            val foreground = if (removal) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
            Box(Modifier.matchParentSize().background(color).padding(horizontal = 12.dp),
                contentAlignment = if (next) Alignment.CenterStart else Alignment.CenterEnd) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (removal) Icons.Outlined.Delete else if (next) Icons.AutoMirrored.Filled.QueueMusic
                        else Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = foreground)
                    Text(if (removal) "Remove" else if (next) "Play Next" else "Add to Queue",
                        color = foreground, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX = translation }
            .then(if (abs(translation) > 1f) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) { content() }
    }
}
