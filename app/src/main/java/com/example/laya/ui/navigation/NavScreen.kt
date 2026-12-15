package com.example.laya.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Cloud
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
    data object Online : BottomTab("tab_online", "Online", Icons.Filled.Cloud, Icons.Outlined.Cloud)
    data object Insights : BottomTab("tab_insights", "Insights", Icons.Filled.BarChart, Icons.Outlined.BarChart)

    companion object {
        val destinations: List<BottomTab>
            get() = listOf(Home, Search, Online, Library, Insights)
    }
}

sealed class NavRoute(val route: String) {
    data object Settings : NavRoute("settings")
    data object Duplicates : NavRoute("duplicates")
    data object IconAudit : NavRoute("icon_audit")

    data object AlbumDetail : NavRoute("album/{albumKey}") {
        fun createRoute(albumKey: String) = "album/${URLEncoder.encode(albumKey, "UTF-8")}"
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
