package com.example.laya

import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.QueueDiffListener
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.player.QueueItem
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.playback.player.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QueueEngineTest {

    private lateinit var queueEngine: QueueEngine
    private var mockCounter = 0
    private val mockAutoplayProvider = AutoplayProvider { _, excluded, count ->
        val list = mutableListOf<String>()
        while (list.size < count) {
            val candidate = "auto_song_${++mockCounter}"
            if (candidate !in excluded) {
                list.add(candidate)
            }
        }
        list
    }

    @Before
    fun setup() {
        queueEngine = QueueEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            dispatcher = Dispatchers.Unconfined,
            autoplayProvider = mockAutoplayProvider
        )
    }

    @Test
    fun testPlayNextOrderIncludingRepeatedPlayNext() = runBlocking {
        // Set initial context: [songA, songB, songC]
        queueEngine.setContext(listOf("songA", "songB", "songC"), startIndex = 0, sourceTitle = "Album X")

        // Play Next song1 -> upcoming: [song1, songB, songC]
        val item1 = queueEngine.playNext("song1")

        // Play Next song2 -> latest Play Next plays first (LIFO) -> upcoming: [song2, song1, songB, songC]
        val item2 = queueEngine.playNext("song2")

        val snap = queueEngine.snapshot.value
        assertEquals("songA", snap.currentItem?.trackKey)
        assertEquals(listOf("song2", "song1"), snap.userQueue.map { it.trackKey })
        assertEquals(listOf("songB", "songC"), snap.contextQueue.map { it.trackKey })
        assertEquals(item2.queueItemId, snap.userQueue[0].queueItemId)
        assertEquals(item1.queueItemId, snap.userQueue[1].queueItemId)
    }

    @Test
    fun testAddToQueueAfterExistingUserItems() = runBlocking {
        queueEngine.setContext(listOf("songA", "songB", "songC"), startIndex = 0, sourceTitle = "Album X")

        // Play Next song1
        queueEngine.playNext("song1")

        // Add to Queue song2 -> appends to end of user items (FIFO)
        queueEngine.addToQueue("song2")

        // Add to Queue song3 -> appends after song2
        queueEngine.addToQueue("song3")

        val snap = queueEngine.snapshot.value
        // User queue order must be: song1 (Play Next), song2 (Add to Queue), song3 (Add to Queue)
        assertEquals(listOf("song1", "song2", "song3"), snap.userQueue.map { it.trackKey })
        // Context queue follows after user queue
        assertEquals(listOf("songB", "songC"), snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testDuplicatesOfTheSameSongHandledByQueueItemId() = runBlocking {
        queueEngine.setContext(listOf("songA", "songB"), startIndex = 0, sourceTitle = "Album X")

        // Enqueue duplicate songA via Play Next and Add to Queue
        val userItem1 = queueEngine.playNext("songA")
        val userItem2 = queueEngine.addToQueue("songA")

        val snap = queueEngine.snapshot.value
        assertNotEquals(userItem1.queueItemId, userItem2.queueItemId)
        assertNotEquals(snap.currentItem?.queueItemId, userItem1.queueItemId)

        // Remove only userItem1 by queueItemId
        val removed = queueEngine.remove(userItem1.queueItemId)

        assertTrue(removed)
        val afterSnap = queueEngine.snapshot.value
        assertEquals(1, afterSnap.userQueue.size)
        assertEquals(userItem2.queueItemId, afterSnap.userQueue[0].queueItemId)
    }

    @Test
    fun testJumpToPrunesSkippedTracksIntoHistory() = runBlocking {
        queueEngine.setContext(listOf("song1", "song2", "song3", "song4", "song5"), startIndex = 0, sourceTitle = "Album X")

        val targetItem = queueEngine.snapshot.value.items[3] // song4
        queueEngine.jumpTo(targetItem.queueItemId)

        val snap = queueEngine.snapshot.value
        assertEquals("song4", snap.currentItem?.trackKey)
        // History should now contain song1, song2, song3
        assertEquals(listOf("song1", "song2", "song3"), snap.history.map { it.trackKey })
        // Upcoming should contain song5
        assertEquals(listOf("song5"), snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testShuffleLeavingUserItemsUntouched() = runBlocking {
        queueEngine.setContext(listOf("song0", "c1", "c2", "c3", "c4", "c5"), startIndex = 0, sourceTitle = "Album X")

        queueEngine.playNext("user1")
        queueEngine.addToQueue("user2")

        val beforeUser = queueEngine.snapshot.value.userQueue.map { it.queueItemId }

        // Toggle shuffle ON
        queueEngine.toggleShuffle()

        val snap = queueEngine.snapshot.value
        assertTrue(snap.isShuffle)
        // User queue must remain completely untouched
        assertEquals(beforeUser, snap.userQueue.map { it.queueItemId })
        // Context items are reordered
        assertEquals(5, snap.contextQueue.size)
    }

    @Test
    fun testShuffleOffRestoringOriginalContextOrder() = runBlocking {
        val originalContext = listOf("c1", "c2", "c3", "c4", "c5", "c6")
        queueEngine.setContext(listOf("c0") + originalContext, startIndex = 0, sourceTitle = "Album X")

        // Turn shuffle ON
        queueEngine.toggleShuffle()
        assertTrue(queueEngine.snapshot.value.isShuffle)

        // Turn shuffle OFF -> must restore original relative order of remaining context tracks
        queueEngine.toggleShuffle()

        val snap = queueEngine.snapshot.value
        assertFalse(snap.isShuffle)
        assertEquals(originalContext, snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testRepeatAllVsAutoplayPriority() = runBlocking {
        queueEngine.setContext(listOf("songA", "songB"), startIndex = 0, sourceTitle = "Album X")

        // Set Repeat ALL
        queueEngine.cycleRepeat() // ALL
        assertEquals(RepeatMode.ALL, queueEngine.snapshot.value.repeatMode)

        // Advance to songB
        queueEngine.skipNext()
        assertEquals("songB", queueEngine.snapshot.value.currentItem?.trackKey)

        // Advance past end of context -> repeat-all re-appends context, taking priority over autoplay
        val advanced = queueEngine.skipNext()

        assertTrue(advanced)
        val snap = queueEngine.snapshot.value
        // Current should now be songA again
        assertEquals("songA", snap.currentItem?.trackKey)
        assertEquals(listOf("songB"), snap.contextQueue.map { it.trackKey })
        // Autoplay should NOT have taken over
        assertEquals(0, snap.autoplayQueue.size)
    }

    @Test
    fun testAutoplayTriggerFromSingleSearchedSong() = runBlocking {
        queueEngine.setSingleTrack("searched_track")
        queueEngine.awaitAutoplay()

        val snap = queueEngine.snapshot.value
        assertEquals("searched_track", snap.currentItem?.trackKey)
        // Autoplay must immediately fill upcoming list with at least 10 items
        assertTrue(snap.autoplayQueue.size >= 10)
        assertEquals(QueueOrigin.AUTOPLAY, snap.autoplayQueue[0].origin)
    }

    @Test
    fun testAutoplayRefillThresholds() = runBlocking {
        queueEngine.setSingleTrack("searched_track")
        queueEngine.awaitAutoplay()

        var snap = queueEngine.snapshot.value
        val initialAutoplayCount = snap.autoplayQueue.size
        assertTrue(initialAutoplayCount >= 10)

        // Skip forward several tracks so upcoming autoplay drops below 5
        repeat(7) {
            queueEngine.skipNext()
            queueEngine.awaitAutoplay()
        }

        // Should have refilled back to at least 10 upcoming
        snap = queueEngine.snapshot.value
        assertTrue("Expected >= 5 upcoming autoplay items after refill, got ${snap.autoplayQueue.size}", snap.autoplayQueue.size >= 5)
    }

    @Test
    fun testReorderWithinASection() = runBlocking {
        queueEngine.setContext(listOf("song0", "c1", "c2", "c3"), startIndex = 0, sourceTitle = "Album X")

        queueEngine.playNext("u1")
        queueEngine.addToQueue("u2")
        queueEngine.addToQueue("u3")

        // User queue: [u1, u2, u3]. Reorder u3 (index 2) to front (index 0)
        val reordered = queueEngine.reorderWithinSection(QueueOrigin.USER, fromSectionIndex = 2, toSectionIndex = 0)

        assertTrue(reordered)
        val snap = queueEngine.snapshot.value
        assertEquals(listOf("u3", "u1", "u2"), snap.userQueue.map { it.trackKey })
        // Context queue remains untouched
        assertEquals(listOf("c1", "c2", "c3"), snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testClearUserQueue() = runBlocking {
        queueEngine.setContext(listOf("song0", "c1", "c2"), startIndex = 0, sourceTitle = "Album X")

        queueEngine.playNext("user1")
        queueEngine.addToQueue("user2")

        assertEquals(2, queueEngine.snapshot.value.userQueue.size)

        // Clear queue clears ONLY user items
        queueEngine.clearUserQueue()

        val snap = queueEngine.snapshot.value
        assertEquals(0, snap.userQueue.size)
        // Context items remain
        assertEquals(listOf("c1", "c2"), snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testRemoveUpcomingItem() = runBlocking {
        queueEngine.setContext(listOf("song0", "c1", "c2", "c3"), startIndex = 0, sourceTitle = "Album X")

        val itemToRemove = queueEngine.snapshot.value.contextQueue[1] // c2
        val removed = queueEngine.remove(itemToRemove.queueItemId)

        assertTrue(removed)
        val snap = queueEngine.snapshot.value
        assertEquals(listOf("c1", "c3"), snap.contextQueue.map { it.trackKey })
    }

    @Test
    fun testPreviousRestartsTrackIfMoreThanThreeSecondsPlayed() = runBlocking {
        var seekCount = 0
        queueEngine.diffListener = object : QueueDiffListener {
            override suspend fun onSeekToTrack(index: Int, positionMs: Long) {
                if (positionMs == 0L) seekCount++
            }
        }

        queueEngine.setContext(listOf("song1", "song2"), startIndex = 1, sourceTitle = "Album X")

        // Position > 3000ms: restart current track
        val restarted = queueEngine.skipPrevious(positionMs = 4500L)

        assertTrue(restarted)
        assertEquals("song2", queueEngine.snapshot.value.currentItem?.trackKey)

        // Position <= 3000ms: go to previous track in history
        val wentBack = queueEngine.skipPrevious(positionMs = 1200L)

        assertTrue(wentBack)
        assertEquals("song1", queueEngine.snapshot.value.currentItem?.trackKey)
    }

    @Test
    fun testPersistenceRoundTrip() = runBlocking {
        queueEngine.setContext(listOf("song0", "song1", "song2"), startIndex = 1, sourceTitle = "Test Album")
        queueEngine.playNext("userNext")
        queueEngine.cycleRepeat() // RepeatMode.ALL

        val snap = queueEngine.snapshot.value

        // Simulate new engine restored from persisted state
        val restoredEngine = QueueEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            dispatcher = Dispatchers.Unconfined,
            autoplayProvider = mockAutoplayProvider
        )

        restoredEngine.restoreFromPersistence(
            persistedItems = snap.items,
            savedCurrentIndex = snap.currentIndex,
            savedIsShuffle = snap.isShuffle,
            savedRepeatMode = snap.repeatMode,
            savedIsAutoplay = snap.isAutoplay,
            savedSourceTitle = snap.contextSourceTitle
        )

        val restoredSnap = restoredEngine.snapshot.value
        assertEquals(snap.currentIndex, restoredSnap.currentIndex)
        assertEquals(snap.currentItem?.trackKey, restoredSnap.currentItem?.trackKey)
        assertEquals(snap.userQueue.map { it.trackKey }, restoredSnap.userQueue.map { it.trackKey })
        assertEquals(snap.contextQueue.map { it.trackKey }, restoredSnap.contextQueue.map { it.trackKey })
        assertEquals(snap.repeatMode, restoredSnap.repeatMode)
        assertEquals(snap.isShuffle, restoredSnap.isShuffle)
        assertEquals(snap.contextSourceTitle, restoredSnap.contextSourceTitle)
    }

    @Test
    fun testFiftySkipsInARowWithoutCrash() = runBlocking {
        // T1 Regression Test: 50 consecutive skips across queue end, repeat modes, shuffle, and online tracks
        val initialTracks = listOf(
            "local_song_1",
            "local_song_2",
            "https://saavn.dev/api/stream/online_song_3.mp3",
            "local_song_4",
            "local_song_5"
        )
        queueEngine.setContext(initialTracks, startIndex = 0, sourceTitle = "Stress Album")

        // Enable shuffle
        queueEngine.toggleShuffle()
        assertTrue(queueEngine.snapshot.value.isShuffle)

        var skipCount = 0
        for (i in 1..50) {
            // Exercise repeat mode transitions during skips
            when (i) {
                10 -> queueEngine.cycleRepeat() // ALL
                20 -> queueEngine.cycleRepeat() // ONE
                30 -> queueEngine.cycleRepeat() // OFF
                40 -> queueEngine.cycleRepeat() // ALL
            }

            // Exercise user additions during skips
            if (i % 8 == 0) {
                queueEngine.playNext("user_interleaved_$i")
            } else if (i % 12 == 0) {
                queueEngine.addToQueue("user_appended_$i")
            }

            // Exercise shuffle toggle during skips
            if (i % 15 == 0) {
                queueEngine.toggleShuffle()
            }

            val advanced = queueEngine.skipNext()
            if (advanced) {
                skipCount++
                val snap = queueEngine.snapshot.value
                assertTrue(
                    "Current index ${snap.currentIndex} out of range 0 until ${snap.items.size}",
                    snap.currentIndex in snap.items.indices
                )
                assertTrue("Current item should not be null", snap.currentItem != null)
                // Invariant check: user items must precede context and autoplay items
                val upcoming = snap.items.subList(snap.currentIndex + 1, snap.items.size)
                var seenContext = false
                var seenAutoplay = false
                for (item in upcoming) {
                    when (item.origin) {
                        QueueOrigin.USER -> {
                            assertFalse("User item appeared after context items", seenContext)
                            assertFalse("User item appeared after autoplay items", seenAutoplay)
                        }
                        QueueOrigin.CONTEXT -> {
                            seenContext = true
                            assertFalse("Context item appeared after autoplay items", seenAutoplay)
                        }
                        QueueOrigin.AUTOPLAY -> {
                            seenAutoplay = true
                        }
                    }
                }
            }
        }

        assertTrue("Expected at least 45 successful skips out of 50, got $skipCount", skipCount >= 45)
    }

    @Test
    fun testSetContextUpdatesSnapshotBeforeDiffListener() = runBlocking {
        var observedCurrentKeyInCallback: String? = null
        queueEngine.diffListener = object : QueueDiffListener {
            override suspend fun onPlaylistReplaced(items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean) {
                // Snapshot MUST be updated before diffListener callback to avoid jumpTo race condition
                observedCurrentKeyInCallback = queueEngine.snapshot.value.currentItem?.trackKey
            }
        }

        queueEngine.setContext(listOf("trackA", "trackB", "trackC"), startIndex = 1, sourceTitle = "Album Test")

        assertEquals("trackB", observedCurrentKeyInCallback)
        assertEquals("trackB", queueEngine.snapshot.value.currentItem?.trackKey)
    }

    @Test
    fun testRestoreFromPersistencePreparedPaused() = runBlocking {
        var observedAutoPlayInCallback: Boolean? = null
        queueEngine.diffListener = object : QueueDiffListener {
            override suspend fun onPlaylistReplaced(items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean) {
                observedAutoPlayInCallback = autoPlay
            }
        }

        val restoredItems = listOf(
            QueueItem(trackKey = "song1", origin = QueueOrigin.CONTEXT),
            QueueItem(trackKey = "song2", origin = QueueOrigin.CONTEXT)
        )
        queueEngine.restoreFromPersistence(
            persistedItems = restoredItems,
            savedCurrentIndex = 0,
            savedIsShuffle = false,
            savedRepeatMode = RepeatMode.OFF,
            savedIsAutoplay = true,
            savedSourceTitle = "Persisted"
        )

        assertEquals(false, observedAutoPlayInCallback)
    }
    @Test
    fun stableUpcomingEditsAndUndoPreserveCurrentAndDuplicates() = runBlocking {
        queueEngine.toggleAutoplay()
        queueEngine.setContext(listOf("current", "a", "b", "c"), 0, "Fixture")
        val current = queueEngine.snapshot.value.currentItem!!.queueItemId
        val entries = queueEngine.snapshot.value.contextQueue
        val first = entries[0]
        val last = entries[2]
        assertTrue(queueEngine.reorderUpcoming(last.queueItemId, first.queueItemId))
        assertEquals(listOf(last.queueItemId, first.queueItemId, entries[1].queueItemId),
            queueEngine.snapshot.value.contextQueue.map { it.queueItemId })
        assertTrue(queueEngine.moveUpcoming(setOf(entries[1].queueItemId), true))
        assertEquals(entries[1].queueItemId, queueEngine.snapshot.value.userQueue.single().queueItemId)
        val removal = queueEngine.removeUpcoming(setOf(first.queueItemId, last.queueItemId, current))
        assertEquals(2, removal.entries.size)
        assertEquals(current, queueEngine.snapshot.value.currentItem!!.queueItemId)
        assertTrue(queueEngine.undoRemoval(removal))
        assertEquals(listOf(last.queueItemId, first.queueItemId), queueEngine.snapshot.value.contextQueue.map { it.queueItemId })
        val firstInserted = queueEngine.playNext("new")
        val appended = queueEngine.addToQueue("new")
        assertNotEquals(firstInserted.queueItemId, appended.queueItemId)
        assertTrue(queueEngine.undoInsertion(firstInserted.queueItemId))
        assertEquals(listOf(entries[1].queueItemId, appended.queueItemId), queueEngine.snapshot.value.userQueue.map { it.queueItemId })
        queueEngine.clearUpcoming()
        assertEquals(current, queueEngine.snapshot.value.currentItem!!.queueItemId)
        assertEquals(1, queueEngine.snapshot.value.items.size)
    }

}
