package com.example.laya

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.DownloadEnqueueOutcome
import com.example.laya.playback.download.OnlineDownloadRecord
import com.example.laya.playback.download.OnlineDownloadStatus
import com.example.laya.playback.download.OnlineDownloadStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class OnlineDownloadsTest {

    @Test
    fun enforcesDownloadEligibilityAndDuplicatePrevention() {
        val onlinePermitted = Song(
            title = "Munbe Vaa",
            artist = "Shreya Ghoshal",
            album = "Sillunu Oru Kaadhal",
            isOnline = true,
            isAvailable = true,
            downloadAllowed = true,
            storedKey = "jiosaavn:101"
        )
        val offlineLocal = Song(
            title = "Local Track",
            artist = "Artist",
            album = "Album",
            isOnline = false,
            storedKey = "mediastore:1"
        )
        val drmDisallowed = onlinePermitted.copy(downloadAllowed = false, storedKey = "jiosaavn:102")
        val unavailable = onlinePermitted.copy(isAvailable = false, storedKey = "jiosaavn:103")

        assertTrue(onlinePermitted.isDownloadPermitted())
        assertFalse(offlineLocal.isDownloadPermitted())
        assertFalse(drmDisallowed.isDownloadPermitted())
        assertFalse(unavailable.isDownloadPermitted())

        // Duplicate prevention on COMPLETED with file present
        val completedRecord = OnlineDownloadRecord(
            catalogueKey = onlinePermitted.stableSongKey,
            song = LayaOnlineTrack.fromSong(onlinePermitted),
            status = OnlineDownloadStatus.COMPLETED,
            localAudioPath = "/tmp/101.m4a",
            totalBytes = 4_000_000L
        )
        val activeRecord = completedRecord.copy(status = OnlineDownloadStatus.DOWNLOADING)

        assertEquals(
            DownloadEnqueueOutcome.ALREADY_DOWNLOADED,
            OnlineDownloadStore.evaluateEnqueue(mapOf(onlinePermitted.stableSongKey to completedRecord), onlinePermitted) { true }
        )
        // Missing file allows re-download recovery
        assertEquals(
            DownloadEnqueueOutcome.ENQUEUED,
            OnlineDownloadStore.evaluateEnqueue(mapOf(onlinePermitted.stableSongKey to completedRecord), onlinePermitted) { false }
        )
        assertEquals(
            DownloadEnqueueOutcome.ALREADY_IN_PROGRESS,
            OnlineDownloadStore.evaluateEnqueue(mapOf(onlinePermitted.stableSongKey to activeRecord), onlinePermitted) { true }
        )
        assertEquals(
            DownloadEnqueueOutcome.NOT_PERMITTED,
            OnlineDownloadStore.evaluateEnqueue(emptyMap(), offlineLocal)
        )
    }

    @Test
    fun roundTripsStoreAndComputesStorageConsumed() {
        val track = Song(title = "Track A", artist = "Artist", album = "Album", isOnline = true, storedKey = "jiosaavn:200")
        val r1 = OnlineDownloadRecord(
            catalogueKey = "jiosaavn:200",
            song = LayaOnlineTrack.fromSong(track),
            status = OnlineDownloadStatus.COMPLETED,
            downloadedBytes = 2_500_000L,
            totalBytes = 2_500_000L,
            localAudioPath = "/data/200.m4a",
            localArtworkPath = "/data/art_200.img",
            addedAt = 100L
        )
        val r2 = OnlineDownloadRecord(
            catalogueKey = "jiosaavn:201",
            song = LayaOnlineTrack.fromSong(track.copy(storedKey = "jiosaavn:201")),
            status = OnlineDownloadStatus.FAILED,
            localAudioPath = null,
            addedAt = 200L
        )
        val encoded = OnlineDownloadStore.encode(mapOf(r1.catalogueKey to r1, r2.catalogueKey to r2))
        val decoded = OnlineDownloadStore.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals(OnlineDownloadStatus.COMPLETED, decoded["jiosaavn:200"]?.status)
        assertEquals(OnlineDownloadStatus.FAILED, decoded["jiosaavn:201"]?.status)

        val storage = OnlineDownloadStore.totalStorageBytes(decoded) { path ->
            when (path) {
                "/data/200.m4a" -> 2_500_000L
                "/data/art_200.img" -> 120_000L
                else -> 0L
            }
        }
        assertEquals(2_620_000L, storage)
    }

    @Test
    fun downloadedOnlinePlaybackCountsInAnalyticsOnceUnderDownloadedTransport() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 18)
        val downloadedOnlineSong = Song(
            title = "Offline Ready Track",
            artist = "Artist",
            album = "Album",
            isOnline = true,
            storedKey = "jiosaavn:555"
        )
        val hours = listOf(
            OnlineHour(day = today.toString(), hour = 14, trackKey = "jiosaavn:555", listenedMs = 150_000L, downloadedMs = 150_000L, estimatedBytes = 0L, plays = 1)
        )
        val report = calculateUnifiedInsights(
            filter = InsightsSourceFilter.BOTH,
            offlineEvents = emptyList(),
            onlineHours = hours,
            legacyOnlineListening = emptyList(),
            resonanceEvents = emptyList(),
            songsByKey = mapOf("jiosaavn:555" to downloadedOnlineSong),
            range = UnifiedInsightsRange.TODAY,
            today = today,
            zone = zone,
            downloadedTrackKeys = setOf("jiosaavn:555")
        )
        assertEquals(150_000L, report.totalListeningMs)
        assertEquals(1, report.totalPlays)
        assertEquals(150_000L, report.transportSplit.downloadedMs)
        assertEquals(0L, report.transportSplit.streamedMs)
        assertEquals(0L, report.transportSplit.localMs)
    }
}
