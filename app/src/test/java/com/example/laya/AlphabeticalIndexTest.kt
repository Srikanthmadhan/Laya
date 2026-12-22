package com.example.laya

import com.example.laya.domain.model.Song
import com.example.laya.ui.library.alphabeticalIndex
import com.example.laya.ui.library.sortAlphabeticalSongs
import com.example.laya.ui.library.titleSection
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AlphabeticalIndexTest {
    private fun song(title: String) = Song(title = title, artist = "", album = "")

    @Test
    fun titleSectionsNormalizeAccentsAndKeepOtherScriptsIntact() {
        assertEquals('E', titleSection("  Élan"))
        assertEquals('A', titleSection("apple"))
        assertEquals('#', titleSection("123"))
        assertEquals('#', titleSection("!Song"))
        assertEquals('#', titleSection("தமிழ்"))
        assertEquals('#', titleSection(""))
    }

    @Test
    fun mappingFollowsDisplayedOrderForBothSortDirections() {
        val songs = listOf(song("Zebra"), song("Élan"), song("apple"), song("தமிழ்"), song("Alpha"), song("2"))
        val ascending = sortAlphabeticalSongs(songs, Locale.ENGLISH, false)
        assertEquals(listOf("Alpha", "apple", "Élan", "Zebra", "2", "தமிழ்"), ascending.map { it.title })
        assertEquals(mapOf('A' to 0, 'E' to 2, 'Z' to 3, '#' to 4), alphabeticalIndex(ascending))
        val descending = sortAlphabeticalSongs(songs, Locale.ENGLISH, true)
        assertEquals(mapOf('Z' to 0, 'E' to 1, 'A' to 2, '#' to 4), alphabeticalIndex(descending))
        assertEquals(mapOf('E' to 0, '#' to 1), alphabeticalIndex(ascending.filter { titleSection(it.title) in "E#" }))
        assertEquals(emptyMap<Char, Int>(), alphabeticalIndex(emptyList()))
    }
}
