package com.example.laya

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.domain.model.Song
import com.example.laya.recommendation.PlaybackOutcome
import com.example.laya.recommendation.ResonanceRewardCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class UnifiedInsightsTest {

    @Test
    fun noDataStateLeavesNullableRatesNullAndZeroTotals() {
        val report = calculateUnifiedInsights(
            filter = InsightsSourceFilter.BOTH,
            offlineEvents = emptyList(),
            onlineHours = emptyList(),
            legacyOnlineListening = emptyList(),
            resonanceEvents = emptyList(),
            songsByKey = emptyMap(),
            range = UnifiedInsightsRange.MONTH,
            today = LocalDate.of(2026, 12, 17),
            zone = ZoneId.of("Asia/Kolkata")
        )
        assertEquals(0L, report.totalListeningMs)
        assertEquals(0, report.totalPlays)
        assertNull(report.completionRate)
        assertNull(report.skipRate)
        assertNull(report.discoveryRate)
        assertNull(report.recommendationSummary.acceptanceRate)
        assertTrue(report.knownGenres.isEmpty())
        assertTrue(report.knownLanguages.isEmpty())
    }

    @Test
    fun aggregatesOfflineOnlineAndDownloadedWithoutDoubleCountingAndReconcilesRecordings() {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 12, 17)
        val tsToday = today.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()

        val localSong = Song(
            title = "Vaseegara",
            artist = "Bombay Jayashri",
            album = "Minnalae",
            durationMs = 299_000L,
            genre = "Melody",
            storedKey = "local_v",
            isOnline = false
        )
        val onlineSong = Song(
            title = "Vaseegara",
            artist = "Bombay Jayashri",
            album = "Minnalae",
            durationMs = 299_000L,
            genre = "Melody",
            catalogueLanguage = "Tamil",
            storedKey = "jiosaavn:v1",
            isOnline = true
        )
        val downloadedOnline = Song(
            title = "Cached Track",
            artist = "A. R. Rahman",
            album = "Roja",
            durationMs = 240_000L,
            genre = "Downloaded",
            path = "/storage/emulated/0/Android/data/com.example.laya/files/downloads/cached.m4a",
            storedKey = "dl_1",
            isOnline = false
        )

        val playEvents = listOf(
            PlayEventEntity(1, "local_v", "Vaseegara", "Bombay Jayashri", tsToday, 120_000L, 299_000L, true, false, false),
            // Duplicate ID should be deduped
            PlayEventEntity(1, "local_v", "Vaseegara", "Bombay Jayashri", tsToday, 120_000L, 299_000L, true, false, false),
            // Downloaded online music belongs to ONLINE filter with DOWNLOADED transport
            PlayEventEntity(2, "dl_1", "Cached Track", "A. R. Rahman", tsToday, 90_000L, 240_000L, true, false, false)
        )
        val onlineHours = listOf(
            OnlineHour(today.toString(), 20, "jiosaavn:v1", listenedMs = 180_000L, plays = 1, completions = 1, sessions = 1)
        )
        val resonanceEvents = listOf(
            ResonanceEventEntity(
                id = 1, songKey = "jiosaavn:v1", source = "ONLINE", transport = "STREAMED",
                sessionId = "s1", timestampMs = tsToday, activePlaybackMs = 180_000L, totalDurationMs = 299_000L,
                completionRatio = 0.6f, outcome = PlaybackOutcome.COMPLETED.name, impression = true,
                recommendedOrigin = "AUTOPLAY", favourite = false, playlistAdd = false, voluntaryReplay = false,
                notInterested = false, reward = 3f, policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                propensity = 0.5f, dedupeKey = "on:1"
            )
        )
        val songsMap = listOf(localSong, onlineSong, downloadedOnline).associateBy(Song::stableSongKey)

        val offlineOnly = calculateUnifiedInsights(
            InsightsSourceFilter.OFFLINE, playEvents, onlineHours, emptyList(), resonanceEvents,
            songsMap, UnifiedInsightsRange.TODAY, today, zone
        )
        assertEquals(120_000L, offlineOnly.totalListeningMs)
        assertEquals(120_000L, offlineOnly.transportSplit.localMs)
        assertEquals(0L, offlineOnly.transportSplit.downloadedMs)

        val onlineOnly = calculateUnifiedInsights(
            InsightsSourceFilter.ONLINE, playEvents, onlineHours, emptyList(), resonanceEvents,
            songsMap, UnifiedInsightsRange.TODAY, today, zone
        )
        assertEquals(270_000L, onlineOnly.totalListeningMs)
        assertEquals(180_000L, onlineOnly.transportSplit.streamedMs)
        assertEquals(90_000L, onlineOnly.transportSplit.downloadedMs)
        assertEquals(1, onlineOnly.recommendationSummary.impressions)

        val both = calculateUnifiedInsights(
            InsightsSourceFilter.BOTH, playEvents, onlineHours, emptyList(), resonanceEvents,
            songsMap, UnifiedInsightsRange.TODAY, today, zone
        )
        assertEquals(390_000L, both.totalListeningMs)
        // Vaseegara (local + online) reconciles to 1 unique recording + Cached Track = 2 unique tracks
        assertEquals(2, both.uniqueTracks)
        assertEquals(2, both.uniqueArtists)
    }
}
