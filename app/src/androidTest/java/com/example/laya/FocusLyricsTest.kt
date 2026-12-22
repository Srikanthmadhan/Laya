package com.example.laya

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.ui.lyrics.FocusLyricLine
import com.example.laya.ui.lyrics.lyricDepth
import com.example.laya.ui.settings.LyricsAppearanceScreen
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FocusLyricsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun activeLineIsWhiteAndUpcomingIsBrighterThanPrevious() {
        val index = mutableStateOf(0)
        compose.setContent {
            Box(Modifier.width(240.dp).background(Color.Black).testTag("focus-pixels")) {
                FocusLyricLine(
                    text = "Current lyric",
                    size = 24,
                    depth = lyricDepth(true, index.value, 0),
                    active = index.value == 0,
                    enlarge = false,
                    blurEnabled = true,
                    reducedMotion = false
                )
            }
        }

        fun brightestPixel(): Float {
            val pixels = compose.onNodeWithTag("focus-pixels").captureToImage().toPixelMap()
            var brightest = 0f
            for (x in 0 until pixels.width) {
                for (y in 0 until pixels.height) {
                    brightest = maxOf(brightest, pixels[x, y].red)
                }
            }
            return brightest
        }
        val active = brightestPixel()
        compose.runOnIdle { index.value = 1 }
        val next = brightestPixel()
        compose.runOnIdle { index.value = -1 }
        val previous = brightestPixel()
        compose.runOnIdle { index.value = 0 }
        val restored = brightestPixel()
        assertTrue(active > .95f)
        assertTrue("Upcoming must remain brighter than previous: $next / $previous", next > previous)
        assertTrue(previous < .40f)
        assertEquals(active, restored, .02f)
    }

    @Test
    fun dedicatedAppearanceScreenSwitchesModeAndResetsFocus() {
        val preferences = mutableStateOf(AppPreferences())
        compose.setContent {
            LyricsAppearanceScreen(
                preferences = preferences.value,
                onModeChange = { preferences.value = preferences.value.copy(progressiveLyrics = it) },
                onBlurChange = { preferences.value = preferences.value.copy(depthBlur = it) },
                onScaleChange = { preferences.value = preferences.value.copy(activeScaling = it) },
                onSizeChange = { preferences.value = preferences.value.copy(lyricSize = it) },
                onOpacityChange = { _, _ -> },
                onPositionBlurChange = { _, _ -> },
                onResetFocus = {},
                onBack = {}
            )
        }
        compose.onNodeWithTag("lyrics-mode-focus").assertIsSelected()
        compose.onNodeWithTag("lyrics-mode-classic").performClick()
        compose.onNodeWithTag("lyrics-mode-classic").assertIsSelected()
        compose.onNodeWithText("Reset lyrics appearance").performScrollTo().performClick()
        compose.onNodeWithTag("lyrics-mode-focus").assertIsSelected()
        compose.runOnIdle {
            assertTrue(preferences.value.depthBlur)
            assertTrue(preferences.value.activeScaling)
            assertEquals(24, preferences.value.lyricSize)
        }
    }
}
