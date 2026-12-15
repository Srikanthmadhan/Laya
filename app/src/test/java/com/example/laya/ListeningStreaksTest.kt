package com.example.laya

import com.example.laya.data.repository.ListeningStreaks
import com.example.laya.data.repository.listeningStreaks
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningStreaksTest {
    @Test
    fun countsConsecutiveDaysAcrossYearBoundaryAndExpiresAfterAGap() {
        val today = LocalDate.of(2026, 1, 2)
        val days = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(5))
        assertEquals(ListeningStreaks(2, 2), listeningStreaks(days, today))
        assertEquals(ListeningStreaks(0, 2), listeningStreaks(days, today.plusDays(1)))
    }

    @Test
    fun emptyHistoryAndFutureDatesDoNotCreateStreaks() {
        val today = LocalDate.of(2026, 1, 2)
        assertEquals(ListeningStreaks(0, 0), listeningStreaks(emptySet(), today))
        assertEquals(ListeningStreaks(0, 0), listeningStreaks(setOf(today.plusDays(1)), today))
    }
}
