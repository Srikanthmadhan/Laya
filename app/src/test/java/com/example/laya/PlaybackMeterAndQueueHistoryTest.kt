package com.example.laya

import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.service.OfflinePlaybackMeter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMeterAndQueueHistoryTest {

    @Test
    fun offlineMeterRecordsOnlyActuallyPlayedTracksAndIgnoresBufferingAndJumpedItems() {
        var elapsed = 0L
        var wall = 1_000_000L
        val recorded = mutableListOf<Pair<PlayEventEntity, Boolean>>()
        val meter = OfflinePlaybackMeter(
            record = { event, counted -> recorded += event to counted },
            elapsedClock = { elapsed },
            wallClock = { wall }
        )

        // A starts playing and plays actively for 35 seconds (exceeds 30s threshold)
        meter.sampleTrack("entry-A", "local:A", "Title A", "Artist A", 120_000L, playing = true)
        elapsed += 35_000L
        wall += 35_000L

        // User jumps directly from A to G; G is buffering (playing = false) for 6 seconds
        meter.sampleTrack("entry-G", "local:G", "Title G", "Artist G", 120_000L, playing = false)
        elapsed += 6_000L
        wall += 6_000L

        // A must be finalized with 35s actual duration; nothing recorded for B..F or buffering G
        assertEquals(1, recorded.size)
        assertEquals("local:A", recorded[0].first.songKey)
        assertEquals(35_000L, recorded[0].first.listenedMs)
        assertTrue(recorded[0].second)

        // G begins active playback for 12s (below 30s threshold) and skips
        meter.sampleTrack("entry-G", "local:G", "Title G", "Artist G", 120_000L, playing = true)
        elapsed += 12_000L
        wall += 12_000L
        meter.sampleTrack(null, null, "", "", 0L, playing = false, skipped = true)

        assertEquals(2, recorded.size)
        assertEquals("local:G", recorded[1].first.songKey)
        // Buffering 6s excluded: only 12s active playback recorded
        assertEquals(12_000L, recorded[1].first.listenedMs)
        // Qualified threshold respected (12s < 30s)
        assertFalse(recorded[1].second)
        assertTrue(recorded[1].first.isSkipped)
    }

    @Test
    fun preparationWithoutActivePlaybackRecordsZeroEvents() {
        var elapsed = 0L
        val recorded = mutableListOf<Pair<PlayEventEntity, Boolean>>()
        val meter = OfflinePlaybackMeter(
            record = { event, counted -> recorded += event to counted },
            elapsedClock = { elapsed },
            wallClock = { elapsed }
        )

        // Select B while paused/preparing for 5 seconds, then skip to C without playing B
        meter.sampleTrack("entry-B", "local:B", "Title B", "Artist B", 180_000L, playing = false)
        elapsed += 5_000L
        meter.sampleTrack("entry-C", "local:C", "Title C", "Artist C", 180_000L, playing = false, skipped = true)
        elapsed += 3_000L
        meter.sampleTrack(null, null, "", "", 0L, playing = false)

        assertTrue("Expected no phantom play events for unplayed items", recorded.isEmpty())
    }

    @Test
    fun autoplayContextAfterQueueJumpContainsOnlyPlayedAndCurrentEntries() = runBlocking {
        val requests = mutableListOf<com.example.laya.playback.player.AutoplayRequest>()
        val engine = QueueEngine(scope = this, autoplayProvider = object : com.example.laya.playback.player.SessionAutoplayProvider {
            override suspend fun provideSuggestions(request: com.example.laya.playback.player.AutoplayRequest): List<String> {
                requests += request
                return emptyList()
            }
        })
        engine.setContext(listOf("A", "B", "C", "D", "E", "F", "G"), 0, "Album")
        val items = engine.snapshot.value.items
        engine.markEntryPlayed(items.first().queueItemId)
        engine.jumpTo(items.last().queueItemId)
        engine.awaitAutoplay()
        assertEquals(listOf("A", "G"), requests.last().sessionKeys)
    }

    @Test
    fun queueEnginePlayedHistoryExcludesSkippedItemsDuringJump() = runBlocking {
        val engine = QueueEngine()
        engine.setContext(listOf("A", "B", "C", "D", "E", "F", "G"), startIndex = 0, sourceTitle = "Album")
        val items = engine.snapshot.value.items
        val itemA = items[0]
        val itemG = items[6]

        // A actively played
        engine.markEntryPlayed(itemA.queueItemId)

        // Jump directly from A to G (skipping B..F)
        engine.jumpTo(itemG.queueItemId)
        val snap = engine.snapshot.value
        assertEquals("G", snap.currentItem?.trackKey)
        assertEquals(listOf("A"), snap.playedHistory.map { it.trackKey })
    }
}
