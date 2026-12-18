package com.example.laya

import com.example.laya.domain.model.Song
import com.example.laya.ui.search.crossSourceMatches
import com.example.laya.ui.search.creditedArtistCollections
import com.example.laya.ui.search.sortedMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HarmonySearchTest {
    @Test
    fun artistProfilesUseIndividualCreditsAndKeepBandsTogether() {
        val duet = Song(title = "Duet", artist = "A. R. Rahman, Shreya Ghoshal", album = "Film", isOnline = true)
        val band = Song(title = "Band song", artist = "Earth, Wind & Fire", album = "Album", isOnline = true)
        val profiles = creditedArtistCollections(listOf(duet, band, duet))
        assertEquals(
            setOf("A. R. Rahman", "Shreya Ghoshal", "Earth, Wind & Fire"),
            profiles.map { it.title }.toSet()
        )
        assertEquals(listOf(duet), profiles.single { it.title == "Shreya Ghoshal" }.songs)
    }

    @Test
    fun searchNormalizesUnicodeAndRanksExactBeforeOneEdit() {
        val titles = listOf("Harmoni", "ＨＡＲＭＯＮＹ", "Harmony Live", "வசீகரா")
        assertEquals(listOf("ＨＡＲＭＯＮＹ", "Harmony Live", "Harmoni"), titles.sortedMatches("  harmony ") { listOf(it) })
        assertEquals(listOf("வசீகரா"), titles.sortedMatches("வசீகரா") { listOf(it) })
    }

    @Test
    fun groupingRetainsCopiesAndRequiresUnambiguousVersionAndDuration() {
        val local = Song(title = "Song", artist = "Artist", album = "Album",
            durationMs = 120_000, contentUri = "content://sample/1")
        val online = local.copy(isOnline = true, contentUri = "laya-online://sample/1", durationMs = 121_000)
        assertEquals(listOf(local to online), crossSourceMatches(listOf(local), listOf(online)))
        assertTrue(crossSourceMatches(listOf(local), listOf(online.copy(title = "Song (Live)"))).isEmpty())
        assertTrue(crossSourceMatches(listOf(local), listOf(online.copy(durationMs = 200_000))).isEmpty())
        assertTrue(crossSourceMatches(listOf(local), listOf(online, online.copy(contentUri = "laya-online://sample/2"))).isEmpty())
    }
}
