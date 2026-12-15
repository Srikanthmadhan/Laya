package com.example.laya.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.laya.BuildConfig
import com.example.laya.domain.model.Song
import com.example.laya.ui.detail.DetailScreen
import com.example.laya.ui.detail.DetailType
import com.example.laya.ui.home.HomeScreen
import com.example.laya.ui.insights.InsightsScreen
import com.example.laya.ui.library.DuplicatesScreen
import com.example.laya.ui.library.LibraryScreen
import com.example.laya.ui.online.OnlineScreen
import com.example.laya.ui.search.SearchScreen
import com.example.laya.ui.settings.SettingsScreen
import com.example.laya.ui.settings.addIconAuditDestination
import java.net.URLDecoder

@Composable
fun LayaNavHost(
    navController: NavHostController,
    onSongPlay: (Song) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    onTrackMoreClick: (Song) -> Unit,
    onResumeOffline: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = BottomTab.Home.route,
        modifier = modifier.fillMaxSize()
    ) {
        composable(BottomTab.Home.route) {
            HomeScreen(
                onResumeOffline = onResumeOffline,
                onNavigateSettings = { navController.navigate(NavRoute.Settings.route) },
                onAlbumClick = { albumKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(albumKey))
                }
            )
        }

        composable(BottomTab.Search.route) {
            SearchScreen(
                onSongClick = onSongPlay,
                onAlbumClick = { albumKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(albumKey))
                },
                onArtistClick = { artistKey ->
                    navController.navigate(NavRoute.ArtistDetail.createRoute(artistKey))
                },
                onGenreClick = { genre ->
                    navController.navigate(NavRoute.GenreDetail.createRoute(genre))
                },
                onFolderClick = { folder ->
                    navController.navigate(NavRoute.FolderDetail.createRoute(folder))
                },
                onTrackMoreClick = onTrackMoreClick
            )
        }

        composable(BottomTab.Library.route) {
            LibraryScreen(
                onSongClick = onSongPlay,
                onAlbumClick = { albumKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(albumKey))
                },
                onArtistClick = { artistKey ->
                    navController.navigate(NavRoute.ArtistDetail.createRoute(artistKey))
                },
                onGenreClick = { genre ->
                    navController.navigate(NavRoute.GenreDetail.createRoute(genre))
                },
                onFolderClick = { folder ->
                    navController.navigate(NavRoute.FolderDetail.createRoute(folder))
                },
                onPlaylistClick = { playlistId ->
                    navController.navigate(NavRoute.PlaylistDetail.createRoute(playlistId))
                },
                onNavigateDuplicates = { navController.navigate(NavRoute.Duplicates.route) },
                onTrackMoreClick = onTrackMoreClick
            )
        }

        composable(BottomTab.Online.route) {
            OnlineScreen(onSongClick = onSongPlay, onCollectionPlay = onCollectionPlay, onSettings = { navController.navigate(NavRoute.Settings.route) })
        }

        composable(BottomTab.Insights.route) {
            InsightsScreen()
        }

        composable(NavRoute.Settings.route) {
            SettingsScreen(
                onBackClick = { navController.popBackStack() },
                onNavigateIconAudit = if (BuildConfig.DEBUG) {
                    { navController.navigate(NavRoute.IconAudit.route) }
                } else null
            )
        }

        addIconAuditDestination(navController)

        composable(NavRoute.Duplicates.route) {
            DuplicatesScreen(onBackClick = { navController.popBackStack() })
        }

        composable(
            route = NavRoute.AlbumDetail.route,
            arguments = listOf(navArgument("albumKey") { type = NavType.StringType })
        ) { backStackEntry ->
            val encodedKey = backStackEntry.arguments?.getString("albumKey") ?: ""
            val albumKey = runCatching { URLDecoder.decode(encodedKey, "UTF-8") }.getOrDefault(encodedKey)
            DetailScreen(
                type = DetailType.AlbumDetail(albumKey),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }

        composable(
            route = NavRoute.ArtistDetail.route,
            arguments = listOf(navArgument("artistKey") { type = NavType.StringType })
        ) { backStackEntry ->
            val encodedKey = backStackEntry.arguments?.getString("artistKey") ?: ""
            val artistKey = runCatching { URLDecoder.decode(encodedKey, "UTF-8") }.getOrDefault(encodedKey)
            DetailScreen(
                type = DetailType.ArtistDetail(artistKey),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }

        composable(
            route = NavRoute.PlaylistDetail.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.LongType })
        ) { backStackEntry ->
            val playlistId = backStackEntry.arguments?.getLong("playlistId") ?: 0L
            DetailScreen(
                type = DetailType.PlaylistDetail(playlistId),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }

        composable(
            route = NavRoute.GenreDetail.route,
            arguments = listOf(navArgument("genreName") { type = NavType.StringType })
        ) { backStackEntry ->
            val encodedGenre = backStackEntry.arguments?.getString("genreName") ?: ""
            val genreName = runCatching { URLDecoder.decode(encodedGenre, "UTF-8") }.getOrDefault(encodedGenre)
            DetailScreen(
                type = DetailType.GenreDetail(genreName),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }

        composable(
            route = NavRoute.FolderDetail.route,
            arguments = listOf(navArgument("folderPath") { type = NavType.StringType })
        ) { backStackEntry ->
            val encodedFolder = backStackEntry.arguments?.getString("folderPath") ?: ""
            val folderPath = runCatching { URLDecoder.decode(encodedFolder, "UTF-8") }.getOrDefault(encodedFolder)
            DetailScreen(
                type = DetailType.FolderDetail(folderPath),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }
    }
}
