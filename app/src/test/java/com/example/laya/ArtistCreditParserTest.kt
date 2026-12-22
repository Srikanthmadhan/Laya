package com.example.laya

import com.example.laya.domain.parser.ArtistCreditParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistCreditParserTest {

    @Test
    fun distinctTamilArtistsHaveDistinctLocalKeys() {
        val credits = ArtistCreditParser.parse("\u0b85\u0ba9\u0bbf\u0bb0\u0bc1\u0ba4\u0bcd, \u0b85\u0ba9\u0bc1\u0bae\u0bbf\u0ba4\u0bbe")
        assertEquals(2, credits.size)
        assertEquals(2, credits.map { it.key }.distinct().size)
    }

    @Test
    fun testCommaSplitting() {
        val result = ArtistCreditParser.parse("Drake, 21 Savage")
        assertEquals(2, result.size)
        assertEquals("Drake", result[0].name)
        assertTrue(result[0].isPrimary)
        assertEquals("21 Savage", result[1].name)
        assertFalse(result[1].isPrimary)
    }

    @Test
    fun testFeatSplitting() {
        val result = ArtistCreditParser.parse("Post Malone feat. Swae Lee")
        assertEquals(2, result.size)
        assertEquals("Post Malone", result[0].name)
        assertTrue(result[0].isPrimary)
        assertEquals("Swae Lee", result[1].name)
        assertFalse(result[1].isPrimary)
    }

    @Test
    fun testMultiArtistWithAmpersand() {
        val result = ArtistCreditParser.parse("A\$AP Rocky, Kendrick Lamar & Joey Bada\$\$")
        assertEquals(3, result.size)
        assertEquals("A\$AP Rocky", result[0].name)
        assertTrue(result[0].isPrimary)
        assertEquals("Kendrick Lamar", result[1].name)
        assertEquals("Joey Bada\$\$", result[2].name)
    }

    @Test
    fun testExceptionTylerTheCreatorNeverSplit() {
        val result = ArtistCreditParser.parse("Tyler, The Creator")
        assertEquals(1, result.size)
        assertEquals("Tyler, The Creator", result[0].name)
        assertTrue(result[0].isPrimary)
    }

    @Test
    fun testExceptionACDCNeverSplit() {
        val result = ArtistCreditParser.parse("AC/DC")
        assertEquals(1, result.size)
        assertEquals("AC/DC", result[0].name)
    }

    @Test
    fun testExceptionEarthWindAndFireNeverSplit() {
        val result = ArtistCreditParser.parse("Earth, Wind & Fire")
        assertEquals(1, result.size)
        assertEquals("Earth, Wind & Fire", result[0].name)
    }

    @Test
    fun testMixedExceptionWithFeaturedArtist() {
        val result = ArtistCreditParser.parse("Tyler, The Creator feat. A\$AP Rocky")
        assertEquals(2, result.size)
        assertEquals("Tyler, The Creator", result[0].name)
        assertTrue(result[0].isPrimary)
        assertEquals("A\$AP Rocky", result[1].name)
        assertFalse(result[1].isPrimary)
    }

    @Test
    fun testFeatureInSongTitleExtracted() {
        val result = ArtistCreditParser.parse(
            rawArtist = "Post Malone",
            songTitle = "Sunflower (feat. Swae Lee)"
        )
        assertEquals(2, result.size)
        assertEquals("Post Malone", result[0].name)
        assertEquals("Swae Lee", result[1].name)
        assertFalse(result[1].isPrimary)
    }

    @Test
    fun testSemicolonSplitting() {
        val result = ArtistCreditParser.parse("Artist One; Artist Two; Artist Three")
        assertEquals(3, result.size)
        assertEquals("Artist One", result[0].name)
        assertEquals("Artist Two", result[1].name)
        assertEquals("Artist Three", result[2].name)
    }

    @Test
    fun testNormalizationGeneratesConsistentKey() {
        val p1 = ArtistCreditParser.parse("aphex twin").first()
        val p2 = ArtistCreditParser.parse("Aphex Twin").first()
        assertEquals(p1.key, p2.key)
    }
}
