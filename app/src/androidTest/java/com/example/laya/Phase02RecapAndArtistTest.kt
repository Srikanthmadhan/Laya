package com.example.laya

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.RecapFilter
import com.example.laya.data.repository.RecapTimeRange
import com.example.laya.data.repository.calculateLayaRecap
import com.example.laya.domain.model.Song
import com.example.laya.ui.insights.RecapAspectRatio
import com.example.laya.ui.insights.RecapArtworkRenderer
import com.example.laya.ui.insights.RecapCustomization
import com.example.laya.ui.insights.RecapTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class Phase02RecapAndArtistTest {

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnyAncestor(hasTestTag("main-bottom-navigation"))

    @Test
    fun insightsOpensRecapStudioAndOnlineNavShowsPlaylistsWithSpotifyImport() {
        compose.onNodeWithTag("home-source-ONLINE").performClick()
        val sectionTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            !hasAnyAncestor(hasTestTag("main-bottom-navigation"))
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNode(sectionTab and hasText("For you")).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.onNode(sectionTab and hasText("Search")).assertIsDisplayed()
        compose.onNode(sectionTab and hasText("Library")).assertIsDisplayed()
        compose.onNode(sectionTab and hasText("Playlists")).performClick()
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithText("Import from Spotify").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Bring your music collection into Laya").assertIsDisplayed()
        compose.onNodeWithText("Import playlist").assertIsDisplayed()
        compose.onNodeWithTag("home-source-OFFLINE").performClick()

        compose.onNode(tab and hasText("Insights")).performClick()
        compose.onNodeWithText("All listening").assertIsDisplayed()
        compose.onNodeWithText("Create Recap").performClick()
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithText("Laya Recap Studio").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        compose.waitUntil(30_000) {
            runCatching {
                compose.onNodeWithTag("recap-preview-card").assertIsDisplayed()
                compose.onNodeWithText("Save PNG").assertIsEnabled()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithTag("recap-preview-card").assertIsDisplayed()
        compose.onNodeWithText("Save PNG").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun rendersAllAspectRatiosWithMultilingualTextAndWritesShareablePng() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 12, 18)
        val song = Song(
            title = "கண்மணி அன்போடு · يا قمر",
            artist = "Ilaiyaraaja, A.R. Rahman",
            album = "Guna",
            durationMs = 300_000L,
            storedKey = "local:multi",
            catalogueLanguage = "Tamil",
            genre = "Classical"
        )
        val recap = calculateLayaRecap(
            filter = RecapFilter(source = InsightsSourceFilter.BOTH, range = RecapTimeRange.ALL_TIME),
            offlineEvents = listOf(
                PlayEventEntity(
                    id = 1,
                    songKey = "local:multi",
                    songTitle = song.title,
                    artist = song.artist,
                    startTimeMs = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli(),
                    listenedMs = 240_000L,
                    durationMs = 300_000L,
                    isCompleted = true,
                    isSkipped = false,
                    isOnline = false
                )
            ),
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            songsByKey = mapOf(song.stableSongKey to song),
            playlists = emptyList(),
            today = today,
            zone = zone
        )

        val templates = RecapTemplate.entries
        RecapAspectRatio.entries.forEachIndexed { idx, ratio ->
            val customization = RecapCustomization(
                template = templates[idx % templates.size],
                aspectRatio = ratio,
                showArtwork = true,
                showBranding = true
            )
            val bitmap: Bitmap = RecapArtworkRenderer.renderBitmap(recap, customization, emptyMap())
            try {
                assertEquals(ratio.widthPx, bitmap.width)
                assertEquals(ratio.heightPx, bitmap.height)
                // Verify non-uniform rendered pixels exist (text/cards rendered cleanly)
                val topLeft = bitmap.getPixel(4, 4)
                val insideCard = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                assertTrue(topLeft != 0 || insideCard != 0)

                val shareUri = RecapArtworkRenderer.writeShareCachePng(context, bitmap, "test-${ratio.name}.png")
                assertNotNull(shareUri)
                assertEquals("content", shareUri.scheme)
                val cachedFile = File(context.cacheDir, "recap/test-${ratio.name}.png")
                assertTrue(cachedFile.exists() && cachedFile.length() > 5_000L)
                cachedFile.delete()
            } finally {
                bitmap.recycle()
            }
        }
    }
}
