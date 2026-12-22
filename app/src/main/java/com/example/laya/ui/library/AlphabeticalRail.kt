package com.example.laya.ui.library

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.domain.model.Song
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.delay

private val alphabet = ('A'..'Z').toList() + '#'

private fun letterAt(y: Float, height: Int): Char =
    alphabet[(y / height.coerceAtLeast(1) * alphabet.size).toInt().coerceIn(alphabet.indices)]

internal fun titleSection(title: String): Char {
    val normalized = Normalizer.normalize(title.trimStart(), Normalizer.Form.NFD)
    val initial = normalized.firstOrNull()?.uppercaseChar()
    return initial?.takeIf { it in 'A'..'Z' } ?: '#'
}

internal fun sortAlphabeticalSongs(songs: List<Song>, locale: Locale, descending: Boolean): List<Song> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
    val keyed = songs.map { it to titleSection(it.title) }
    return keyed.sortedWith { first, second ->
        val firstGroup = alphabet.indexOf(first.second)
        val secondGroup = alphabet.indexOf(second.second)
        val order = if (firstGroup == secondGroup) {
            collator.compare(first.first.title.trimStart(), second.first.title.trimStart())
        } else if (first.second == '#' || second.second == '#') {
            return@sortedWith firstGroup.compareTo(secondGroup)
        } else {
            firstGroup.compareTo(secondGroup)
        }
        if (descending) -order else order
    }.map { it.first }
}

internal fun alphabeticalIndex(songs: List<Song>): Map<Char, Int> = buildMap {
    songs.forEachIndexed { index, song -> putIfAbsent(titleSection(song.title), index) }
}

@Composable
internal fun AlphabeticalRail(
    songs: List<Song>,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val sections = remember(songs) { songs.map { titleSection(it.title) } }
    val indices = remember(songs) { alphabeticalIndex(songs) }
    val current by remember(sections, listState) {
        derivedStateOf { sections.getOrNull(listState.firstVisibleItemIndex) }
    }
    val view = LocalView.current
    var indicator by remember { mutableStateOf<Char?>(null) }
    var dragging by remember { mutableStateOf(false) }
    fun select(letter: Char) {
        val index = indices[letter] ?: return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        listState.requestScrollToItem(index)
        indicator = letter
    }
    LaunchedEffect(indicator, dragging) {
        if (indicator != null && !dragging) {
            delay(650)
            indicator = null
        }
    }

    BoxWithConstraints(modifier.width(32.dp).fillMaxHeight().testTag("alphabetical-rail")) {
        // Scaffold and the enclosing Songs row already exclude the mini player and system bars.
        // Fit native glyphs inside each measured slot, including the Q descender.
        val fontSize = with(LocalDensity.current) {
            (maxHeight.toPx() / alphabet.size * .78f).toSp().value.coerceAtMost(12f).sp
        }
        val letterStyle = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.SansSerif,
            fontSize = fontSize,
            lineHeight = fontSize * 1.18f,
            platformStyle = PlatformTextStyle(includeFontPadding = false)
        )
        Column(
            Modifier.fillMaxWidth().fillMaxHeight()
                .pointerInput(indices, listState) {
                    detectTapGestures { position -> select(letterAt(position.y, size.height)) }
                }
                .pointerInput(indices, listState) {
                    detectVerticalDragGestures(
                        onDragStart = { position ->
                            dragging = true
                            select(letterAt(position.y, size.height))
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false }
                    ) { change, _ ->
                        val letter = letterAt(change.position.y, size.height)
                        if (letter != indicator) select(letter)
                    }
                }
        ) {
            alphabet.forEach { letter ->
                val available = letter in indices
                val highlighted = (indicator ?: current) == letter
                Box(
                    Modifier.weight(1f).fillMaxWidth().semantics {
                        role = Role.Button
                        selected = highlighted
                        if (available) onClick { select(letter); true }
                    }.testTag("alphabet-$letter"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        letter.toString(),
                        style = letterStyle,
                        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            highlighted -> MaterialTheme.colorScheme.primary
                            available -> MaterialTheme.colorScheme.onSurface.copy(alpha = .72f)
                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = .45f)
                        }
                    )
                }
            }
        }
        indicator?.let { letter ->
            Box(
                Modifier.align(Alignment.Center)
                    .offset(x = (-54).dp)
                    .requiredSize(52.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(letter.toString(), fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
