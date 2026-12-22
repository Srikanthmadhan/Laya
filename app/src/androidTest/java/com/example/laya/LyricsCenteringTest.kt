package com.example.laya

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.domain.model.Song
import com.example.laya.ui.lyrics.LYRICS_MANUAL_SCROLL_TIMEOUT_MS
import com.example.laya.ui.lyrics.LyricsPage
import com.example.laya.ui.theme.LayaTheme
import com.example.laya.ui.theme.LocalReducedMotion
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class LyricsCenteringTest {

    @get:Rule
    val compose = createComposeRule()

    private val testSong = Song(
        title = "Multilingual Test",
        artist = "Laya QA",
        album = "Anchoring",
        durationMs = 120_000L,
        isOnline = false,
        storedKey = "test:centering"
    )

    private val syncedLines = listOf(
        LyricsLine(startMs = 1_000L, endMs = 4_000L, text = "First opening line"),
        LyricsLine(startMs = 4_000L, endMs = 8_000L, text = "வசீகரா என் நெஞ்சினிக்க"),
        LyricsLine(startMs = 8_000L, endMs = 12_000L, text = "هذه كلمات عربية متعددة الأسطر لاختبار المحاذاة الصحيحة"),
        LyricsLine(
            startMs = 12_000L,
            endMs = 16_000L,
            text = "A deliberately long multiline lyric stanza that wraps across several visual lines inside narrow mobile and wider tablet viewports alike"
        ),
        LyricsLine(startMs = 16_000L, endMs = 20_000L, text = "Line five"),
        LyricsLine(startMs = 20_000L, endMs = 24_000L, text = "Line six middle"),
        LyricsLine(
            startMs = 24_000L,
            endMs = 28_000L,
            text = "Line seven multiline middle stanza wrapping smoothly across two or three lines during active playback"
        ),
        LyricsLine(startMs = 28_000L, endMs = 32_000L, text = "Line eight"),
        LyricsLine(startMs = 32_000L, endMs = 36_000L, text = "Line nine"),
        LyricsLine(startMs = 36_000L, endMs = 40_000L, text = "Line ten"),
        LyricsLine(startMs = 40_000L, endMs = 44_000L, text = "Line eleven"),
        LyricsLine(startMs = 44_000L, endMs = 48_000L, text = "Line twelve"),
        LyricsLine(startMs = 48_000L, endMs = 52_000L, text = "Line thirteen"),
        LyricsLine(startMs = 52_000L, endMs = 56_000L, text = "Line fourteen"),
        LyricsLine(startMs = 56_000L, endMs = 60_000L, text = "Final closing lyric line")
    )

    private fun syncedLyrics(lines: List<LyricsLine> = syncedLines) = Lyrics(
        songKey = testSong.stableSongKey,
        rawText = lines.joinToString("\n") { it.text },
        isSynced = true,
        offsetMs = 0L,
        lines = lines,
        source = "MANUAL"
    )

    private fun assertLineTopNatural(index: Int, maxOffsetFromViewportTopPx: Float = 140f) {
        val viewportBounds = compose.onNodeWithTag("lyrics-viewport").fetchSemanticsNode().boundsInRoot
        val lineBounds = compose.onNodeWithTag("lyrics-line-$index").fetchSemanticsNode().boundsInRoot
        val delta = lineBounds.top - viewportBounds.top
        assertTrue(
            "Expected beginning line $index top ($lineBounds.top) near viewport top (${viewportBounds.top}), delta=$delta",
            delta in 0f..maxOffsetFromViewportTopPx
        )
    }

    private fun assertLineCentered(index: Int, tolerancePx: Float = 28f) {
        val viewportBounds = compose.onNodeWithTag("lyrics-viewport").fetchSemanticsNode().boundsInRoot
        val lineBounds = compose.onNodeWithTag("lyrics-line-$index").fetchSemanticsNode().boundsInRoot
        val viewportCenterY = viewportBounds.top + viewportBounds.height * .36f
        val lineCenterY = (lineBounds.top + lineBounds.bottom) / 2f
        val delta = abs(lineCenterY - viewportCenterY)
        assertTrue(
            "Expected line $index center ($lineCenterY) within ${tolerancePx}px of viewport center ($viewportCenterY), delta=$delta",
            delta <= tolerancePx
        )
    }

    private fun assertLineBottomNatural(index: Int, maxOffsetFromViewportBottomPx: Float = 160f) {
        val viewportBounds = compose.onNodeWithTag("lyrics-viewport").fetchSemanticsNode().boundsInRoot
        val lineBounds = compose.onNodeWithTag("lyrics-line-$index").fetchSemanticsNode().boundsInRoot
        val delta = viewportBounds.bottom - lineBounds.bottom
        assertTrue(
            "Expected ending line $index bottom (${lineBounds.bottom}) near viewport bottom (${viewportBounds.bottom}), delta=$delta",
            delta in 0f..maxOffsetFromViewportBottomPx
        )
    }

    @Test
    fun focusAnchorsMeasuredPreviousBlockAndHandlesSeek() {
        var posMs by mutableLongStateOf(21_000L)
        compose.setContent {
            LayaTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    LyricsPage(song = testSong, lyrics = syncedLyrics(), currentPositionMs = posMs,
                        onSeekTo = { posMs = it }, onAddLyricsClick = {}, onOffsetChange = {}, onMoreClick = {})
                }
            }
        }
        compose.waitUntil(4_000) { runCatching { assertLineTopNatural(4); true }.getOrDefault(false) }
        compose.onNodeWithTag("lyrics-line-5").assertIsDisplayed()
        compose.runOnIdle { posMs = 25_000L }
        compose.waitUntil(4_000) { runCatching { assertLineTopNatural(5); true }.getOrDefault(false) }
        compose.onNodeWithTag("lyrics-line-6").assertIsDisplayed()
    }

    @Test
    fun threePhaseAnchoringHandlesBeginningMiddleMultilineAndEndingWithoutManualTrigger() {
        var posMs by mutableLongStateOf(1_500L)
        val lyrics = syncedLyrics()

        compose.setContent {
            LayaTheme {
                CompositionLocalProvider(LocalReducedMotion provides false) {
                    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
                        LyricsPage(
                            song = testSong,
                            lyrics = lyrics,
                            currentPositionMs = posMs,
                            onSeekTo = { posMs = it },
                            onAddLyricsClick = {},
                            onOffsetChange = {},
                            progressive = false,
                            onMoreClick = {}
                        )
                    }
                }
            }
        }

        // Beginning: first lyric sits naturally at the top of the viewport (no artificial 50% top padding)
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineTopNatural(0); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()

        // Middle: multiline lyric centers around viewport midpoint
        posMs = 25_000L // Line 6 (multiline middle)
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(6); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()

        // Ending: final lyric settles naturally at the bottom without excess blank space
        posMs = 57_000L
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineBottomNatural(syncedLines.lastIndex); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()
    }

    @Test
    fun manualScrollShowsReturnButtonSuspendsAutoCenterAndResumesAfterTimeoutOrClick() {
        var posMs by mutableLongStateOf(21_000L) // Line 5 (middle)
        val lyrics = syncedLyrics()

        compose.setContent {
            LayaTheme {
                Box(modifier = Modifier.width(360.dp).height(640.dp)) {
                    LyricsPage(
                        song = testSong,
                        lyrics = lyrics,
                        currentPositionMs = posMs,
                        onSeekTo = { posMs = it },
                        onAddLyricsClick = {},
                        onOffsetChange = {},
                        progressive = false,
                            onMoreClick = {}
                    )
                }
            }
        }

        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(5); true }.getOrDefault(false)
        }

        // Manual swipe enters MANUAL_SCROLL and shows Return to Current Line
        compose.onNodeWithTag("lyrics-list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("lyrics-return-button").assertIsDisplayed()

        // Lyric advance during active manual cooldown does not auto-center immediately
        posMs = 25_000L // Line 6
        compose.waitForIdle()
        compose.onNodeWithTag("lyrics-return-button").assertIsDisplayed()

        // Tapping Return to Current Line immediately resumes following playback and centers Line 6
        compose.onNodeWithTag("lyrics-return-button").performClick()
        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(6); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()

        // Manual swipe down again, wait past 3s timeout, then advance lyric to verify auto-resume
        compose.onNodeWithTag("lyrics-list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag("lyrics-return-button").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(LYRICS_MANUAL_SCROLL_TIMEOUT_MS + 350L)
        compose.waitForIdle()
        posMs = 29_000L // Line 7
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(7); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()
    }

    @Test
    fun responsiveContainerResizeMultilingualAndPlainLyricsRemainFunctional() {
        var boxWidth: Dp by mutableStateOf(360.dp)
        var boxHeight: Dp by mutableStateOf(640.dp)
        var posMs by mutableLongStateOf(21_000L) // Middle line (index 5)
        var isSynced by mutableStateOf(true)

        val plainLyrics = Lyrics(
            songKey = "test:plain",
            rawText = "Plain line one\nPlain line two",
            isSynced = false,
            lines = listOf(
                LyricsLine(0L, 1000L, "Plain line one"),
                LyricsLine(1000L, 2000L, "Plain line two")
            )
        )
        val activeSynced = syncedLyrics()

        compose.setContent {
            LayaTheme {
                Box(modifier = Modifier.width(boxWidth).height(boxHeight)) {
                    LyricsPage(
                        song = testSong,
                        lyrics = if (isSynced) activeSynced else plainLyrics,
                        currentPositionMs = posMs,
                        onSeekTo = { posMs = it },
                        onAddLyricsClick = {},
                        onOffsetChange = {},
                        progressive = false,
                            onMoreClick = {}
                    )
                }
            }
        }

        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(5); true }.getOrDefault(false)
        }

        // Simulate landscape / tablet resize
        boxWidth = 820.dp
        boxHeight = 420.dp
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(5); true }.getOrDefault(false)
        }

        // Plain lyrics render normally without Return button or fabricated sync
        isSynced = false
        compose.waitForIdle()
        compose.onNodeWithText("Plain Lyrics").assertIsDisplayed()
        compose.onNodeWithText("Plain line one").assertIsDisplayed()
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()
    }

    @Test
    fun rapidTransitionsAndForwardBackwardSeekAnchorCleanlyWithoutManualMode() {
        var posMs by mutableLongStateOf(1_500L)
        val lyrics = syncedLyrics()

        compose.setContent {
            LayaTheme {
                Box(modifier = Modifier.width(360.dp).height(640.dp)) {
                    LyricsPage(
                        song = testSong,
                        lyrics = lyrics,
                        currentPositionMs = posMs,
                        onSeekTo = { posMs = it },
                        onAddLyricsClick = {},
                        onOffsetChange = {},
                        progressive = false,
                            onMoreClick = {}
                    )
                }
            }
        }

        compose.waitUntil(3_000) {
            runCatching { assertLineTopNatural(0); true }.getOrDefault(false)
        }

        // Rapid transitions to middle
        posMs = 13_000L
        compose.mainClock.advanceTimeByFrame()
        posMs = 21_000L
        compose.mainClock.advanceTimeByFrame()
        posMs = 25_000L
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineCentered(6); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()

        // Large forward seek to end, then backward seek to beginning
        posMs = 57_000L
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineBottomNatural(syncedLines.lastIndex); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()

        posMs = 1_500L
        compose.waitForIdle()
        compose.waitUntil(3_000) {
            runCatching { assertLineTopNatural(0); true }.getOrDefault(false)
        }
        compose.onNodeWithTag("lyrics-return-button").assertDoesNotExist()
    }
}
