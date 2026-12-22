package com.example.laya

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class HarmonyNavigationUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnyAncestor(hasTestTag("main-bottom-navigation"))

    @Test
    fun browsingSourceAndLibraryFilterSurviveActivityRecreation() {
        val onlineHome = compose.onNodeWithTag("home-source-ONLINE")
        onlineHome.performClick()
        onlineHome.assertIsSelected()

        compose.onNode(tab and hasText("Library")).performClick()
        compose.onNodeWithTag("library-source-ONLINE").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNode(tab and hasText("Library")).assertIsSelected()
        compose.onNodeWithText("Manage online playlists and imports").assertIsDisplayed()

        pressBack()
        onlineHome.assertIsSelected()
        compose.onNodeWithTag("home-source-OFFLINE").performClick()
        compose.onNodeWithTag("home-source-OFFLINE").assertIsSelected()
    }

    @Test
    fun unifiedSearchOpensACreditedArtistAndKeepsRecentQueries() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        compose.onNode(tab and hasText("Search")).performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performTextReplacement("Arijit Singh")
        input.performTextReplacement("Bombay Jayashri")
        compose.onNodeWithText("Artists").performClick()
        val artist = hasText("Bombay Jayashri • Online artist")
        compose.waitUntil(35_000) { compose.onAllNodes(artist).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(artist).performClick()
        compose.onNodeWithText("Bombay Jayashri").assertIsDisplayed()
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithText("Shuffle").assertIsDisplayed()
        compose.onNodeWithText("Back to search").performClick()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Recent Searches").assertIsDisplayed()
        compose.onNodeWithText("Bombay Jayashri").assertIsDisplayed()
    }

    @Test
    fun fourTabsExposeLibraryFiltersAndRealSoundStudio() {
        compose.onAllNodes(tab).assertCountEquals(4)
        compose.onNode(tab and hasText("Library")).performClick()
        compose.onNodeWithTag("library-source-ONLINE").performClick()
        compose.onNodeWithText("Folders").assertDoesNotExist()
        compose.onNodeWithText("Manage online playlists and imports").assertIsDisplayed()
        capture("online-library")
        compose.onNodeWithTag("library-source-OFFLINE").performClick()
        compose.onNodeWithText("Manage online playlists and imports").assertDoesNotExist()

        compose.onNode(tab and hasText("Home")).performClick()
        compose.onNodeWithTag("home-source-OFFLINE").performClick()
        capture("offline-home")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Audio & Playback").performClick()
        compose.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText("Sound Studio"))
        compose.onNodeWithText("Sound Studio").performClick()
        compose.onNodeWithText("Audio effects").assertIsDisplayed()
    }

    @Test
    fun onlineSectionsReturnToForYouTwentyCyclesWithoutCrash() {
        val onlineHome = compose.onNodeWithTag("home-source-ONLINE")
        onlineHome.performClick()
        onlineHome.assertIsSelected()

        val onlineSectionTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            hasAnyAncestor(hasTestTag("main-bottom-navigation")).not()
        val destinations = listOf("Search", "Library", "Playlists")
        repeat(20) { cycle ->
            val target = destinations[cycle % destinations.size]
            compose.onNode(onlineSectionTab and hasText(target)).performClick()
            compose.waitForIdle()
            if (target == "Playlists") {
                compose.onNodeWithText("Import from Spotify").assertIsDisplayed()
            }
            compose.onNode(onlineSectionTab and hasText("For you")).performClick()
            compose.waitForIdle()
            compose.onNode(onlineSectionTab and hasText("For you")).assertIsSelected()
            compose.onNodeWithText("Favourites").assertIsDisplayed()
        }

        // Verify Offline <-> Online mode switch back to For you remains healthy
        compose.onNodeWithTag("home-source-OFFLINE").performClick()
        compose.waitForIdle()
        onlineHome.performClick()
        compose.waitForIdle()
        compose.onNode(onlineSectionTab and hasText("For you")).assertIsSelected()
    }

    @Test
    fun rootTabsResetNestedHomeAndPreserveSearchQuery() {
        val home = compose.onNode(tab and hasText("Home"))
        val search = compose.onNode(tab and hasText("Search"))
        home.performClick()
        val offline = compose.onNodeWithTag("home-source-OFFLINE")
        val online = compose.onNodeWithTag("home-source-ONLINE")
        val wasOnline = online.fetchSemanticsNode().config[SemanticsProperties.Selected]
        try {
            online.performClick()
            val section = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
                hasAnyAncestor(hasTestTag("main-bottom-navigation")).not()
            compose.onNode(section and hasText("Playlists")).performClick()
            home.performClick()
            compose.onNode(section and hasText("For you")).assertIsSelected()
            online.assertIsSelected()
            search.performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("Laya verification")
            home.performClick()
            search.performClick()
            compose.onNode(hasSetTextAction()).assertTextContains("Laya verification")
            search.performClick()
            compose.onNode(hasSetTextAction()).assertTextContains("Laya verification")
        } finally {
            home.performClick()
            if (wasOnline) online.performClick() else offline.performClick()
        }
    }

    private fun capture(name: String) {
        val directory = File(compose.activity.cacheDir, "harmony-verification").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { output ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }
}
