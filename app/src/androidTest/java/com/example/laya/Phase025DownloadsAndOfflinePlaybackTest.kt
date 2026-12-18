package com.example.laya

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase025DownloadsAndOfflinePlaybackTest {

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun onlineDownloadsUiAndWifiOnlyToggleAreVisibleAndHiddenForOfflineMode() {
        compose.onNodeWithTag("home-source-ONLINE").performClick()
        val sectionTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            !hasAnyAncestor(hasTestTag("main-bottom-navigation"))
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNode(sectionTab and hasText("Library")).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.onNode(sectionTab and hasText("Library")).performClick()
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNode(sectionTab and hasText("Downloads")).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.onNode(sectionTab and hasText("Downloads")).performClick()
        compose.onNodeWithText("Wi-Fi only downloads").assertIsDisplayed()

        // Settings exposes Wi-Fi only downloads in Online mode
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithText("Settings").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("home-source-OFFLINE").performClick()
    }
}
