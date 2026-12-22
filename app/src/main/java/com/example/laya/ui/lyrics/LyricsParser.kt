package com.example.laya.ui.lyrics

import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.domain.model.LyricsWord
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

object LyricsParser {

    private val TIME_TAG_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val WORD_TAG_PATTERN = Pattern.compile("<(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?>([^<]+)")
    private val OFFSET_PATTERN = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]", Pattern.CASE_INSENSITIVE)
    private val METADATA_TAG_PATTERN = Pattern.compile("\\[(ti|ar|al|by|au|id|tool|la|length|re|ve):.*?\\]", Pattern.CASE_INSENSITIVE)

    /**
     * Reads text from input stream detecting UTF-8, UTF-8 BOM, UTF-16 LE, UTF-16 BE, or falling back to ISO-8859-1.
     */
    fun readStringWithEncodingDetection(inputStream: InputStream): String {
        val bytes = inputStream.readBytes()
        if (bytes.isEmpty()) return ""

        return when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> {
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            }
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> {
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> {
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            else -> {
                val charset = if (isValidUtf8(bytes)) StandardCharsets.UTF_8 else Charset.forName("ISO-8859-1")
                String(bytes, charset)
            }
        }
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b <= 0x7F -> i++
                b in 0xC2..0xDF -> {
                    if (i + 1 >= bytes.size || (bytes[i + 1].toInt() and 0xC0) != 0x80) return false
                    i += 2
                }
                b in 0xE0..0xEF -> {
                    if (i + 2 >= bytes.size ||
                        (bytes[i + 1].toInt() and 0xC0) != 0x80 ||
                        (bytes[i + 2].toInt() and 0xC0) != 0x80) return false
                    i += 3
                }
                b in 0xF0..0xF4 -> {
                    if (i + 3 >= bytes.size ||
                        (bytes[i + 1].toInt() and 0xC0) != 0x80 ||
                        (bytes[i + 2].toInt() and 0xC0) != 0x80 ||
                        (bytes[i + 3].toInt() and 0xC0) != 0x80) return false
                    i += 4
                }
                else -> return false
            }
        }
        return true
    }

    /**
     * Parses raw LRC or TXT content into structured Lyrics.
     */
    fun parse(songKey: String, rawContent: String, isLrcFile: Boolean = true): Lyrics {
        if (rawContent.isBlank()) {
            return Lyrics(songKey = songKey, rawText = rawContent, isSynced = false, lines = emptyList())
        }

        if (!isLrcFile) {
            // Plain text unsynced lyrics
            val plainLines = rawContent.lines()
                .filter { it.isNotBlank() }
                .mapIndexed { index, text ->
                    LyricsLine(startMs = index * 1000L, text = text)
                }
            return Lyrics(
                songKey = songKey,
                rawText = rawContent,
                isSynced = false,
                offsetMs = 0L,
                lines = plainLines
            )
        }

        val lines = rawContent.lines()
        val globalOffsetMs = lines.asSequence().mapNotNull { line ->
            val matcher = OFFSET_PATTERN.matcher(line.trim())
            if (matcher.matches()) matcher.group(1)?.toIntOrNull()?.toLong() else null
        }.lastOrNull() ?: 0L
        val parsedLines = mutableListOf<LyricsLine>()

        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.isEmpty()) continue

            // Check for metadata tags [ti:], [ar:], etc.
            if (METADATA_TAG_PATTERN.matcher(trimmed).matches()) {
                continue
            }

            // Extract all timestamps in this line
            val timeMatcher = TIME_TAG_PATTERN.matcher(trimmed)
            val timestamps = mutableListOf<Long>()
            var lastMatchEnd = 0

            while (timeMatcher.find()) {
                val min = timeMatcher.group(1)?.toLongOrNull() ?: 0L
                val sec = timeMatcher.group(2)?.toLongOrNull() ?: 0L
                val fracStr = timeMatcher.group(3) ?: "0"
                val frac = when (fracStr.length) {
                    1 -> fracStr.toLong() * 100
                    2 -> fracStr.toLong() * 10
                    else -> fracStr.take(3).toLong()
                }
                val timeMs = (min * 60 + sec) * 1000L + frac
                timestamps.add(timeMs)
                lastMatchEnd = timeMatcher.end()
            }

            if (timestamps.isEmpty()) {
                continue
            }

            val textAfterTime = trimmed.substring(lastMatchEnd)

            // Check for enhanced LRC word timestamps: <mm:ss.xx> word <mm:ss.xx> word
            val words = mutableListOf<LyricsWord>()
            val wordMatcher = WORD_TAG_PATTERN.matcher(textAfterTime)
            var cleanText = textAfterTime

            if (wordMatcher.find()) {
                wordMatcher.reset()
                val cleanSb = StringBuilder()
                var previousEnd = 0
                while (wordMatcher.find()) {
                    val wMin = wordMatcher.group(1)?.toLongOrNull() ?: 0L
                    val wSec = wordMatcher.group(2)?.toLongOrNull() ?: 0L
                    val wFracStr = wordMatcher.group(3) ?: "0"
                    val wFrac = when (wFracStr.length) {
                        1 -> wFracStr.toLong() * 100
                        2 -> wFracStr.toLong() * 10
                        else -> wFracStr.take(3).toLong()
                    }
                    val wStart = (wMin * 60 + wSec) * 1000L + wFrac
                    val wordText = wordMatcher.group(4)?.trim() ?: ""
                    cleanSb.append(textAfterTime, previousEnd, wordMatcher.start()).append(wordMatcher.group(4))
                    previousEnd = wordMatcher.end()
                    words.add(LyricsWord(startMs = wStart, endMs = wStart + 400L, word = wordText))
                }
                cleanText = cleanSb.append(textAfterTime.substring(previousEnd)).toString()
            }

            for (ts in timestamps) {
                val lineStart = (ts + globalOffsetMs).coerceAtLeast(0L)
                val shift = ts - timestamps.first() + globalOffsetMs
                parsedLines.add(
                    LyricsLine(
                        startMs = lineStart,
                        text = cleanText,
                        words = words.map { word ->
                            word.copy(
                                startMs = (word.startMs + shift).coerceAtLeast(0L),
                                endMs = (word.endMs + shift).coerceAtLeast(0L)
                            )
                        }
                    )
                )
            }
        }

        // Sort by startMs
        val sorted = parsedLines.sortedBy { it.startMs }

        // Compute endMs for each line (up to next line start or +5 seconds)
        val withEndTimes = sorted.mapIndexed { index, item ->
            val nextStart = if (index + 1 < sorted.size) sorted[index + 1].startMs else item.startMs + 5000L
            item.copy(endMs = nextStart)
        }

        val isSynced = withEndTimes.isNotEmpty()
        return Lyrics(
            songKey = songKey,
            rawText = rawContent,
            isSynced = isSynced,
            offsetMs = globalOffsetMs,
            lines = withEndTimes
        )
    }
}
