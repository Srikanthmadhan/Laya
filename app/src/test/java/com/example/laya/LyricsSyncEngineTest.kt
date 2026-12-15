package com.example.laya

import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.playback.player.LyricsSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LyricsSyncEngineTest {

    private lateinit var engine: LyricsSyncEngine

    @Before
    fun setup() {
        engine = LyricsSyncEngine()
    }

    @Test
    fun testBinarySearchFindsCorrectLine() {
        val lines = listOf(
            LyricsLine(startMs = 1000L, endMs = 3000L, text = "Line 1"),
            LyricsLine(startMs = 3500L, endMs = 6000L, text = "Line 2"),
            LyricsLine(startMs = 6500L, endMs = 9000L, text = "Line 3"),
            LyricsLine(startMs = 10000L, endMs = 15000L, text = "Line 4")
        )
        val lyrics = Lyrics(songKey = "test_song", rawText = "", lines = lines, isSynced = true)
        engine.setLyrics(lyrics)

        // Before first line
        assertNull(engine.findLineAtPosition(500L))

        // Exactly at start of Line 1
        assertEquals("Line 1", engine.findLineAtPosition(1000L))

        // In between lines (before Line 2 starts, Line 1 was last started)
        assertEquals("Line 1", engine.findLineAtPosition(2000L))

        // Line 2
        assertEquals("Line 2", engine.findLineAtPosition(4000L))

        // Line 3
        assertEquals("Line 3", engine.findLineAtPosition(7000L))

        // Beyond last line
        assertEquals("Line 4", engine.findLineAtPosition(20000L))
    }

    @Test
    fun testUpdatePositionEmitsStateFlow() {
        val lines = listOf(
            LyricsLine(startMs = 1000L, endMs = 2000L, text = "First line"),
            LyricsLine(startMs = 3000L, endMs = 4000L, text = "Second line")
        )
        val lyrics = Lyrics(songKey = "test_song", rawText = "", lines = lines, isSynced = true)
        engine.setLyrics(lyrics)

        engine.updatePosition(500L)
        assertNull(engine.currentLine.value)

        engine.updatePosition(1500L)
        assertEquals("First line", engine.currentLine.value)

        engine.updatePosition(3500L)
        assertEquals("Second line", engine.currentLine.value)
    }

    @Test
    fun testEmptyOrNullLyricsReturnsNull() {
        engine.setLyrics(null)
        assertNull(engine.findLineAtPosition(1000L))

        val emptyLyrics = Lyrics(songKey = "test_song", rawText = "", lines = emptyList(), isSynced = false)
        engine.setLyrics(emptyLyrics)
        assertNull(engine.findLineAtPosition(1000L))
    }
}
