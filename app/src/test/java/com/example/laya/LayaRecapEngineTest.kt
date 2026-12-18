package com.example.laya

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.OnlineListening
import com.example.laya.data.repository.RecapFilter
import com.example.laya.data.repository.RecapPlaylistScope
import com.example.laya.data.repository.RecapTimeRange
import com.example.laya.data.repository.calculateLayaRecap
import com.example.laya.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LayaRecapEngineTest {

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val today: LocalDate = LocalDate.of(2026, 12, 18)

    private fun msOn(day: LocalDate, hour: Int): Long =
        day.atTime(hour, 15).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun preventsDoubleCountingAndUsesTelemetryNotTrackDuration() {
        val song = Song(
            title = "Munbe Vaa",
            artist = "Shreya Ghoshal",
            album = "Sillunu Oru Kaadhal",
            durationMs = 360_000L, // Should never be used directly
            isOnline = true,
            storedKey = "jiosaavn:101",
            genre = "Film",
            catalogueLanguage = "tamil"
        )
        val overlapDay = today.minusDays(2)
        val onlineHours = listOf(
            OnlineHour(day = overlapDay.toString(), hour = 19, trackKey = "jiosaavn:101", listenedMs = 95_000L, plays = 1, completions = 0, skips = 0)
        )
        // Duplicate legacy record & overlapping PlayEvent on same day + track
        val legacy = listOf(
            OnlineListening(key = "jiosaavn:101", day = overlapDay.toString(), listenedMs = 95_000L, plays = 1)
        )
        val events = listOf(
            PlayEventEntity(id = 1, songKey = "jiosaavn:101", songTitle = "Munbe Vaa", artist = "Shreya Ghoshal", startTimeMs = msOn(overlapDay, 19), listenedMs = 95_000L, durationMs = 360_000L, isCompleted = false, isSkipped = false, isOnline = true)
        )

        val report = calculateLayaRecap(
            filter = RecapFilter(source = InsightsSourceFilter.BOTH, range = RecapTimeRange.LAST_7_DAYS),
            offlineEvents = events,
            onlineHours = onlineHours,
            legacyOnlineListening = legacy,
            songsByKey = mapOf(song.stableSongKey to song),
            playlists = emptyList(),
            today = today,
            zone = zone
        )

        assertEquals(95_000L, report.totalListeningMs)
        assertEquals(1, report.qualifiedPlayCount)
        assertEquals(0L, report.offlineListeningMs)
        assertEquals(95_000L, report.onlineListeningMs)
        assertEquals(19, report.mostActiveHour)
        assertEquals("Tamil", report.topLanguages.single().label)
    }

    @Test
    fun filtersByMultiSelectArtistsLanguagesAndPlaylistMembershipWithNote() {
        val tamilSong = Song(title = "Kadhal", artist = "A.R. Rahman", album = "Bombay", durationMs = 240_000L, storedKey = "local:1", catalogueLanguage = "tamil", genre = "Classical")
        val hindiSong = Song(title = "Kun Faya", artist = "A.R. Rahman", album = "Rockstar", durationMs = 450_000L, storedKey = "local:2", catalogueLanguage = "hindi", genre = "Sufi")
        val unknownSong = Song(title = "Field Note", artist = "Independent", album = "", durationMs = 120_000L, storedKey = "local:3", genre = "Unknown")

        val events = listOf(
            PlayEventEntity(id = 1, songKey = "local:1", songTitle = "Kadhal", artist = "A.R. Rahman", startTimeMs = msOn(today, 9), listenedMs = 120_000L, durationMs = 240_000L, isCompleted = false, isSkipped = false, isOnline = false),
            PlayEventEntity(id = 2, songKey = "local:2", songTitle = "Kun Faya", artist = "A.R. Rahman", startTimeMs = msOn(today, 10), listenedMs = 180_000L, durationMs = 450_000L, isCompleted = false, isSkipped = false, isOnline = false),
            PlayEventEntity(id = 3, songKey = "local:3", songTitle = "Field Note", artist = "Independent", startTimeMs = msOn(today, 11), listenedMs = 60_000L, durationMs = 120_000L, isCompleted = false, isSkipped = true, isOnline = false)
        )
        val songs = listOf(tamilSong, hindiSong, unknownSong).associateBy(Song::stableSongKey)
        val playlists = listOf(RecapPlaylistScope("p1", "Favorites", isOnline = false, songKeys = setOf("local:1", "local:3")))

        // Filter by playlist + language Tamil
        val filtered = calculateLayaRecap(
            filter = RecapFilter(
                source = InsightsSourceFilter.OFFLINE,
                range = RecapTimeRange.TODAY,
                selectedPlaylistIds = setOf("p1"),
                selectedLanguages = setOf("Tamil"),
                rankingLimit = 3
            ),
            offlineEvents = events,
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            songsByKey = songs,
            playlists = playlists,
            today = today,
            zone = zone
        )

        assertTrue(filtered.filteredByPlaylistMembership)
        assertNotNull(filtered.playlistMembershipNote)
        assertEquals(120_000L, filtered.totalListeningMs)
        assertEquals(1, filtered.uniqueSongs)
        assertEquals("Kadhal", filtered.topSongs.single().title)

        // All time shows honest Unknown labels & most skipped
        val all = calculateLayaRecap(
            filter = RecapFilter(range = RecapTimeRange.ALL_TIME, rankingLimit = 2),
            offlineEvents = events,
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            songsByKey = songs,
            playlists = playlists,
            today = today,
            zone = zone
        )
        assertFalse(all.filteredByPlaylistMembership)
        assertNull(all.playlistMembershipNote)
        assertEquals(2, all.topSongs.size) // Top 2 limit honored
        assertTrue(all.facets.languages.contains("Unknown"))
        assertEquals("Field Note", all.mostSkippedTracks.single().title)
    }

    @Test
    fun emptyListeningHistoryProducesCleanZeroReportAndDateRangesRespectTimezone() {
        val empty = calculateLayaRecap(
            filter = RecapFilter(range = RecapTimeRange.LAST_90_DAYS),
            offlineEvents = emptyList(),
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            songsByKey = emptyMap(),
            playlists = emptyList(),
            today = today,
            zone = zone
        )
        assertTrue(empty.isEmpty)
        assertEquals(0L, empty.totalListeningMs)
        assertEquals(0, empty.qualifiedPlayCount)
        assertNull(empty.mostActiveHour)
        assertNull(empty.mostActiveDay)

        val customStart = today.minusDays(5)
        val customEnd = today.minusDays(2)
        val custom = calculateLayaRecap(
            filter = RecapFilter(range = RecapTimeRange.CUSTOM, customStart = customStart, customEnd = customEnd),
            offlineEvents = listOf(
                PlayEventEntity(id = 10, songKey = "k1", songTitle = "In Range", artist = "A", startTimeMs = msOn(today.minusDays(3), 8), listenedMs = 60_000L, durationMs = 180_000L, isCompleted = false, isSkipped = false, isOnline = false),
                PlayEventEntity(id = 11, songKey = "k2", songTitle = "Too New", artist = "B", startTimeMs = msOn(today, 8), listenedMs = 60_000L, durationMs = 180_000L, isCompleted = false, isSkipped = false, isOnline = false)
            ),
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            songsByKey = emptyMap(),
            playlists = emptyList(),
            today = today,
            zone = zone
        )
        assertEquals(60_000L, custom.totalListeningMs)
        assertEquals(1, custom.uniqueSongs)
        assertEquals(customStart, custom.startDay)
        assertEquals(customEnd, custom.endDay)
    }
}
