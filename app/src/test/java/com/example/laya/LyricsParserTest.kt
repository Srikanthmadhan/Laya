package com.example.laya

import com.example.laya.ui.lyrics.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class LyricsParserTest {
    @Test
    fun appliesTrailingOffsetAndShiftsWordTimingForRepeatedLines() {
        val raw = "[00:01.2][00:05.2]<00:01.3>Sample\n[offset:+200]"
        val result = LyricsParser.parse("track", raw)
        assertEquals(listOf(1_400L, 5_400L), result.lines.map { it.startMs })
        assertEquals(listOf(1_500L, 5_500L), result.lines.map { it.words.single().startMs })
    }

    @Test
    fun testStandardLrcParsing() {
        val lrc = """
            [ti:Test Title]
            [ar:Test Artist]
            [00:05.50]First line of song
            [00:12.80]Second line of song
            [00:20.123]Third line with 3-digit ms
        """.trimIndent()

        val parsed = LyricsParser.parse("song_1", lrc, isLrcFile = true)
        assertTrue(parsed.isSynced)
        assertEquals(3, parsed.lines.size)

        assertEquals(5500L, parsed.lines[0].startMs)
        assertEquals("First line of song", parsed.lines[0].text)

        assertEquals(12800L, parsed.lines[1].startMs)
        assertEquals("Second line of song", parsed.lines[1].text)

        assertEquals(20123L, parsed.lines[2].startMs)
        assertEquals("Third line with 3-digit ms", parsed.lines[2].text)
    }

    @Test
    fun testMultipleTimestampsPerLine() {
        val lrc = """
            [00:10.00][00:30.00]Chorus repeating line
        """.trimIndent()

        val parsed = LyricsParser.parse("song_2", lrc, isLrcFile = true)
        assertEquals(2, parsed.lines.size)
        assertEquals(10000L, parsed.lines[0].startMs)
        assertEquals(30000L, parsed.lines[1].startMs)
        assertEquals("Chorus repeating line", parsed.lines[0].text)
        assertEquals("Chorus repeating line", parsed.lines[1].text)
    }

    @Test
    fun testOffsetTag() {
        val lrc = """
            [offset:+500]
            [00:04.00]Offset line
        """.trimIndent()

        val parsed = LyricsParser.parse("song_3", lrc, isLrcFile = true)
        assertEquals(1, parsed.lines.size)
        assertEquals(4500L, parsed.lines[0].startMs)
    }

    @Test
    fun testWordTimestamps() {
        val lrc = """
            [00:02.00]<00:02.00> Hello <00:02.50> World
        """.trimIndent()

        val parsed = LyricsParser.parse("song_4", lrc, isLrcFile = true)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals(" Hello  World", line.text)
        assertEquals(2, line.words.size)
        assertEquals("Hello", line.words[0].word)
        assertEquals("World", line.words[1].word)
    }

    @Test
    fun testPlainTxtLyrics() {
        val txt = """
            Just a plain lyrics file
            With multiple lines
            No timestamps at all
        """.trimIndent()

        val parsed = LyricsParser.parse("song_5", txt, isLrcFile = false)
        assertFalse(parsed.isSynced)
        assertEquals(3, parsed.lines.size)
        assertEquals("Just a plain lyrics file", parsed.lines[0].text)
    }

    @Test
    fun testUtf8BomDetection() {
        val original = "தமிழ் பாடல் வரிகள்" // Tamil text
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + original.toByteArray(StandardCharsets.UTF_8)
        val stream = ByteArrayInputStream(bytes)

        val result = LyricsParser.readStringWithEncodingDetection(stream)
        assertEquals(original, result)
    }

    @Test
    fun testUtf16LeDetection() {
        val original = "Hindi / Tamil lyrics"
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + original.toByteArray(StandardCharsets.UTF_16LE)
        val stream = ByteArrayInputStream(bytes)

        val result = LyricsParser.readStringWithEncodingDetection(stream)
        assertEquals(original, result)
    }
}
