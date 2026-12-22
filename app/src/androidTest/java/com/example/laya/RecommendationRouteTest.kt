package com.example.laya

import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Song
import com.example.laya.ui.navigation.NavRoute
import com.example.laya.ui.navigation.recommendationAlbumRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendationRouteTest {
    @Test fun localAlbumIdentityIsPreserved() {
        val song = Song(title = "Title", artist = "Artist", album = "Album", albumId = 45, storedKey = "offline-key")
        assertEquals(NavRoute.AlbumDetail.createRoute(Album.generateKey(45, "Album", "Artist"), "offline-key"),
            recommendationAlbumRoute(song))
    }

    @Test fun onlineAlbumUsesProviderIdentityAndSelectedSong() {
        val song = Song(title = "Title", artist = "Artist", album = "Album", isOnline = true,
            catalogueAlbumId = "provider-album", storedKey = "jiosaavn:track")
        assertEquals(NavRoute.OnlineCollection.createRoute("ALBUM", "album:provider-album", song.stableSongKey),
            recommendationAlbumRoute(song))
    }
}
