package com.example.laya

import com.example.laya.domain.model.Song
import com.example.laya.playback.player.RecordingIndex
import com.example.laya.playback.player.recentRecordingKeys
import com.example.laya.playback.player.recordingIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalRecordingResolverTest {
    private val original = Song(
        title = "Oliyaaga Vandhaai",
        artist = "Singer One, Singer Two",
        durationMs = 221_000,
        album = "Soundtrack",
        storedKey = "provider:one"
    )

    @Test
    fun soundtrackAliasMatchesWithReorderedCreditsAndDifferentArtwork() {
        val alias = original.copy(
            title = "Oliyaaga Vandhaai (From Ambikapathy)",
            artist = "Singer Two, Singer One",
            album = "Compilation",
            artworkUri = "content://example/artwork",
            durationMs = 222_000,
            storedKey = "provider:two"
        )
        assertTrue(original.recordingIdentity().matches(alias.recordingIdentity()))
        assertFalse(RecordingIndex(listOf(original.recordingIdentity())).add(alias.recordingIdentity()))
    }

    @Test
    fun missingMetadataAndDistinctVersionsCannotMatch() {
        val identity = original.recordingIdentity()
        assertFalse(identity.matches(original.copy(durationMs = 0).recordingIdentity()))
        assertFalse(identity.matches(original.copy(artist = "Unknown Artist").recordingIdentity()))
        for (version in listOf("Live", "Acoustic", "Remix", "Instrumental", "Cover", "2011 Remaster")) {
            assertFalse(identity.matches(original.copy(title = "${original.title} ($version)").recordingIdentity()))
        }
        assertFalse(identity.matches(original.copy(title = "Oliyaaga Vaanam").recordingIdentity()))
    }

    @Test
    fun validIsrcMatchesAndRollingHistoryCountsThirtyRecordings() {
        val id = "US-AAA-20-00001"
        val first = original.copy(recordingId = id)
        val alias = first.copy(storedKey = "provider:alias", title = "Different title", durationMs = 0)
        assertTrue(first.recordingIdentity().matches(alias.recordingIdentity("USAAA2000001")))
        assertFalse(first.copy(recordingId = null).recordingIdentity("123456789012")
            .matches(alias.copy(recordingId = null).recordingIdentity("123456789012")))

        val songs = (1..31).map { index ->
            original.copy(title = "Distinct track $index", storedKey = "provider:$index").let {
                it.stableSongKey to it.recordingIdentity()
            }
        }.toMap()
        val aliases = (1..20).map { "alias:$it" }
        val history = recentRecordingKeys(aliases + songs.keys) { key ->
            if (key in aliases) first.recordingIdentity() else songs[key]
        }
        assertEquals(30, history.size)
        assertTrue("The alias run counts once", songs.keys.elementAt(28) in history)
        assertFalse(songs.keys.elementAt(29) in history)
    }
}
