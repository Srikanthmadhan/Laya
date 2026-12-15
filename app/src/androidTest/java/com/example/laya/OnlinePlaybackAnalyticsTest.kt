package com.example.laya

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import com.example.laya.playback.service.OnlinePlaybackMeter
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlinePlaybackAnalyticsTest {
    @Test
    fun measuresOnlyAudibleTimeAndKeepsFailureSeparateFromManualSkip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val library = OnlineLibraryRepository(db)
            var time = 0L
            val start = Instant.parse("2026-12-07T12:00:00Z").toEpochMilli()
            val meter = OnlinePlaybackMeter(library, { time }, { start + time }, { ZoneOffset.UTC })
            val a = Song(title = "First", artist = "Artist", album = "Album", durationMs = 10_000,
                isOnline = true, storedKey = "jiosaavn:fixture-a")
            val b = a.copy(title = "Second", storedKey = "jiosaavn:fixture-b")
            val c = a.copy(title = "Third", storedKey = "jiosaavn:fixture-c")
            meter.sample("one", a, playing = true, 128, recommended = true)
            time += 2_000
            meter.sample("one", a, playing = false, 128, recommended = true)
            time += 20_000
            meter.sample("one", a, playing = true, 128, recommended = true)
            time += 8_000
            meter.sample("two", b, playing = true, 128, recommended = true, completed = true)
            time += 2_000
            meter.markFailure("two")
            meter.sample("three", c, playing = true, 128, recommended = true, skipped = true)
            time += 2_000
            meter.sample(null, null, playing = false, null, skipped = true)
            val rows = withTimeout(5_000) {
                db.onlineActivityDao().observeHours("2026-12-07", "2026-12-07")
                    .first { data -> data.sumOf { it.listenedMs } == 14_000L }
            }
            val first = rows.single { it.trackKey == a.stableSongKey }
            val broken = rows.single { it.trackKey == b.stableSongKey }
            val skipped = rows.single { it.trackKey == c.stableSongKey }
            assertEquals(10_000L, first.listenedMs)
            assertEquals(160_000L, first.estimatedBytes)
            assertEquals(1, first.completions)
            assertEquals(1, first.recommendedStarts)
            assertEquals(1, first.recommendedPlays)
            assertEquals(0, broken.skips)
            assertEquals(0, broken.sessions)
            assertEquals(1, skipped.recommendedSkips)
            library.toggleFavourite(a)
            assertEquals(1, library.snapshot().listening.sumOf { it.recommendedFavourites })
            assertEquals(null, db.insightsDao().getTotalListenedMs())
        } finally {
            db.close()
        }
    }
}
