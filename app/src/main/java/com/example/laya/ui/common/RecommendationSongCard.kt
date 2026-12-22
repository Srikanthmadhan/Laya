package com.example.laya.ui.common

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecommendationSongCard(
    song: Song,
    openAlbum: (Song) -> Unit,
    play: (Song) -> Unit,
    more: (Song) -> Unit,
    footer: @Composable ColumnScope.() -> Unit = {}
) {
    val view = LocalView.current
    val open = {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        openAlbum(song)
    }
    val menu = {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        more(song)
    }
    Column(Modifier.width(128.dp)) {
        Box {
            ArtworkImage(song.artworkUri, size = 128.dp, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                    onClickLabel = "Open album", onLongClickLabel = "Song actions",
                    onClick = open, onLongClick = menu))
            FilledIconButton(onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                play(song)
            }, enabled = song.isAvailable,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(38.dp),
                shape = CircleShape) {
                Icon(Icons.Default.PlayArrow, "Play ${song.title}")
            }
        }
        Column(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = menu)) {
            Text(song.title, Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        footer()
    }
}
