package com.example.laya.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.laya.BuildConfig
import com.example.laya.data.local.preferences.HomeSource
import com.example.laya.domain.model.Song
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.playback.audiofx.EqualizerManager
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.SoundStudioManager
import com.example.laya.ui.soundstudio.SoundStudioScreen
import com.example.laya.ui.detail.DetailScreen
import com.example.laya.ui.detail.DetailType
import com.example.laya.ui.home.HomeScreen
import com.example.laya.ui.insights.InsightsScreen
import com.example.laya.ui.insights.UnifiedInsightsScreen
import com.example.laya.ui.library.DuplicatesScreen
import com.example.laya.ui.library.LibraryScreen
import com.example.laya.ui.online.OnlineScreen
import com.example.laya.ui.online.OnlinePage
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.search.SearchScreen
import com.example.laya.ui.settings.SettingsScreen
import com.example.laya.ui.settings.addIconAuditDestination
import com.example.laya.ui.theme.HarmonyAccentScope
import com.example.laya.ui.theme.LocalReducedMotion
import com.example.laya.ui.theme.harmonyAccent
import java.net.URLDecoder

@Composable
fun LayaNavHost(
    navController: NavHostController,
    onSongPlay: (Song) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    onCollectionPlayAt: (List<Song>, Int, String, Boolean?) -> Unit = { songs, startIndex, title, _ ->
        onCollectionPlay(songs.drop(startIndex), title)
    },
    onTrackMoreClick: (Song) -> Unit,
    homeSource: HomeSource,
    onHomeSourceChange: (HomeSource) -> Unit,
    equalizer: EqualizerManager,
    soundStudioManager: SoundStudioManager,
    audioProcessor: LayaAudioProcessor,
    onResumeOffline: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val currentHomeSource = rememberUpdatedState(homeSource)
    val changeHomeSource = rememberUpdatedState(onHomeSourceChange)
    val reducedMotion = LocalReducedMotion.current
    val enterAnim = tween<Float>(if (reducedMotion) 0 else 150)
    val exitAnim = tween<Float>(if (reducedMotion) 0 else 120)
    NavHost(
        navController = navController,
        startDestination = BottomTab.Home.route,
        enterTransition = { fadeIn(enterAnim) },
        exitTransition = { fadeOut(exitAnim) },
        popEnterTransition = { fadeIn(enterAnim) },
        popExitTransition = { fadeOut(exitAnim) },
        modifier = modifier.fillMaxSize()
    ) {
        composable(BottomTab.Home.route) {
            val source = currentHomeSource.value
            val accent = harmonyAccent(source == HomeSource.ONLINE)
            val sourceState = rememberSaveableStateHolder()
            HarmonyAccentScope(online = source == HomeSource.ONLINE) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        HomeSource.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                modifier = Modifier.testTag("home-source-${option.name}"),
                                selected = option == source,
                                onClick = { changeHomeSource.value(option) },
                                shape = SegmentedButtonDefaults.itemShape(index, HomeSource.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = accent,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) { Text(if (option == HomeSource.OFFLINE) "Offline" else "Online") }
                        }
                    }
                    sourceState.SaveableStateProvider(source.name) {
                        when (source) {
                            HomeSource.OFFLINE -> HomeScreen(
                                onResumeOffline = onResumeOffline,
                                onNavigateSettings = { navController.navigate(NavRoute.Settings.route) },
                                onArtistClick = { navController.navigate(NavRoute.ArtistDetail.createRoute(it)) },
                                onPlaylistClick = { navController.navigate(NavRoute.PlaylistDetail.createRoute(it)) },
                                onFolderClick = { navController.navigate(NavRoute.FolderDetail.createRoute(it)) },
                                onAlbumClick = { navController.navigate(NavRoute.AlbumDetail.createRoute(it)) },
                                onSongClick = onSongPlay,
                                onCollectionPlay = onCollectionPlay
                            )
                            HomeSource.ONLINE -> OnlineScreen(
                                onSongClick = onSongPlay,
                                onCollectionPlay = onCollectionPlay,
                                onCollectionPlayAt = onCollectionPlayAt,
                                onSettings = { navController.navigate(NavRoute.Settings.route) },
                                applyStatusBarPadding = false
                            )
                        }
                    }
                }
            }
        }

        composable(BottomTab.Search.route) {
            SearchScreen(
                onSongClick = onSongPlay,
                onCollectionPlay = onCollectionPlay,
                onCollectionPlayAt = onCollectionPlayAt,
                onPlaylistClick = { navController.navigate(NavRoute.PlaylistDetail.createRoute(it)) },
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
                onOnlinePlaylistClick = { navController.navigate(NavRoute.OnlinePlaylist.createRoute(it)) },
                onOnlineCollectionClick = { kind, key ->
                    navController.navigate(NavRoute.OnlineCollection.createRoute(kind.name, key))
                },
                onManageOnline = { navController.navigate(NavRoute.OnlineLibrary.route) },
                onNavigateDuplicates = { navController.navigate(NavRoute.Duplicates.route) },
                onTrackMoreClick = onTrackMoreClick
            )
        }

        composable(NavRoute.LegacyOnline.route) {
            OnlineScreen(onSongClick = onSongPlay, onCollectionPlay = onCollectionPlay, onCollectionPlayAt = onCollectionPlayAt, onSettings = { navController.navigate(NavRoute.Settings.route) })
        }

        composable(NavRoute.OnlineLibrary.route) {
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                initialPage = OnlinePage.PLAYLISTS, onExit = { navController.popBackStack() })
        }

        composable(NavRoute.OnlinePlaylist.route) { entry ->
            val id = entry.arguments?.getString("playlistId") ?: return@composable
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                initialPage = OnlinePage.PLAYLISTS, initialPlaylistId = id,
                onExit = { navController.popBackStack() })
        }

        composable(NavRoute.OnlineCollection.route) { entry ->
            val key = entry.arguments?.getString("collectionKey") ?: return@composable
            val kind = CollectionKind.entries.firstOrNull { it.name == entry.arguments?.getString("kind") }
                ?: return@composable
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                initialCollection = kind to key, onExit = { navController.popBackStack() })
        }

        composable(BottomTab.Insights.route) {
            var insightsFilter by rememberSaveable { mutableStateOf(InsightsSourceFilter.BOTH) }
            val sourceState = rememberSaveableStateHolder()
            val onlineAccent = insightsFilter == InsightsSourceFilter.ONLINE
            val accent = harmonyAccent(onlineAccent)
            HarmonyAccentScope(online = onlineAccent) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        InsightsSourceFilter.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = insightsFilter == option,
                                onClick = { insightsFilter = option },
                                shape = SegmentedButtonDefaults.itemShape(index, InsightsSourceFilter.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = accent,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) { Text(option.label, maxLines = 1) }
                        }
                    }
                    if (insightsFilter != InsightsSourceFilter.BOTH) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            androidx.compose.material3.FilledTonalButton(
                                onClick = { navController.navigate(NavRoute.RecapStudio.createRoute(insightsFilter.name)) }
                            ) { Text("Create Recap") }
                        }
                    }
                    sourceState.SaveableStateProvider(insightsFilter.name) {
                        when (insightsFilter) {
                            InsightsSourceFilter.OFFLINE -> InsightsScreen(applyStatusBarPadding = false)
                            InsightsSourceFilter.ONLINE -> com.example.laya.ui.online.OnlineInsightsHost(
                                onSongClick = onSongPlay,
                                onCollectionPlay = onCollectionPlay
                            )
                            InsightsSourceFilter.BOTH -> UnifiedInsightsScreen(
                                onCreateRecap = { navController.navigate(NavRoute.RecapStudio.createRoute(InsightsSourceFilter.BOTH.name)) }
                            )
                        }
                    }
                }
            }
        }

        composable(NavRoute.RecapStudio.route) { entry ->
            val srcName = entry.arguments?.getString("source")
            val initialSource = InsightsSourceFilter.entries.firstOrNull { it.name == srcName }
                ?: InsightsSourceFilter.BOTH
            com.example.laya.ui.insights.RecapStudioScreen(
                initialSource = initialSource,
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(NavRoute.Settings.route) {
            SettingsScreen(
                onBackClick = { navController.popBackStack() },
                onOpenSoundStudio = { navController.navigate(NavRoute.SoundStudio.route) },
                onNavigateIconAudit = if (BuildConfig.DEBUG) {
                    { navController.navigate(NavRoute.IconAudit.route) }
                } else null
            )
        }

        composable(NavRoute.SoundStudio.route) {
            val audioSession by equalizer.session.collectAsState()
            SoundStudioScreen(
                soundStudioManager = soundStudioManager,
                audioProcessor = audioProcessor,
                audioSessionId = audioSession,
                onBackClick = { navController.popBackStack() }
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
                onCollectionPlayAt = onCollectionPlayAt,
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
                onCollectionPlayAt = onCollectionPlayAt,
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
                onCollectionPlayAt = onCollectionPlayAt,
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
                onCollectionPlayAt = onCollectionPlayAt,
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
                onCollectionPlayAt = onCollectionPlayAt,
                onTrackMoreClick = onTrackMoreClick,
                onAlbumClick = { nextKey ->
                    navController.navigate(NavRoute.AlbumDetail.createRoute(nextKey))
                }
            )
        }
    }
}
