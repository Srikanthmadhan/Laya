package com.example.laya

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.remote.LayaAlbum
import com.example.laya.data.remote.LayaAlbumDetails
import com.example.laya.data.repository.InsightsSelection
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.domain.model.Song
import com.example.laya.ui.insights.AnalyticsExportOptions
import com.example.laya.ui.insights.AnalyticsFormat
import com.example.laya.ui.insights.AnalyticsSection
import com.example.laya.ui.insights.InsightsExports
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.online.catalogueCollections
import com.example.laya.ui.online.knownCollections
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AlbumAndAnalyticsExportTest {
    private val today = LocalDate.of(2026, 12, 18)

    private fun song(key: String, artist: String, albumId: String, title: String = key) =
        Song(title = title, artist = artist, album = "Film", isOnline = true,
            storedKey = "jiosaavn:$key", catalogueAlbumId = albumId,
            artworkUri = "https://example.com/art/$albumId.png")

    @Test
    fun albumIdentityCollectsDifferentSingersAndKeepsEditionsSeparate() {
        val first = song("first", "Singer A", "10")
        val second = song("second", "Singer B", "10")
        val alternate = song("alternate", "Singer A", "20")
        val known = knownCollections(OnlineLibrary(), listOf(first, second, alternate), CollectionKind.ALBUM)
        assertEquals(2, known.size)
        assertEquals(listOf(first, second), known.single { it.albumId == "10" }.songs)
        val provider = LayaAlbum("10", "Film", "Composer", null, 3)
        val directOnly = LayaAlbum("30", "Other", "Composer", null, null)
        val results = catalogueCollections(known, listOf(provider, directOnly))
        assertEquals(3, results.size)
        assertEquals("Composer", results.single { it.albumId == "10" }.subtitle)
        assertTrue(results.single { it.albumId == "30" }.songs.isEmpty())
        assertFalse(LayaAlbumDetails(provider, listOf(first, second)).complete)
        assertTrue(LayaAlbumDetails(provider, listOf(first, second, song("third", "Singer C", "10"))).complete)
    }

    @Test
    fun customAnalyticsFiltersBeforeAggregatingAndEmbedsArtInVisualExport() {
        val selected = song("first", "Singer A", "10", "<First>").copy(genre = "Melody")
        val other = song("other", "Singer B", "20")
        val rows = listOf(
            OnlineHour(today.toString(), 12, selected.stableSongKey, listenedMs = 90_000, plays = 1),
            OnlineHour(today.minusDays(1).toString(), 12, selected.stableSongKey, listenedMs = 40_000, plays = 1),
            OnlineHour(today.toString(), 12, other.stableSongKey, listenedMs = 70_000, plays = 1)
        )
        val selection = InsightsSelection(artist = "Singer A", genre = "Melody")
        val report = calculateUnifiedInsights(InsightsSourceFilter.ONLINE, emptyList(), rows, emptyList(), emptyList(),
            listOf(selected, other).associateBy(Song::stableSongKey), UnifiedInsightsRange.ALL_TIME,
            today, ZoneId.of("UTC"), customStartDay = today, selection = selection, rankLimit = Int.MAX_VALUE)
        assertEquals(90_000L, report.totalListeningMs)
        assertEquals(1, report.uniqueTracks)
        val opts = AnalyticsExportOptions(InsightsSourceFilter.ONLINE, today, today, selection,
            setOf(AnalyticsSection.TRACKS, AnalyticsSection.ARTISTS), AnalyticsFormat.HTML)
        val artwork = "data:image/png;base64,QUJD"
        val document = InsightsExports.document(report, opts, mapOf(selected.artworkUri!! to artwork))
        assertEquals(setOf("Songs", "Artists"), document.rows.map { it.section }.toSet())
        val html = InsightsExports.encode(document, AnalyticsFormat.HTML)
        assertTrue(html.contains("&lt;First&gt;"))
        assertTrue(html.contains(artwork))
        assertFalse(html.contains("https://example.com"))
        val json = InsightsExports.encode(document, AnalyticsFormat.JSON)
        assertTrue(json.contains("Singer A"))
        val csv = InsightsExports.encode(document, AnalyticsFormat.CSV)
        assertTrue(csv.contains("90000"))
    }
}
