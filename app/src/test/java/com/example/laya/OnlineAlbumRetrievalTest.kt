package com.example.laya

import com.example.laya.data.remote.OnlineAlbumCatalogue
import com.example.laya.data.remote.StreamingConnectionException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineAlbumRetrievalTest {

    private fun jsonObj(raw: String): JsonObject = Json.parseToJsonElement(raw) as JsonObject

    @Test
    fun paginatedAlbumPreservesDiscTrackOrderMultiArtistsAndDeduplicates() = runBlocking {
        val pageCalls = mutableListOf<Int>()
        val catalogue = OnlineAlbumCatalogue()

        val page1 = jsonObj(
            """
            {
              "id": "9001",
              "type": "album",
              "title": "Vikram &amp; Co",
              "subtitle": "Anirudh Ravichander",
              "image": "http://c.saavncdn.com/vikram-150x150.jpg",
              "list_count": "4",
              "list": [
                {
                  "id": "t2",
                  "type": "song",
                  "title": "Track Two",
                  "more_info": {
                    "disc_number": "1",
                    "track_number": "2",
                    "duration": "200",
                    "album_id": "9001",
                    "artistMap": {
                      "primary_artists": [{"name": "Singer A"}],
                      "featured_artists": [{"name": "Rapper X"}]
                    }
                  }
                },
                {
                  "id": "t1",
                  "type": "song",
                  "title": "Track One",
                  "more_info": {
                    "disc_number": "1",
                    "track_number": "1",
                    "duration": "180",
                    "album_id": "9001",
                    "artistMap": {
                      "primary_artists": [{"name": "Singer B"}]
                    }
                  }
                },
                {
                  "id": "t2",
                  "type": "song",
                  "title": "Track Two Duplicate",
                  "more_info": {
                    "disc_number": "1",
                    "track_number": "2",
                    "duration": "200",
                    "album_id": "9001"
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val page2 = jsonObj(
            """
            {
              "id": "9001",
              "type": "album",
              "title": "Vikram &amp; Co",
              "list": [
                {
                  "id": "t4",
                  "type": "song",
                  "title": "Disc 2 Track",
                  "is_playable": "false",
                  "more_info": {
                    "disc_number": "2",
                    "track_number": "1",
                    "duration": "210",
                    "album_id": "9001",
                    "artistMap": {"primary_artists": [{"name": "Singer C"}]}
                  }
                },
                {
                  "id": "t3",
                  "type": "song",
                  "title": "Track Three",
                  "more_info": {
                    "disc_number": "1",
                    "track_number": "3",
                    "duration": "190",
                    "album_id": "9001",
                    "artistMap": {"primary_artists": [{"name": "Singer D"}]}
                  }
                }
              ]
            }
            """.trimIndent()
        )

        val details = catalogue.getOrFetch("9001") { page, _ ->
            pageCalls += page
            if (page == 1) page1 else page2
        }

        assertEquals(listOf(1, 2), pageCalls)
        assertTrue(details.complete)
        assertEquals("Vikram & Co", details.album.title)
        assertEquals(listOf("jiosaavn:t1", "jiosaavn:t2", "jiosaavn:t3", "jiosaavn:t4"),
            details.songs.map { it.stableSongKey })
        // Collaborating primary + featured artists are preserved
        assertEquals("Singer A, Rapper X", details.songs[1].artist)
        // Unavailable track is preserved as disabled entry
        assertFalse(details.songs[3].isAvailable)
        // HTTPS 500x500 artwork upgraded
        assertEquals("https://c.saavncdn.com/vikram-500x500.jpg", details.album.artwork)

        // Cached complete album does not refetch before TTL
        val cached = catalogue.getOrFetch("9001") { _, _ -> error("Should hit cache") }
        assertEquals(details, cached)
    }

    @Test
    fun identicalTitleAlbumsRemainDistinctAndIncompleteAlbumsAreNotCached() = runBlocking {
        var now = 0L
        var fetches = 0
        val catalogue = OnlineAlbumCatalogue(maxSize = 4, ttlMs = 1_000L, nowMs = { now })

        val partial = jsonObj(
            """
            {
              "id": "101",
              "type": "album",
              "title": "Self Titled",
              "list_count": "5",
              "list": [
                {"id": "a1", "type": "song", "title": "One", "more_info": {"duration": "120"}}
              ]
            }
            """.trimIndent()
        )
        val partialResult = catalogue.getOrFetch("101") { page, _ ->
            fetches++
            if (page == 1) partial else jsonObj("""{"list": []}""")
        }
        assertFalse(partialResult.complete)

        // Incomplete album must NOT be cached, allowing retry to re-fetch
        catalogue.getOrFetch("101") { page, _ ->
            fetches++
            if (page == 1) partial else jsonObj("""{"list": []}""")
        }
        assertEquals(4, fetches)

        // Same title with different ID stays distinct and expires after TTL
        val otherEdition = jsonObj(
            """
            {
              "id": "202",
              "type": "album",
              "title": "Self Titled",
              "list_count": "1",
              "list": [
                {"id": "b1", "type": "song", "title": "Deluxe", "more_info": {"duration": "140"}}
              ]
            }
            """.trimIndent()
        )
        val secondResult = catalogue.getOrFetch("202") { _, _ -> fetches++; otherEdition }
        assertTrue(secondResult.complete)
        assertEquals("202", secondResult.album.id)

        // Within TTL hits cache
        catalogue.getOrFetch("202") { _, _ -> error("Expected cache hit") }
        // Past TTL re-fetches
        now = 1_500L
        catalogue.getOrFetch("202") { _, _ -> fetches++; otherEdition }
        assertEquals(6, fetches)
    }

    @Test(expected = StreamingConnectionException::class)
    fun invalidAlbumIdFailsCleanly(): Unit = runBlocking {
        OnlineAlbumCatalogue().getOrFetch("not-numeric") { _, _ -> error("Should not call upstream") }
    }
}
