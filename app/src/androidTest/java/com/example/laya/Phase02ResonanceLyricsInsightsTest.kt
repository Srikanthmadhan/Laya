package com.example.laya

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.domain.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase02ResonanceLyricsInsightsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnyAncestor(hasTestTag("main-bottom-navigation"))

    @Test
    fun insightsThreeWayFilterAndSettingsResonanceControlsWork() {
        compose.onNode(tab and hasText("Insights")).performClick()
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("insights-source-BOTH").assertIsDisplayed(); true }.getOrDefault(false) }
        compose.onNodeWithTag("insights-source-OFFLINE").assertIsDisplayed()
        compose.onNodeWithTag("insights-source-ONLINE").assertIsDisplayed()
        compose.onNodeWithTag("insights-source-BOTH").performClick()
        compose.onNodeWithText("Unified Insights").assertIsDisplayed()
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNodeWithText("Export").assertIsEnabled()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Export").performClick()
        compose.onNodeWithText("Export listening analytics").assertIsDisplayed()
        compose.onNodeWithText("Date range (inclusive)").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNode(tab and hasText("Home")).performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText("Resonance"))
        compose.onNodeWithText("Resonance").performClick()
        compose.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        ).performScrollToNode(hasText("Reset personalization"))
        compose.onNodeWithText("Resonance Recommendations").assertIsDisplayed()
        compose.onNodeWithText("Personalized Recommendations").assertIsDisplayed()
        compose.onNodeWithText("Reset personalization").assertIsDisplayed()
    }

    @Test
    fun liveLrcLibFetchesAndCachesForOnlineTrackWithoutExposingUpload() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val onlineSong = Song(
            title = "Vaseegara",
            artist = "Bombay Jayashri",
            album = "Minnale",
            durationMs = 299_000L,
            contentUri = "laya-online://jiosaavn/test_vaseegara",
            isOnline = true,
            storedKey = "jiosaavn:test_vaseegara"
        )
        val status = compose.activity.lyricsRepository.ensureLyrics(onlineSong, forceRefresh = true)
        val cached = compose.activity.lyricsRepository.getLyrics(onlineSong.stableSongKey)
        assertTrue("Expected LRCLIB lyrics to resolve or cache cleanly ($status)", cached != null && cached.lines.isNotEmpty())
        assertTrue(cached!!.source == "LRCLIB")
    }
}
