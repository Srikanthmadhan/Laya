package com.example.laya

import com.example.laya.data.remote.ArtistDiscographyKind
import com.example.laya.data.remote.ArtistSongSort
import com.example.laya.data.remote.OnlineArtistCatalogue
import com.example.laya.data.repository.OnlinePlaylist
import com.example.laya.domain.model.Song
import com.example.laya.playlistmigration.PlaylistFiles
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.online.artistCollections
import com.example.laya.ui.online.matchingPersonalPlaylistsForArtist
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineArtistProfileTest {

    @Test
    fun individualCreditsPreserveProviderIdsRolesAndPortraits() {
        val raw = Json.parseToJsonElement("""{"more_info":{"artistMap":{
            "primary_artists":[{"id":"101","name":"Anirudh","image":"https://example.com/a.png"}],
            "featured_artists":[{"id":"202","name":"Anumita","role":"Singer","image":"https://example.com/b.png"}],
            "artists":[{"id":"202","name":"Anumita"},{"name":"Anirudh"},{"name":"Missing ID"}]
        }}}""") as JsonObject
        val credits = OnlineArtistCatalogue.extractArtistCredits(raw)
        assertEquals(listOf("101", "202", null), credits.map { it.id })
        assertEquals("Anumita", credits[1].name)
        assertEquals("Singer", credits[1].role)
        assertEquals("https://example.com/b.png", credits[1].artwork)
        val wrong = com.example.laya.data.remote.LayaArtist("101", "Anirudh", null)
        val selected = com.example.laya.data.remote.LayaArtist("202", "Anumita", null)
        assertEquals("202", com.example.laya.data.remote.uniqueArtistMatch("Anumita", listOf(wrong, selected))?.id)
        assertNull(com.example.laya.data.remote.uniqueArtistMatch("Missing ID", listOf(wrong, selected)))
        assertNull(com.example.laya.data.remote.uniqueArtistMatch("Anumita", listOf(selected, selected.copy(id = "303"))))
    }

    @Test
    fun profileRejectsMismatchedProviderIdentity() = runBlocking<Unit> {
        val catalogue = OnlineArtistCatalogue()
        val mismatch = runCatching {
            catalogue.getOrFetch("202") { _, _, _, _, _ ->
                Json.parseToJsonElement("""{"artistId":"101","name":"Anirudh"}""") as JsonObject
            }
        }
        assertTrue(mismatch.isFailure)
    }

    @Test
    fun parsesCompleteArtistProfileWithDiscographyCategoriesPlaylistsAndRelatedArtists() = runBlocking {
        var now = 1_000L
        var calls = 0
        val catalogue = OnlineArtistCatalogue(maxSize = 16, ttlMs = 60_000L) { now }
        val payload = Json.parseToJsonElement(
            """
            {
              "artistId": "459320",
              "name": "A.R. Rahman",
              "subtitle": "Composer",
              "image": "https://c.saavncdn.com/artists/arr_150x150.jpg",
              "follower_count": "2500000",
              "isVerified": "true",
              "last_page": "false",
              "topSongs": [
                {
                  "id": "t1",
                  "title": "Munbe Vaa",
                  "type": "song",
                  "image": "https://c.saavncdn.com/1_150x150.jpg",
                  "more_info": {
                    "album": "Sillunu Oru Kaadhal",
                    "album_id": "1001",
                    "duration": "358",
                    "artistMap": {
                      "primary_artists": [{"id": "459320", "name": "A.R. Rahman"}],
                      "featured_artists": [{"id": "459633", "name": "Shreya Ghoshal"}]
                    }
                  }
                }
              ],
              "topAlbums": [
                {
                  "id": "2001",
                  "title": "Roja (Original Motion Picture Soundtrack)",
                  "type": "album",
                  "subtitle": "Original Motion Picture Soundtrack",
                  "year": "1992",
                  "list_count": "7",
                  "image": "https://c.saavncdn.com/roja_150x150.jpg"
                },
                {
                  "id": "2002",
                  "title": "Vande Mataram",
                  "type": "album",
                  "subtitle": "A.R. Rahman",
                  "year": "1997",
                  "list_count": "9",
                  "image": "https://c.saavncdn.com/vm_150x150.jpg"
                },
                {
                  "id": "2003",
                  "title": "Single Release",
                  "type": "album",
                  "subtitle": "A.R. Rahman",
                  "list_count": "1",
                  "more_info": {"release_date": "2024-03-11"}
                },
                {
                  "id": "2004",
                  "title": "Acoustic EP",
                  "type": "album",
                  "subtitle": "A.R. Rahman",
                  "list_count": "4"
                }
              ],
              "featured_artist_album": [
                {
                  "id": "2005",
                  "title": "Global Fusion",
                  "type": "album",
                  "subtitle": "Guest Project",
                  "year": "2018",
                  "list_count": "8"
                }
              ],
              "dedicated_artist_playlist": [
                {
                  "id": "9001",
                  "title": "Best of A.R. Rahman",
                  "subtitle": "JioSaavn",
                  "list_count": "40",
                  "image": "https://c.saavncdn.com/pl_150x150.jpg"
                }
              ],
              "similarArtists": [
                {"id": "455124", "name": "Ilaiyaraaja", "image": "https://c.saavncdn.com/il_150x150.jpg"}
              ]
            }
            """.trimIndent()
        ) as JsonObject

        val profile = catalogue.getOrFetch("459320", ArtistSongSort.POPULARITY, pageSize = 1) { _, _, _, _, _ ->
            calls++
            payload
        }

        assertEquals("459320", profile.artist.id)
        assertEquals("A.R. Rahman", profile.artist.name)
        assertEquals(2_500_000, profile.artist.followerCount)
        assertTrue(profile.artist.isVerified)
        assertTrue(profile.hasMoreSongs)
        assertEquals(listOf("t1"), profile.topSongs.map { it.stableSongKey.removePrefix("jiosaavn:") })
        assertEquals(5, profile.discography.size)
        assertEquals(ArtistDiscographyKind.SOUNDTRACKS, profile.discography[0].kind)
        assertEquals(1992, profile.discography[0].releaseYear)
        assertEquals(ArtistDiscographyKind.ALBUMS, profile.discography[1].kind)
        assertEquals(ArtistDiscographyKind.SINGLES, profile.discography[2].kind)
        assertEquals(2024, profile.discography[2].releaseYear)
        assertEquals(ArtistDiscographyKind.EPS, profile.discography[3].kind)
        assertNull(profile.discography[3].releaseYear) // Never fabricated
        assertEquals(ArtistDiscographyKind.COLLABORATIONS, profile.discography[4].kind)
        assertEquals("9001", profile.cataloguePlaylists.single().id)
        assertEquals("455124", profile.relatedArtists.single().id)

        // Cached within TTL
        catalogue.getOrFetch("459320", ArtistSongSort.POPULARITY, pageSize = 1) { _, _, _, _, _ ->
            calls++
            payload
        }
        assertEquals(1, calls)

        // Pagination appends unique songs cleanly
        val page2 = Json.parseToJsonElement(
            """
            {
              "last_page": "true",
              "songs": [
                {"id": "t1", "title": "Munbe Vaa", "type": "song", "more_info": {"album": "Sillunu Oru Kaadhal", "duration": "358"}},
                {"id": "t2", "title": "Uyire", "type": "song", "more_info": {"album": "Bombay", "duration": "430"}}
              ]
            }
            """.trimIndent()
        ) as JsonObject
        val updated = catalogue.loadMoreSongs(profile, pageSize = 1) { _, _, _ -> page2 }
        assertEquals(listOf("jiosaavn:t1", "jiosaavn:t2"), updated.songs.map(Song::stableSongKey))
        assertFalse(updated.hasMoreSongs)
    }

    @Test
    fun uniqueCatalogueArtistMergesLegacyCreditButKeepsDistinctProviderIdentities() {
        val song = Song(title = "Vaseegara", artist = "Bombay Jayashri", album = "Minnalae", storedKey = "jiosaavn:test")
        val known = com.example.laya.ui.search.creditedArtistCollections(listOf(song))
        val artist = com.example.laya.data.remote.LayaArtist("1", "Bombay Jayashri", null)
        val merged = artistCollections(known, listOf(artist))
        assertEquals(1, merged.size)
        assertEquals("1", merged.single().artistId)
        assertEquals(listOf(song), merged.single().songs)
        assertEquals(3, artistCollections(known, listOf(artist, artist.copy(id = "2"))).size)
    }

    @Test
    fun sameNameArtistsWithDistinctProviderIdsStaySeparate() = runBlocking {
        val catalogue = OnlineArtistCatalogue()
        val first = catalogue.getOrFetch("101") { id, _, _, _, _ ->
            Json.parseToJsonElement("""{"artistId":"$id","name":"Kiran","topSongs":[]}""") as JsonObject
        }
        val second = catalogue.getOrFetch("202") { id, _, _, _, _ ->
            Json.parseToJsonElement("""{"artistId":"$id","name":"Kiran","topSongs":[]}""") as JsonObject
        }
        assertEquals("101", first.artist.id)
        assertEquals("202", second.artist.id)

        val collections = artistCollections(emptyList(), listOf(first.artist, second.artist))
        assertEquals(2, collections.size)
        assertEquals(listOf("artist:101", "artist:202"), collections.map { it.key })
        assertTrue(collections.all { it.kind == CollectionKind.ARTIST })
    }

    @Test
    fun matchesPersonalPlaylistsForArtistAndExtractsSpotifyLink() {
        val s1 = Song(title = "T1", artist = "A.R. Rahman, Shreya Ghoshal", album = "A", isOnline = true, storedKey = "jiosaavn:1", catalogueArtistId = "459320")
        val s2 = Song(title = "T2", artist = "Anirudh", album = "B", isOnline = true, storedKey = "jiosaavn:2", catalogueArtistId = "459999")
        val songMap = listOf(s1, s2).associateBy(Song::stableSongKey)
        val p1 = OnlinePlaylist("p1", "Tamil Classics", keys = listOf("jiosaavn:1"))
        val p2 = OnlinePlaylist("p2", "Modern Beats", keys = listOf("jiosaavn:2"))

        val matched = matchingPersonalPlaylistsForArtist(
            listOf(p1, p2),
            { keys -> keys.mapNotNull(songMap::get) },
            artistId = "459320",
            artistName = "A.R. Rahman"
        )
        assertEquals(listOf("p1"), matched.map { it.id })

        assertEquals("37i9dQZF1DXcBWIGoYBM5M", PlaylistFiles.extractSpotifyPlaylistId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"))
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"name":"My Mix","trackList":[{"title":"Track A","subtitle":"Artist X","duration":180000,"uri":"spotify:track:123"}]}}}}}}</script></html>"""
        val parsed = PlaylistFiles.parseSpotifyEmbedHtml(html)
        assertEquals("My Mix", parsed.single().name)
        assertEquals("Track A", parsed.single().tracks.single().title)
        assertEquals(180_000L, parsed.single().tracks.single().durationMs)
    }
}
