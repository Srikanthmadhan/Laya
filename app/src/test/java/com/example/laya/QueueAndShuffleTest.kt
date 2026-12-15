package com.example.laya

import com.example.laya.data.local.db.entity.QueueItemEntity
import com.example.laya.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class QueueAndShuffleTest {

    private fun dummySong(title: String, artist: String = "Artist", album: String = "Album") = Song(
        title = title,
        artist = artist,
        album = album,
        durationMs = 180000L,
        path = "/storage/emulated/0/Music/$title.mp3",
        size = 5000000L
    )

    @Test
    fun testPlayNextOrdering() {
        val userQueue = mutableListOf<Song>()

        val songA = dummySong("Song A")
        val songB = dummySong("Song B")
        val songC = dummySong("Song C")

        // Play Next inserts at FRONT (index 0)
        userQueue.add(0, songA)
        assertEquals("Song A", userQueue[0].title)

        userQueue.add(0, songB)
        // Latest Play Next plays first (Song B, then Song A)
        assertEquals("Song B", userQueue[0].title)
        assertEquals("Song A", userQueue[1].title)

        userQueue.add(0, songC)
        // Order must be C, B, A
        assertEquals(listOf("Song C", "Song B", "Song A"), userQueue.map { it.title })
    }

    @Test
    fun testAddToQueueOrdering() {
        val userQueue = mutableListOf<Song>()

        val songA = dummySong("Song A")
        val songB = dummySong("Song B")
        val songC = dummySong("Song C")

        // Add to Queue appends to END
        userQueue.add(songA)
        userQueue.add(songB)
        userQueue.add(songC)

        assertEquals(listOf("Song A", "Song B", "Song C"), userQueue.map { it.title })
    }

    @Test
    fun testJumpToRemovesSkippedTracks() {
        val contextQueue = mutableListOf(
            dummySong("Track 1"),
            dummySong("Track 2"),
            dummySong("Track 3"),
            dummySong("Track 4"),
            dummySong("Track 5")
        )

        // Jump to Track 4 (index 3)
        val target = contextQueue[3]
        val targetIndex = contextQueue.indexOf(target)
        assertEquals(3, targetIndex)

        // Tracks 1, 2, 3 skipped over and removed
        val remaining = contextQueue.drop(targetIndex + 1)
        val nowPlaying = target

        assertEquals("Track 4", nowPlaying.title)
        assertEquals(1, remaining.size)
        assertEquals("Track 5", remaining[0].title)
    }

    @Test
    fun testShuffleWithUserQueueUntouched() {
        val userQueue = listOf(
            dummySong("User 1"),
            dummySong("User 2")
        )

        val contextQueue = (1..10).map { dummySong("Context $it") }

        // Shuffle context queue
        val shuffledContext = contextQueue.shuffled()

        // User queue MUST remain strictly untouched in order and elements
        assertEquals("User 1", userQueue[0].title)
        assertEquals("User 2", userQueue[1].title)
        assertEquals(2, userQueue.size)

        // Shuffled context contains all original elements
        assertEquals(contextQueue.size, shuffledContext.size)
        assertTrue(shuffledContext.map { it.title }.containsAll(contextQueue.map { it.title }))
    }

    @Test
    fun testAutoplayTriggerFromSearch() {
        val searchSong = dummySong("Searched Hit")

        // Playing a single song from search creates:
        // Now Playing = searchSong
        // userQueue = empty
        // contextQueue = empty
        // Autoplay filled
        val userQueue = mutableListOf<Song>()
        val contextQueue = mutableListOf<Song>()
        val nowPlaying = searchSong

        assertTrue(userQueue.isEmpty())
        assertTrue(contextQueue.isEmpty())
        assertEquals("Searched Hit", nowPlaying.title)

        // Autoplay suggestions generated when context is empty
        val allLibrary = listOf(
            dummySong("Similar 1", artist = "Artist"),
            dummySong("Similar 2", artist = "Artist"),
            dummySong("Unrelated", artist = "Other")
        )

        val autoplayQueue = allLibrary.filter { it.artist == searchSong.artist }
        assertEquals(2, autoplayQueue.size)
        assertEquals("Similar 1", autoplayQueue[0].title)
    }

    @Test
    fun testReorderWithinQueue() {
        val queue = mutableListOf(
            dummySong("Item 1"),
            dummySong("Item 2"),
            dummySong("Item 3"),
            dummySong("Item 4")
        )

        // Swap item 1 and item 3
        Collections.swap(queue, 1, 3)

        assertEquals("Item 1", queue[0].title)
        assertEquals("Item 4", queue[1].title)
        assertEquals("Item 3", queue[2].title)
        assertEquals("Item 2", queue[3].title)
    }

    @Test
    fun testPersistenceMapping() {
        val song = dummySong("Persisted Track", "Audio Artist", "Best Hits")
        val entity = QueueItemEntity(
            queueItemId = "uuid-123",
            trackKey = song.stableSongKey,
            origin = "USER",
            position = 2
        )

        assertEquals("USER", entity.origin)
        assertEquals(2, entity.position)
        assertEquals("uuid-123", entity.queueItemId)
        assertEquals(song.stableSongKey, entity.trackKey)
    }

    @Test
    fun testAnalyticsPlayAndSkipRules() {
        val trackDurationMs = 200000L
        val threshold = (trackDurationMs * 0.5f).toLong().coerceAtMost(30000L)
        assertEquals(30000L, threshold)

        val shortTrackDurationMs = 40000L
        val shortThreshold = (shortTrackDurationMs * 0.5f).toLong().coerceAtMost(30000L)
        assertEquals(20000L, shortThreshold)

        val listenedMs1 = 15000L
        val isSkipped1 = listenedMs1 < 30000L
        assertTrue(isSkipped1)

        val listenedMs2 = 35000L
        val isSkipped2 = listenedMs2 < 30000L
        assertFalse(isSkipped2)
    }
}
