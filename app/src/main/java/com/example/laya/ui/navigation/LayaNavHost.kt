package com.example.laya.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
    onQueuePlaylist: ((List<Song>) -> Unit)? = null,
    homeRootReset: Int = 0,
    searchRootReset: Int = 0,
    modifier: Modifier = Modifier
) {
    val currentHomeSource = rememberUpdatedState(homeSource)
    val changeHomeSource = rememberUpdatedState(onHomeSourceChange)
    val reducedMotion = LocalReducedMotion.current
    val enterAnim = tween<Float>(if (reducedMotion) 0 else 150)
    val exitAnim = tween<Float>(if (reducedMotion) 0 else 120)
    val playlistRoutes = setOf(NavRoute.PlaylistDetail.route, NavRoute.OnlinePlaylist.route)
    NavHost(
        navController = navController,
        startDestination = BottomTab.Home.route,
        enterTransition = { if (targetState.destination.route in playlistRoutes || targetState.arguments?.getString("highlight") != null) EnterTransition.None else fadeIn(enterAnim) },
        exitTransition = { if (targetState.destination.route in playlistRoutes || targetState.arguments?.getString("highlight") != null) ExitTransition.None else fadeOut(exitAnim) },
        popEnterTransition = { if (initialState.destination.route in playlistRoutes || initialState.arguments?.getString("highlight") != null) EnterTransition.None else fadeIn(enterAnim) },
        popExitTransition = { if (initialState.destination.route in playlistRoutes || initialState.arguments?.getString("highlight") != null) ExitTransition.None else fadeOut(exitAnim) },
        modifier = modifier.fillMaxSize()
    ) {
        composable(BottomTab.Home.route) {
            val source = currentHomeSource.value
            val sourceState = rememberSaveableStateHolder()
            val accent = harmonyAccent(source == HomeSource.ONLINE)
            HarmonyAccentScope(online = source == HomeSource.ONLINE) {
                com.example.laya.ui.theme.BrandHeader(Modifier.fillMaxSize().statusBarsPadding()) {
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
                                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                                onRecommendationMore = onTrackMoreClick,
                                onSongClick = onSongPlay,
                                onCollectionPlay = onCollectionPlay
                            )
                            HomeSource.ONLINE -> OnlineScreen(
                                onSongClick = onSongPlay,
                                onCollectionPlay = onCollectionPlay,
                                onCollectionPlayAt = onCollectionPlayAt,
                                onSettings = { navController.navigate(NavRoute.Settings.route) },
                                applyStatusBarPadding = false,
                                rootReset = homeRootReset,
                                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                                onRecommendationMore = onTrackMoreClick,
                                onOpenPlaylistDetail = { navController.navigate(NavRoute.OnlinePlaylist.createRoute(it)) }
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
                onTrackMoreClick = onTrackMoreClick,
                rootReset = searchRootReset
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
            OnlineScreen(onSongClick = onSongPlay, onCollectionPlay = onCollectionPlay, onCollectionPlayAt = onCollectionPlayAt, onSettings = { navController.navigate(NavRoute.Settings.route) },
                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                onRecommendationMore = onTrackMoreClick)
        }

        composable(NavRoute.OnlineLibrary.route) {
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                onRecommendationMore = onTrackMoreClick,
                initialPage = OnlinePage.PLAYLISTS, onOpenPlaylistDetail = { navController.navigate(NavRoute.OnlinePlaylist.createRoute(it)) }, onExit = { navController.popBackStack() })
        }

        composable(NavRoute.OnlinePlaylist.route) { entry ->
            val id = entry.arguments?.getString("playlistId") ?: return@composable
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                onRecommendationMore = onTrackMoreClick,
                initialPage = OnlinePage.PLAYLISTS, initialPlaylistId = id,
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                onExit = { navController.popBackStack() })
        }

        composable(NavRoute.OnlineCollection.route,
            arguments = listOf(navArgument("highlight") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { entry ->
            val key = entry.arguments?.getString("collectionKey") ?: return@composable
            val kind = CollectionKind.entries.firstOrNull { it.name == entry.arguments?.getString("kind") }
                ?: return@composable
            OnlineScreen(onSongPlay, onCollectionPlay, { navController.navigate(NavRoute.Settings.route) },
                onCollectionPlayAt = onCollectionPlayAt,
                onRecommendationAlbum = { navController.navigate(recommendationAlbumRoute(it)) { launchSingleTop = true } },
                onRecommendationMore = onTrackMoreClick,
                initialCollection = kind to key, highlightedTrackKey = entry.arguments?.getString("highlight"),
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                onExit = { navController.popBackStack() })
        }

        composable(BottomTab.Insights.route) {
            var insightsFilter by rememberSaveable { mutableStateOf(InsightsSourceFilter.BOTH) }
            val onlineAccent = insightsFilter == InsightsSourceFilter.ONLINE
            val accent = harmonyAccent(onlineAccent)
            HarmonyAccentScope(online = onlineAccent) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    UnifiedInsightsScreen(
                        sourceFilter = insightsFilter,
                        onSourceChange = { insightsFilter = it },
                        onRankedClick = { section, item ->
                            item.representativeSong?.let { song ->
                                when (section) {
                                    "Top songs" -> if (song.isAvailable) onSongPlay(song)
                                    "Top albums" -> {
                                        if (song.isOnline) {
                                            val title = song.album.trim().lowercase(java.util.Locale.ROOT)
                                            val key = song.catalogueAlbumId?.let { "album:$it" }
                                                ?: "legacy:${title.length}:$title:${song.artworkUri.orEmpty()}"
                                            navController.navigate(NavRoute.OnlineCollection.createRoute(CollectionKind.ALBUM.name, key))
                                        } else navController.navigate(NavRoute.AlbumDetail.createRoute(
                                            com.example.laya.domain.model.Album.generateKey(song.albumId, song.album, song.artist)))
                                    }
                                    "Top artists" -> {
                                        if (song.isOnline) {
                                            val name = song.artist.trim().lowercase(java.util.Locale.ROOT)
                                            val key = song.catalogueArtistId?.let { "artist:$it" } ?: "legacy-artist:${name.length}:$name"
                                            navController.navigate(NavRoute.OnlineCollection.createRoute(CollectionKind.ARTIST.name, key))
                                        } else {
                                            val credit = com.example.laya.domain.parser.ArtistCreditParser.parse(song.artist, song.title)
                                                .firstOrNull { com.example.laya.playback.player.catalogText(it.name) == item.key }
                                            credit?.let { navController.navigate(NavRoute.ArtistDetail.createRoute(it.key)) }
                                        }
                                    }
                                }
                            }
                        },
                        onRecapPeriod = { start, end ->
                            navController.currentBackStackEntry?.savedStateHandle?.set("rewindStart", start.toString())
                            navController.currentBackStackEntry?.savedStateHandle?.set("rewindEnd", end.toString())
                            navController.navigate(NavRoute.RecapStudio.createRoute(insightsFilter.name))
                        }
                    )
                }
            }
        }

        composable(NavRoute.RecapStudio.route) { entry ->
            val srcName = entry.arguments?.getString("source")
            val initialSource = InsightsSourceFilter.entries.firstOrNull { it.name == srcName }
                ?: InsightsSourceFilter.BOTH
            com.example.laya.ui.insights.RecapStudioScreen(
                initialSource = initialSource,
                initialDates = navController.previousBackStackEntry?.savedStateHandle?.let { handle ->
                    val start = handle.get<String>("rewindStart")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                    val end = handle.get<String>("rewindEnd")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                    if (start != null && end != null) start to end else null
                },
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(NavRoute.Settings.route) {
            SettingsScreen(
                onBackClick = { navController.popBackStack() },
                onOpenSoundStudio = { navController.navigate(NavRoute.SoundStudio.route) },
                onOpenInsights = { navController.navigate(BottomTab.Insights.route) },
                onOpenLibrary = { navController.navigate(BottomTab.Library.route) },
                onOpenOnlinePlaylists = { navController.navigate(NavRoute.OnlineLibrary.route) },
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
            arguments = listOf(navArgument("albumKey") { type = NavType.StringType },
                navArgument("highlight") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { backStackEntry ->
            val encodedKey = backStackEntry.arguments?.getString("albumKey") ?: ""
            val albumKey = runCatching { URLDecoder.decode(encodedKey, "UTF-8") }.getOrDefault(encodedKey)
            DetailScreen(
                type = DetailType.AlbumDetail(albumKey),
                highlightedTrackKey = backStackEntry.arguments?.getString("highlight"),
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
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
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                onBackClick = { navController.popBackStack() },
                onSongClick = onSongPlay,
                onPlayAll = onCollectionPlay,
                onShuffleAll = onCollectionPlay,
                onCollectionPlayAt = onCollectionPlayAt,
                onTrackMoreClick = onTrackMoreClick,
                onQueuePlaylist = onQueuePlaylist,
                onFindSongs = { navController.navigate(BottomTab.Search.route) },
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
