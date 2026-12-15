package com.example.laya

import com.example.laya.data.local.db.entity.SongEntity
import com.example.laya.data.local.mediastore.AudioInventory
import com.example.laya.data.local.mediastore.reconcileLibrary
import com.example.laya.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryReconciliationTest {
    @Test
    fun metadataChangeKeepsStableKeyAndUserFields() {
        val existing = SongEntity.fromDomain(song(1).copy(
            id = 1,
            storedKey = "original-key",
            isLiked = true,
            playCount = 8,
            lyricsSyncOffsetMs = 150
        ), lastPlayedTime = 99, isHidden = true)
        val scanned = song(1).copy(title = "Edited title", path = "/storage/emulated/0/renamed.flac")
        val retained = reconcileLibrary(listOf(existing), inventory(listOf(scanned))).indexed.single()
        assertEquals("original-key", retained.stableSongKey)
        assertEquals("original-key", retained.toDomain().stableSongKey)
        assertEquals("Edited title", retained.title)
        assertEquals(8, retained.playCount)
        assertEquals(99L, retained.lastPlayedTime)
        assertEquals(150L, retained.lyricsSyncOffsetMs)
        assertTrue(retained.isHidden)
        assertTrue(retained.isLiked)
    }

    @Test
    fun failedOrUnmountedVolumeDoesNotRetireTracks() {
        val primary = SongEntity.fromDomain(song(1).copy(id = 1))
        val removable = SongEntity.fromDomain(song(2, "card").copy(id = 2))
        val changes = reconcileLibrary(listOf(primary, removable), AudioInventory(
            songs = emptyList(),
            completedVolumes = setOf("external_primary"),
            requestedVolumes = setOf("external_primary", "card")
        ))
        assertEquals(listOf(1L), changes.unavailableIds)
        assertTrue(changes.indexed.isEmpty())
    }

    @Test
    fun identicalTagsOnDifferentMediaStoreRowsRemainSeparate() {
        val first = song(1)
        val second = song(2)
        val changes = reconcileLibrary(emptyList(), inventory(listOf(first, first, second)))
        assertEquals(2, changes.indexed.size)
        assertNotEquals(changes.indexed[0].stableSongKey, changes.indexed[1].stableSongKey)
    }

    @Test
    fun legacyAggregateUriIsReconciledWithoutRekeying() {
        val live = song(1)
        val existing = SongEntity.fromDomain(live.copy(
            id = 7,
            contentUri = "content://media/external/audio/media/1",
            storedKey = "legacy-key"
        ))
        val changes = reconcileLibrary(listOf(existing), inventory(listOf(live)))
        assertEquals("legacy-key", changes.indexed.single().stableSongKey)
        assertEquals(live.contentUri, changes.indexed.single().contentUri)
        assertTrue(changes.unavailableIds.isEmpty())
    }

    private fun inventory(songs: List<Song>) =
        AudioInventory(songs, setOf("external_primary"), setOf("external_primary"))

    private fun song(mediaId: Long, volume: String = "external_primary") = Song(
        mediaStoreId = mediaId,
        title = "Track",
        artist = "Artist",
        album = "Album",
        path = "/storage/emulated/0/audio.flac",
        dateAdded = 123,
        contentUri = "content://media/$volume/audio/media/$mediaId"
    )
}
