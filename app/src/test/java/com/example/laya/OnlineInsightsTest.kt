package com.example.laya

import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.remote.validStreamRange
import com.example.laya.data.repository.InsightPeriod
import com.example.laya.data.repository.InsightRange
import com.example.laya.data.repository.InsightRanking
import com.example.laya.data.repository.OnlineListening
import com.example.laya.data.repository.calculateOnlineInsights
import com.example.laya.domain.model.Song
import com.example.laya.playback.service.listeningHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class OnlineInsightsTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val known = Song(title = "Seed", artist = "First singer", album = "First release",
        storedKey = "seed", isOnline = true, catalogueLanguage = "Tamil", year = 1998)
    private val new = Song(title = "Second", artist = "Second singer", album = "Second release",
        storedKey = "new", isOnline = true, catalogueLanguage = "Hindi", year = 2021)

    @Test
    fun everyPeriodUsesItsWindowAndHistoricalRowsStayOutOfHourlyData() {
        val legacy = listOf(OnlineListening("2025-08-15", "seed", 120_000, plays = 2))
        val activity = listOf(
            OnlineHour("2026-12-07", 17, "seed", 30_000, plays = 1, sessions = 1, skips = 1),
            OnlineHour("2026-12-06", 20, "new", 60_000, plays = 2, sessions = 1, completions = 1,
                recommendedStarts = 2, recommendedPlays = 1, recommendedCompletions = 1, recommendedFavourites = 1),
            OnlineHour("2026-12-04", 10, "seed", 15_000, plays = 1),
            OnlineHour("2026-11-16", 16, "seed", 10_000, plays = 1),
            OnlineHour("2026-10-01", 19, "seed", 5_000, plays = 1),
            OnlineHour("2026-04-02", 9, "seed", 4_000, plays = 1)
        )
        val range = InsightRange(today.minusDays(1), today.minusDays(1))
        fun report(period: InsightPeriod) = calculateOnlineInsights(legacy, activity,
            mapOf(known.stableSongKey to known, new.stableSongKey to new), period, today, range)
        assertEquals(listOf(30_000L, 105_000L, 115_000L, 120_000L, 124_000L, 244_000L, 60_000L),
            InsightPeriod.entries.map { report(it).totals.listenedMs })
        val week = report(InsightPeriod.WEEK)
        assertEquals(50f, week.totals.discovery)
        assertEquals(50f, week.totals.completion)
        assertEquals(50f, week.totals.skip)
        assertEquals(2, week.streak)
        assertEquals(2, week.longest)
        assertEquals(60_000L, week.hourly[20])
        assertEquals(124_000L, report(InsightPeriod.ALL).hourly.sum())
        assertEquals(0L, week.previous?.listenedMs)
        assertNull(report(InsightPeriod.ALL).previous)
        assertEquals("Hindi", week.languages.first().label)
        assertEquals("2020s", week.decades.first().label)
        assertEquals("seed", week.rankings[InsightRanking.SKIPS]?.single()?.key)
        assertEquals(1, week.recommendations.songs)
        assertEquals(1, week.recommendations.newArtists)
        assertEquals(1, week.recommendations.favourites)
        assertEquals(50f, week.recommendations.acceptance)
        assertTrue(week.personality.isEmpty())
    }

    @Test
    fun focusedQueriesStillUseLifetimeFirstListenForDiscovery() {
        val day = today.toString()
        val report = calculateOnlineInsights(emptyList(),
            listOf(OnlineHour(day, 8, "seed", 8000, plays = 1)),
            mapOf("seed" to known), InsightPeriod.TODAY, today,
            recordedFirsts = mapOf("seed" to today.minusYears(1)))
        assertEquals(0f, report.totals.discovery)
        assertEquals(8000L, report.discovery.last().listenedMs)
    }

    @Test
    fun playbackCrossingMidnightIsSplitWithoutLosingTimeOrBytes() {
        val hours = listeningHours("track", Instant.parse("2026-12-07T18:30:02Z").toEpochMilli(),
            3_000, 128, ZoneId.of("Asia/Kolkata"))
        assertEquals(listOf("2026-12-07", "2026-12-08"), hours.map(OnlineHour::day))
        assertEquals(listOf(23, 0), hours.map(OnlineHour::hour))
        assertEquals(listOf(1_000L, 2_000L), hours.map(OnlineHour::listenedMs))
        assertEquals(48_000L, hours.sumOf(OnlineHour::estimatedBytes))
    }

    @Test
    fun rangedAudioMustMatchTheRequestedOffset() {
        assertTrue(validStreamRange(206, "bytes 120000-121023/6026230", 120_000L))
        assertTrue(validStreamRange(200, "", 0L))
        assertFalse(validStreamRange(200, "", 120_000L))
        assertFalse(validStreamRange(206, "bytes 0-1023/6026230", 120_000L))
        assertFalse(validStreamRange(206, "bytes 120000-119999/6026230", 120_000L))
    }
}
