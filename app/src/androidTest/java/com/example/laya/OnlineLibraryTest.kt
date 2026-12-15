package com.example.laya

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.repository.OnlineLibraryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineLibraryTest {
    @Test
    fun favouritesAndPlaylistsRemainInOnlineStorage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val library = OnlineLibraryRepository(database)
            val first = checkNotNull(LayaOnlineTrack(id = "first", title = "First").toSong())
            val second = checkNotNull(LayaOnlineTrack(id = "second", title = "Second").toSong())
            assertTrue(library.toggleFavourite(first))
            library.createPlaylist("Online", first)
            val id = library.library.first().playlists.single().id
            val local = second.copy(isOnline = false, storedKey = "device-track")
            assertEquals(1, library.appendAll(id, listOf(second, second, local, first)))
            library.reorder(id, listOf(second.stableSongKey, first.stableSongKey))
            library.editPlaylist(id, "Saved", "Online listening", null)
            library.markPlaylistPlayed(id)
            library.setNotInterested(second.stableSongKey, true, second)
            library.setAutoplay(true)
            library.rememberSearch("first")
            val state = OnlineLibraryRepository(database).library.first()
            assertEquals("Saved", state.playlists.single().name)
            assertEquals("Online listening", state.playlists.single().description)
            assertTrue(state.playlists.single().playedAt > 0L)
            assertTrue(state.autoplayEnabled)
            assertTrue(second.stableSongKey in state.hidden)
            assertEquals(1, state.playlistAdds[second.stableSongKey])
            assertEquals(listOf(second.stableSongKey, first.stableSongKey), state.playlists.single().keys)
            assertEquals(listOf(first.stableSongKey), state.favourites)
            assertEquals(listOf("first"), state.searches)
            assertEquals(null, database.songDao().getSongByKey(first.stableSongKey))
            assertEquals(0, database.playlistDao().getAllPlaylists().first().size)

            library.record(first, 6500, 104000, played = true, skipped = false)
            val listening = withTimeout(5_000) { library.library.first { it.listening.isNotEmpty() } }.listening.single()
            assertEquals(6500L, listening.listenedMs)
            assertEquals(104000L, listening.estimatedBytes)
            assertEquals(1, listening.plays)
            database.insightsDao().insertPlayEvent(PlayEventEntity(
                songKey = first.stableSongKey, songTitle = first.title, artist = first.artist,
                startTimeMs = 1L, listenedMs = 1000L, durationMs = 1000L,
                isCompleted = true, isSkipped = false, isOnline = true
            ))
            assertEquals(0L, database.insightsDao().getTotalListenedMs() ?: 0L)
            assertTrue(database.insightsDao().getEventsInRange(0L, 100L).isEmpty())

            assertFalse(library.toggleFavourite(first))
            library.setNotInterested(second.stableSongKey, false)
            assertFalse(second.stableSongKey in library.library.first().hidden)
            library.removeAll(id, setOf(first.stableSongKey))
            assertEquals(listOf(second.stableSongKey), library.library.first().playlists.single().keys)
            library.deletePlaylist(id)
            library.clearSearches()
            assertTrue(library.library.first().playlists.isEmpty())
            assertTrue(library.library.first().searches.isEmpty())
        } finally {
            database.close()
        }
    }
}
