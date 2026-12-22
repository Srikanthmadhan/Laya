package com.example.laya.ui.navigation

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.vector.ImageVector
import java.net.URLEncoder

sealed class BottomTab(
    val route: String,
    val title: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
) {
    data object Home : BottomTab("tab_home", "Home", Icons.Filled.Home, Icons.Outlined.Home)
    data object Search : BottomTab("tab_search", "Search", Icons.Filled.Search, Icons.Outlined.Search)
    data object Library : BottomTab("tab_library", "Library", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic)
    data object Insights : BottomTab("tab_insights", "Insights", Icons.Filled.BarChart, Icons.Outlined.BarChart)

    companion object {
        val destinations: List<BottomTab>
            get() = listOf(Home, Search, Library, Insights)
    }
}

internal fun recommendationAlbumRoute(song: com.example.laya.domain.model.Song): String =
    if (song.isOnline) NavRoute.OnlineCollection.createRoute("ALBUM",
        song.catalogueAlbumId?.let { "album:$it" } ?: "album-track:${song.stableSongKey}", song.stableSongKey)
    else NavRoute.AlbumDetail.createRoute(com.example.laya.domain.model.Album.generateKey(song.albumId, song.album, song.artist), song.stableSongKey)

sealed class NavRoute(val route: String) {
    data object LegacyOnline : NavRoute("tab_online")
    data object OnlineLibrary : NavRoute("online-library")
    data object OnlinePlaylist : NavRoute("online-playlist/{playlistId}") {
        fun createRoute(id: String) = "online-playlist/${Uri.encode(id)}"
    }
    data object OnlineCollection : NavRoute("online-collection/{kind}/{collectionKey}?highlight={highlight}") {
        fun createRoute(kind: String, key: String, highlight: String? = null) = "online-collection/$kind/${Uri.encode(key)}" + (highlight?.let { "?highlight=${Uri.encode(it)}" } ?: "")
    }
    data object Settings : NavRoute("settings")
    data object SoundStudio : NavRoute("sound_studio")
    data object RecapStudio : NavRoute("recap_studio/{source}") {
        fun createRoute(source: String) = "recap_studio/${Uri.encode(source)}"
    }
    data object Duplicates : NavRoute("duplicates")
    data object IconAudit : NavRoute("icon_audit")

    data object AlbumDetail : NavRoute("album/{albumKey}?highlight={highlight}") {
        fun createRoute(albumKey: String, highlight: String? = null) = "album/${URLEncoder.encode(albumKey, "UTF-8")}" + (highlight?.let { "?highlight=${Uri.encode(it)}" } ?: "")
    }

    data object ArtistDetail : NavRoute("artist/{artistKey}") {
        fun createRoute(artistKey: String) = "artist/${URLEncoder.encode(artistKey, "UTF-8")}"
    }

    data object PlaylistDetail : NavRoute("playlist/{playlistId}") {
        fun createRoute(playlistId: Long) = "playlist/$playlistId"
    }

    data object GenreDetail : NavRoute("genre/{genreName}") {
        fun createRoute(genreName: String) = "genre/${URLEncoder.encode(genreName, "UTF-8")}"
    }

    data object FolderDetail : NavRoute("folder/{folderPath}") {
        fun createRoute(folderPath: String) = "folder/${URLEncoder.encode(folderPath, "UTF-8")}"
    }
}
