package com.example.laya

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import com.example.laya.ui.player.PlayerColors
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.ui.lyrics.LyricsParser
import com.example.laya.ui.lyrics.computeClampedCenterScrollDelta
import com.example.laya.playback.player.findActiveLyricIndex
import com.example.laya.ui.lyrics.lyricLineTargetAlpha
import com.example.laya.ui.player.buildArtworkSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizationRegressionTest {

    @Test
    fun artworkSurfaceCapsLuminanceForBrightInputColors() {
        val pureWhite = listOf(Color.White, Color.Yellow, Color.Cyan)
        val surface = buildArtworkSurface(pureWhite, sourceKey = "bright-cover")
        assertTrue("Expected dark readable field luminance, got ${surface.field.luminance()}", surface.field.luminance() <= 0.055f)
        assertTrue("Expected dark readable secondary luminance, got ${surface.secondary.luminance()}", surface.secondary.luminance() <= 0.055f)
        assertEquals("bright-cover", surface.sourceKey)
    }

    @Test
    fun artworkSurfaceHandlesEmptyAndSingleToneGracefully() {
        val fallback = buildArtworkSurface(emptyList(), sourceKey = null)
        assertTrue(fallback.field.luminance() <= 0.055f)
        assertTrue(fallback.secondary.luminance() <= 0.055f)

        val single = buildArtworkSurface(listOf(Color(0xFF4488CC)), sourceKey = "single")
        assertTrue(single.field.luminance() <= 0.055f)
        assertTrue(single.secondary.luminance() <= 0.055f)
        assertTrue("Single tone should derive distinct depth shades", single.field != single.secondary)
    }

    @Test
    fun playerForegroundContrastOnBrightDarkAndSaturatedArtwork() {
        val inputs = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue,
            Color.Yellow, Color.Cyan, Color.Magenta, Color(0xFF888888))
        for (color in inputs) {
            val surface = buildArtworkSurface(listOf(color), "fixture")
            for (background in listOf(surface.field, surface.secondary, Color.Black, PlayerColors.surface)) {
                val primary = (PlayerColors.primary.compositeOver(background).luminance() + .05f) / (background.luminance() + .05f)
                val secondary = (PlayerColors.secondary.compositeOver(background).luminance() + .05f) / (background.luminance() + .05f)
                val icon = (PlayerColors.inactive.compositeOver(background).luminance() + .05f) / (background.luminance() + .05f)
                assertTrue("Primary contrast $primary for $color", primary >= 4.5f)
                assertTrue("Secondary contrast $secondary for $color", secondary >= 4.5f)
                assertTrue("Inactive icon contrast $icon for $color", icon >= 3f)
            }
        }
    }

    @Test
    fun preferenceValidationBoundsAreConsistent() {
        assertEquals(setOf("Artwork Gradient", "Solid Artwork Color", "AMOLED Black"), PreferenceManager.VALID_BACKGROUND_STYLES)
        assertEquals("Artwork Gradient", PreferenceManager.normalizeBackgroundStyle("Dynamic Gradient"))
        assertEquals("Artwork Gradient", PreferenceManager.normalizeBackgroundStyle("Static Gradient"))
        assertTrue("Solid Artwork Color" in PreferenceManager.VALID_BACKGROUND_STYLES)
        assertTrue("AMOLED Black" in PreferenceManager.VALID_BACKGROUND_STYLES)

        assertTrue("Minimal" in PreferenceManager.VALID_PROGRESS_STYLES)
        assertTrue("Capsule" in PreferenceManager.VALID_PROGRESS_STYLES)
        assertTrue("Classic" in PreferenceManager.VALID_PROGRESS_STYLES)
        assertTrue("Wave" in PreferenceManager.VALID_PROGRESS_STYLES)
        assertTrue("Segmented" in PreferenceManager.VALID_PROGRESS_STYLES)

    }

    @Test
    fun previousLyricsHaveLessOpacityThanUpcomingLyrics() {
        val activeIndex = 5
        val before = lyricLineTargetAlpha(isSynced = true, index = 2, activeLineIndex = activeIndex)
        val after = lyricLineTargetAlpha(isSynced = true, index = 8, activeLineIndex = activeIndex)
        val active = lyricLineTargetAlpha(isSynced = true, index = activeIndex, activeLineIndex = activeIndex)
        assertEquals(0.20f, before, 0f)
        assertEquals(0.40f, after, 0f)
        assertEquals(1.0f, active, 0f)
    }

    @Test
    fun lyricsParserHandlesMalformedTimestampsAndEmptyInputSafely() {
        val empty = LyricsParser.parse("k", "", isLrcFile = true)
        assertTrue(empty.lines.isEmpty())
        assertEquals(false, empty.isSynced)

        val malformed = LyricsParser.parse("k", "[bad:time]Not valid\n[99:99.99]Valid far line\nJust text", isLrcFile = true)
        assertEquals(1, malformed.lines.size)
        assertEquals("Valid far line", malformed.lines.single().text)
    }

    @Test
    fun anchoringClampsBackwardSeekAtBeginning() {
        val delta = computeClampedCenterScrollDelta(
            viewportStartOffset = 0,
            viewportEndOffset = 1000,
            afterContentPadding = 16,
            totalItemsCount = 30,
            firstVisibleIndex = 0,
            firstVisibleScrollOffset = 40,
            lastVisibleIndex = 9,
            lastVisibleEndOffset = 1100,
            itemOffset = 0,
            itemSize = 80
        )
        // Ideal center is 360, item center is 40 -> desired delta -320, clamped to -40 (scrollOffset 0)
        assertEquals(-40f, delta, 0.01f)
    }

    @Test
    fun activeLyricLookupHandlesBackwardSeek() {
        val lrc = "[00:02.00]A\n[00:05.00]B\n[00:10.00]C"
        val parsed = LyricsParser.parse("song", lrc, isLrcFile = true)
        assertEquals(2, findActiveLyricIndex(parsed.lines, 12_000L))
        assertEquals(0, findActiveLyricIndex(parsed.lines, 2_500L))
        assertEquals(-1, findActiveLyricIndex(parsed.lines, 1_000L))
    }
}
