package com.example.laya

import com.example.laya.domain.model.LyricsLine
import com.example.laya.ui.lyrics.computeClampedCenterScrollDelta
import com.example.laya.ui.lyrics.findActiveLyricIndex
import com.example.laya.ui.lyrics.lyricLineTargetAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsPageLogicTest {

    private val sampleLines = listOf(
        LyricsLine(startMs = 2_000L, endMs = 5_000L, text = "First line"),
        LyricsLine(startMs = 5_000L, endMs = 9_000L, text = "Second line"),
        LyricsLine(startMs = 9_000L, endMs = 13_000L, text = "Third line"),
        LyricsLine(startMs = 13_000L, endMs = 17_000L, text = "Fourth line")
    )

    @Test
    fun findActiveLyricIndexHandlesBoundaryAndRapidTransitions() {
        assertEquals(-1, findActiveLyricIndex(emptyList(), 5_000L))
        assertEquals(-1, findActiveLyricIndex(sampleLines, 0L))
        assertEquals(-1, findActiveLyricIndex(sampleLines, 1_999L))
        assertEquals(0, findActiveLyricIndex(sampleLines, 2_000L))
        assertEquals(0, findActiveLyricIndex(sampleLines, 4_999L))
        assertEquals(1, findActiveLyricIndex(sampleLines, 5_000L))
        assertEquals(2, findActiveLyricIndex(sampleLines, 11_500L))
        assertEquals(3, findActiveLyricIndex(sampleLines, 25_000L))
    }

    @Test
    fun findActiveLyricIndexResolvesDuplicateTimestampsToLatestLine() {
        val duplicateLines = listOf(
            LyricsLine(startMs = 4_000L, endMs = 4_000L, text = "Cue A"),
            LyricsLine(startMs = 4_000L, endMs = 8_000L, text = "Cue B"),
            LyricsLine(startMs = 8_000L, endMs = 12_000L, text = "Cue C")
        )
        assertEquals(1, findActiveLyricIndex(duplicateLines, 4_000L))
        assertEquals(2, findActiveLyricIndex(duplicateLines, 8_000L))
    }

    @Test
    fun threePhaseAnchoringClampsBeginningMiddleAndEndingCorrectly() {
        // Viewport = 1000px with 16px natural top/bottom content padding:
        // viewportStartOffset = -16, viewportEndOffset = 984, viewportCenter = 484.
        // Beginning: first lyric at scroll 0 has midpoint 40 < 484 -> clamped to 0f (no scroll).
        val beginningDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = -16,
            viewportEndOffset = 984,
            afterContentPadding = 16,
            totalItemsCount = 20,
            firstVisibleIndex = 0,
            firstVisibleScrollOffset = 0,
            lastVisibleIndex = 8,
            lastVisibleEndOffset = 1040,
            itemOffset = 0,
            itemSize = 80
        )
        assertEquals(0f, beginningDelta, 0.01f)

        // Middle: multiline lyric (size 240) at offset 500 has midpoint 620 > 484 -> scroll +136f.
        val middleDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = -16,
            viewportEndOffset = 984,
            afterContentPadding = 16,
            totalItemsCount = 20,
            firstVisibleIndex = 3,
            firstVisibleScrollOffset = 20,
            lastVisibleIndex = 12,
            lastVisibleEndOffset = 1300,
            itemOffset = 500,
            itemSize = 240
        )
        assertEquals(136f, middleDelta, 0.01f)

        // Ending: last item bottom is at 1008; maxContentBottom = 984 - 16 = 968 -> maxForward = 40f.
        // Even though active item midpoint is 900 (+416f from center), scroll clamps to +40f.
        val endingDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = -16,
            viewportEndOffset = 984,
            afterContentPadding = 16,
            totalItemsCount = 20,
            firstVisibleIndex = 11,
            firstVisibleScrollOffset = 15,
            lastVisibleIndex = 19,
            lastVisibleEndOffset = 1008,
            itemOffset = 850,
            itemSize = 100
        )
        assertEquals(40f, endingDelta, 0.01f)

        // Short list fitting within viewport: zero scroll in both directions.
        val shortListDelta = computeClampedCenterScrollDelta(
            viewportStartOffset = -16,
            viewportEndOffset = 984,
            afterContentPadding = 16,
            totalItemsCount = 3,
            firstVisibleIndex = 0,
            firstVisibleScrollOffset = 0,
            lastVisibleIndex = 2,
            lastVisibleEndOffset = 320,
            itemOffset = 220,
            itemSize = 100
        )
        assertEquals(0f, shortListDelta, 0.01f)
    }

    @Test
    fun lyricLineTargetAlphaProgressivelyFadesSurroundingLinesAndPreservesPlain() {
        assertEquals(0.90f, lyricLineTargetAlpha(isSynced = false, index = 0, activeLineIndex = -1), 0.001f)
        assertEquals(1.0f, lyricLineTargetAlpha(isSynced = true, index = 3, activeLineIndex = 3), 0.001f)

        val dist1Next = lyricLineTargetAlpha(isSynced = true, index = 4, activeLineIndex = 3)
        val dist2Next = lyricLineTargetAlpha(isSynced = true, index = 5, activeLineIndex = 3)
        val dist3Next = lyricLineTargetAlpha(isSynced = true, index = 6, activeLineIndex = 3)
        val dist4Next = lyricLineTargetAlpha(isSynced = true, index = 7, activeLineIndex = 3)

        assertTrue(dist1Next < 1.0f)
        assertTrue(dist2Next < dist1Next)
        assertTrue(dist3Next < dist2Next)
        assertTrue(dist4Next < dist3Next)
    }
}
