package com.example.laya.playback.player

import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsSyncEngine @Inject constructor() {
    private var currentLyrics: Lyrics? = null
    private val _currentLine = MutableStateFlow<String?>(null)
    val currentLine: StateFlow<String?> = _currentLine.asStateFlow()

    fun setLyrics(lyrics: Lyrics?) {
        currentLyrics = lyrics
        if (lyrics == null || lyrics.lines.isEmpty()) {
            _currentLine.value = null
        }
    }

    /**
     * Binary search to find line matching current playback position.
     * Complexity: O(log N).
     */
    fun findLineAtPosition(positionMs: Long): String? {
        val lines = currentLyrics?.lines ?: return null
        return lines.getOrNull(findActiveLyricIndex(lines, positionMs))?.text
    }

    fun updatePosition(positionMs: Long) {
        val line = findLineAtPosition(positionMs)
        if (_currentLine.value != line) {
            _currentLine.value = line
        }
    }
}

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
