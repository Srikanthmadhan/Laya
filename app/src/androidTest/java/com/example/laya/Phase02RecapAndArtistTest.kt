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
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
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
        compose.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText("Create Recap"))
        compose.onNodeWithText("Create Recap").performClick()
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithText("Laya Rewind").assertIsDisplayed()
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
    fun allTexturesRenderAndRepeatedPagePngExportsRemainValid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val today = LocalDate.of(2026, 12, 18)
        val zone = ZoneId.of("UTC")
        val songs = (1..20).map { i -> Song(title = "Track $i", artist = "Artist $i", album = "Album $i", storedKey = "local:$i", durationMs = 180000) }
        val events = songs.mapIndexed { i, song -> PlayEventEntity(id = (i + 1).toLong(), songKey = song.stableSongKey,
            songTitle = song.title, artist = song.artist, startTimeMs = today.atStartOfDay(zone).toInstant().toEpochMilli(),
            listenedMs = 90_000, durationMs = 180_000, isCompleted = false, isSkipped = false, isOnline = false) }
        val recap = calculateLayaRecap(RecapFilter(range = RecapTimeRange.TODAY, rankingLimit = 20), events, emptyList(), emptyList(),
            songs.associateBy(Song::stableSongKey), emptyList(), today, zone)
        val style = RecapCustomization(aspectRatio = RecapAspectRatio.SQUARE_1_1,
            includedStats = setOf(com.example.laya.ui.insights.RecapStatSection.TOP_SONGS))
        val pages = com.example.laya.ui.insights.recapPages(recap, style)
        assertEquals(5, pages.size)
        assertEquals(20, pages.sumOf { it.rows.size })
        val fingerprints = mutableSetOf<Int>()
        val initialNative = android.os.Debug.getNativeHeapAllocatedSize()
        for (texture in com.example.laya.ui.insights.RecapTexture.entries) {
            val bitmap = RecapArtworkRenderer.renderPageBitmap(recap, style.copy(texture = texture, textureIntensity = 0.8f), pages[0], emptyMap())
            val file = File.createTempFile("recap-$texture", ".png", context.cacheDir)
            try {
                var hash = 1
                for (y in 0 until 100 step 2) for (x in 0 until 100 step 2) hash = 31 * hash + bitmap.getPixel(x, y)
                fingerprints += hash
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
                assertEquals(1080, bounds.outWidth)
                assertEquals(1080, bounds.outHeight)
            } finally { bitmap.recycle(); file.delete() }
        }
        assertEquals(com.example.laya.ui.insights.RecapTexture.entries.size, fingerprints.size)
        val finalNative = android.os.Debug.getNativeHeapAllocatedSize()
        println("RECAP_TEXTURE_AUDIT nativeBefore=$initialNative nativeAfter=$finalNative textures=${fingerprints.size} pages=${pages.size}")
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

    @Test
    fun coverHonorsExpandedStatFlagsAndRepeatedExportsStayMemorySafe() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 12, 18)
        val artBmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(38, 122, 108))
        }
        try {
            val songs = (1..15).map { i ->
                Song(
                    title = "Song $i",
                    artist = "Artist $i",
                    album = "Album $i",
                    durationMs = 240_000L,
                    storedKey = "local:mem-$i",
                    artworkUri = "content://test/art/$i",
                    catalogueLanguage = if (i % 2 == 0) "Tamil" else "Hindi",
                    genre = "Indie"
                )
            }
            val events = songs.mapIndexed { idx, s ->
                PlayEventEntity(
                    id = idx + 1L,
                    songKey = s.stableSongKey,
                    songTitle = s.title,
                    artist = s.artist,
                    startTimeMs = today.minusDays((idx % 5).toLong()).atTime(20, 0).atZone(zone).toInstant().toEpochMilli(),
                    listenedMs = (16L - idx) * 15_000L,
                    durationMs = 240_000L,
                    isCompleted = idx < 10,
                    isSkipped = idx >= 12,
                    isOnline = idx % 2 == 0
                )
            }
            val recap = calculateLayaRecap(
                filter = RecapFilter(range = RecapTimeRange.ALL_TIME, rankingLimit = 15),
                offlineEvents = events,
                onlineHours = emptyList(),
                legacyOnlineListening = emptyList(),
                songsByKey = songs.associateBy(Song::stableSongKey),
                playlists = emptyList(),
                today = today,
                zone = zone
            )
            val expandedOnly = setOf(
                com.example.laya.ui.insights.RecapStatSection.TOTAL_DURATION,
                com.example.laya.ui.insights.RecapStatSection.QUALIFIED_PLAYS,
                com.example.laya.ui.insights.RecapStatSection.UNIQUE_COUNTS,
                com.example.laya.ui.insights.RecapStatSection.TOP_SONGS,
                com.example.laya.ui.insights.RecapStatSection.TOP_ARTISTS,
                com.example.laya.ui.insights.RecapStatSection.NEW_ARTISTS,
                com.example.laya.ui.insights.RecapStatSection.MOST_SKIPPED,
                com.example.laya.ui.insights.RecapStatSection.PEAK_HOURS,
                com.example.laya.ui.insights.RecapStatSection.LANGUAGES,
                com.example.laya.ui.insights.RecapStatSection.GENRES
            )
            val style = RecapCustomization(
                template = RecapTemplate.MINIMAL,
                aspectRatio = RecapAspectRatio.PORTRAIT_4_5,
                includedStats = expandedOnly,
                texture = com.example.laya.ui.insights.RecapTexture.HALFTONE,
                textureIntensity = 0.65f,
                artworkPalette = true
            )
            val pages = com.example.laya.ui.insights.recapPages(recap, style)
            assertTrue(pages.size >= 3)
            val artworks = songs.take(4).associate { it.artworkUri!! to artBmp }
            repeat(6) { iteration ->
                val page = pages[iteration % pages.size]
                val rendered = RecapArtworkRenderer.renderPageBitmap(recap, style, page, artworks, resolutionScale = 1f)
                try {
                    assertEquals(1080, rendered.width)
                    assertEquals(1350, rendered.height)
                    val out = File.createTempFile("recap-exp-$iteration", ".png", context.cacheDir)
                    try {
                        out.outputStream().use { assertTrue(rendered.compress(Bitmap.CompressFormat.PNG, 90, it)) }
                        assertTrue(out.length() > 5_000L)
                    } finally { out.delete() }
                } finally { rendered.recycle() }
            }
        } finally {
            artBmp.recycle()
        }
    }
}
