package com.example.laya.playback.player

import com.example.laya.domain.model.Lyrics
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
        if (lines.isEmpty()) return null

        var low = 0
        var high = lines.size - 1
        var resultIndex = -1

        while (low <= high) {
            val mid = (low + high).ushr(1)
            val line = lines[mid]
            if (line.startMs <= positionMs) {
                resultIndex = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        return if (resultIndex in lines.indices) lines[resultIndex].text else null
    }

    fun updatePosition(positionMs: Long) {
        val line = findLineAtPosition(positionMs)
        if (_currentLine.value != line) {
            _currentLine.value = line
        }
    }
}
