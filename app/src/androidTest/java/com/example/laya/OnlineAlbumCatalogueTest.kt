package com.example.laya

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.domain.model.Song
import com.example.laya.ui.insights.AnalyticsExportOptions
import com.example.laya.ui.insights.AnalyticsFormat
import com.example.laya.ui.insights.AnalyticsSection
import com.example.laya.ui.insights.InsightsExports
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineAlbumCatalogueTest {
    @Test
    fun visualAnalyticsIncludesRealLocalCoverImageWithoutExternalReferences() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("analytics-cover", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(35, 60, 90))
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()

            val today = LocalDate.now()
            val cover = Uri.fromFile(file).toString()
            val song = Song(title = "Export fixture", artist = "Test artist", album = "Test album",
                storedKey = "jiosaavn:cover-test", artworkUri = cover, isOnline = true)
            val report = calculateUnifiedInsights(InsightsSourceFilter.ONLINE, emptyList(),
                listOf(OnlineHour(today.toString(), 12, song.stableSongKey, listenedMs = 60_000L, plays = 1)),
                emptyList(), emptyList(), mapOf(song.stableSongKey to song), UnifiedInsightsRange.TODAY,
                today, ZoneId.systemDefault())
            val options = AnalyticsExportOptions(InsightsSourceFilter.ONLINE, today, today,
                sections = setOf(AnalyticsSection.TRACKS), format = AnalyticsFormat.HTML)
            val images = InsightsExports.artwork(context, report, options)
            val embedded = images[cover]
            assertNotNull(embedded)
            assertTrue(embedded!!.startsWith("data:image/png;base64,"))
            val html = InsightsExports.encode(InsightsExports.document(report, options, images), AnalyticsFormat.HTML)
            assertTrue(html.contains(embedded))
            assertFalse(html.contains(cover))
        } finally {
            file.delete()
        }
    }

    @Test
    fun liveAlbumContainsCompleteOrderedProviderTrackList() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val page = repository.searchCatalogue("Minnalae", 1).getOrThrow()
        val album = page.albums.first { it.id == "26737446" }
        val details = repository.albumDetails(album.id, null).getOrThrow()
        assertTrue(details.complete)
        assertEquals(details.album.trackCount, details.songs.size)
        assertTrue(details.songs.size >= 9)
        assertTrue(details.songs.any { it.title.contains("Vaseegara", ignoreCase = true) })
        assertTrue(details.songs.map { it.artist }.distinct().size > 1)
        assertTrue(details.songs.all { it.catalogueAlbumId == album.id })
        assertEquals(details.songs.map { it.stableSongKey }.distinct().size, details.songs.size)
        val seed = details.songs.first().copy(catalogueAlbumId = null)
        assertEquals(details.songs.map { it.stableSongKey },
            repository.albumDetails(null, seed).getOrThrow().songs.map { it.stableSongKey })
    }
}
