package com.example.laya

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.repository.LyricsRepository
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.PlaylistRepository
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.AudioMetadataExtractor
import com.example.laya.playback.download.LayaDownloadManager
import com.example.laya.playback.player.LayaPlayerManager
import com.example.laya.playback.player.SleepTimerMode
import com.example.laya.ui.common.AddToPlaylistDialog
import com.example.laya.ui.common.SongInfoDialog
import com.example.laya.ui.common.TrackMenuSheet
import com.example.laya.ui.lyrics.LyricsParser
import com.example.laya.ui.navigation.BottomTab
import com.example.laya.ui.navigation.LayaBottomNavBar
import com.example.laya.ui.navigation.LayaNavHost
import com.example.laya.ui.navigation.NavRoute
import com.example.laya.ui.player.MiniPlayer
import com.example.laya.ui.player.NowPlayingSheet
import com.example.laya.ui.theme.LayaTheme
import com.example.laya.ui.theme.ThemeConfig
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playerManager: LayaPlayerManager

    @Inject
    lateinit var preferenceManager: PreferenceManager

    @Inject
    lateinit var musicRepository: MusicRepository

    @Inject
    lateinit var playlistRepository: PlaylistRepository

    @Inject
    lateinit var lyricsRepository: LyricsRepository

    @Inject
    lateinit var audioMetadataExtractor: AudioMetadataExtractor

    @Inject
    lateinit var downloadManager: LayaDownloadManager

    private var activeTargetSongForLyrics: Song? = null
    private var pendingSongForPlaylist: Song? = null

    // OpenDocument SAF launcher for Lyrics (.lrc / .txt)
    private val pickLyricsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { handleLyricsFileSelected(it) }
    }

    // Permission launcher
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (audioGranted) {
            lifecycleScope.launch {
                refreshLocalLibrary()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val launchStartTime = System.currentTimeMillis()
        var isUiReady = false
        splashScreen.setKeepOnScreenCondition {
            !isUiReady && (System.currentTimeMillis() - launchStartTime < 1000L)
        }

        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        checkAndRequestPermissions()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                musicRepository.libraryChanges().collect { refreshLocalLibrary() }
            }
        }

        setContent {
            isUiReady = true
            val prefs by preferenceManager.preferencesFlow.collectAsState(initial = AppPreferences())
            val themeConfig = remember(prefs.themeMode, prefs.accentColor, prefs.reducedMotion) {
                ThemeConfig(
                    themeMode = prefs.themeMode,
                    accentColor = prefs.accentColor,
                    reducedMotion = prefs.reducedMotion
                )
            }

            LayaTheme(config = themeConfig) {
                MainContent(prefs = prefs)
            }
        }
    }

    @Composable
    private fun MainContent(prefs: AppPreferences) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route

        val scope = rememberCoroutineScope()

        val currentSong by playerManager.currentSong.collectAsState()
        val isPlaying by playerManager.isPlaying.collectAsState()
        val isBuffering by playerManager.isBuffering.collectAsState()
        val bitrateById by playerManager.confirmedBitrates.collectAsState()
        val offlineQueue by playerManager.queueManager.offlineQueue.collectAsState()
        val onlineBitrate = currentSong?.takeIf { it.isOnline }?.stableSongKey?.substringAfter(':')
            ?.let(bitrateById::get)
        val repeatMode by playerManager.repeatMode.collectAsState()
        val isShuffle by playerManager.isShuffle.collectAsState()
        val playbackSpeed by playerManager.playbackSpeed.collectAsState()

        val priorityQueue by playerManager.queueManager.priorityQueue.collectAsState()
        val baseQueue by playerManager.queueManager.baseQueue.collectAsState()
        val autoplayQueue by playerManager.queueManager.autoplayQueue.collectAsState()
        val userQueueEntries by playerManager.queueManager.userQueueEntries.collectAsState()
        val contextQueueEntries by playerManager.queueManager.contextQueueEntries.collectAsState()
        val autoplayQueueEntries by playerManager.queueManager.autoplayQueueEntries.collectAsState()
        val contextSourceTitle by playerManager.queueManager.contextSourceTitle.collectAsState()
        val isAutoplayEnabled by playerManager.queueManager.isAutoplayEnabled.collectAsState()
        val history by playerManager.queueManager.history.collectAsState()

        val playlists by playlistRepository.getAllPlaylists().collectAsState(initial = emptyList())

        val snackbarHostState = remember { SnackbarHostState() }
        val playbackFailure by playerManager.queueManager.playbackFailure.collectAsState()
        LaunchedEffect(playbackFailure) {
            playbackFailure?.let { failure ->
                val result = snackbarHostState.showSnackbar(failure.message, actionLabel = "Retry", withDismissAction = true)
                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    playerManager.retryPlayback()
                }
            }
        }
        var isNowPlayingExpanded by remember { mutableStateOf(false) }
        var nowPlayingInitialPage by remember { mutableIntStateOf(0) }
        val hiddenOfflineTracks by playerManager.queueManager.hiddenOfflineTracks.collectAsState(initial = emptySet())
        var selectedTrackForMenu by remember { mutableStateOf<Song?>(null) }
        var showAddToPlaylistDialog by remember { mutableStateOf(false) }
        var showSongInfoDialogForTrack by remember { mutableStateOf<Song?>(null) }

        // Observe lyrics for current song
        var currentSongLyrics by remember { mutableStateOf<Lyrics?>(null) }
        LaunchedEffect(currentSong?.stableSongKey) {
            currentSong?.let { s ->
                lyricsRepository.getLyricsFlow(s.stableSongKey).collect {
                    currentSongLyrics = it
                }
            } ?: run { currentSongLyrics = null }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                val isDetailOrSettings = currentRoute?.startsWith("album/") == true ||
                        currentRoute?.startsWith("artist/") == true ||
                        currentRoute?.startsWith("playlist/") == true ||
                        currentRoute?.startsWith("genre/") == true ||
                        currentRoute?.startsWith("folder/") == true ||
                        currentRoute == NavRoute.Settings.route ||
                        currentRoute == NavRoute.Duplicates.route

                if (!isNowPlayingExpanded) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Persistent Mini Player above tab bar
                        MiniPlayer(
                            song = currentSong,
                            isBuffering = isBuffering && currentSong?.isOnline == true,
                            isPlaying = isPlaying,
                            position = playerManager.currentPositionMs,
                            duration = playerManager.durationMs,
                            onExpand = {
                                nowPlayingInitialPage = 0
                                isNowPlayingExpanded = true
                            },
                            onPlayPause = { playerManager.togglePlayPause() },
                            onSkipNext = { playerManager.skipNext() },
                            onSkipPrevious = { playerManager.skipPrevious() },
                            onToggleLike = {
                                scope.launch { playerManager.toggleLikeCurrent() }
                            },
                            onQueueClick = {
                                nowPlayingInitialPage = 2
                                isNowPlayingExpanded = true
                            }
                        )

                        // Bottom Navigation Bar
                        if (!isDetailOrSettings) {
                            LayaBottomNavBar(
                                currentRoute = currentRoute,
                                onTabSelected = { tab ->
                                    if (currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo(BottomTab.Home.route) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                // Main navigation content respecting Scaffold insets
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    LayaNavHost(
                        navController = navController,
                        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 960.dp),
                        onResumeOffline = { playerManager.resumeMode(online = false) }.takeIf {
                            offlineQueue.currentItem != null && currentSong?.isOnline == true
                        },
                        onSongPlay = playerManager::playSong,
                        onCollectionPlay = playerManager::playCollection,
                        onTrackMoreClick = { song ->
                            selectedTrackForMenu = song.takeUnless { it.isOnline }
                        }
                    )
                }

                // Full-screen 3-page Now Playing Sheet (fully opaque, spans edge-to-edge)
                NowPlayingSheet(
                    visible = isNowPlayingExpanded,
                    song = currentSong,
                    isBuffering = isBuffering && currentSong?.isOnline == true,
                    onlineBitrate = onlineBitrate,
                    artworkTintEnabled = prefs.artworkColorTint,
                    bufferedPosition = playerManager.bufferedPosition,
                    isPlaying = isPlaying,
                    position = playerManager.currentPositionMs,
                    duration = playerManager.durationMs,
                    repeatMode = repeatMode,
                    isShuffle = isShuffle,
                    playbackSpeed = playbackSpeed,
                    playerLayout = prefs.playerLayout,
                    equalizer = playerManager.equalizerManager,
                    lyrics = currentSongLyrics,
                    priorityQueue = priorityQueue,
                    baseQueue = baseQueue,
                    autoplayQueue = autoplayQueue,
                    userQueueEntries = userQueueEntries,
                    contextQueueEntries = contextQueueEntries,
                    autoplayQueueEntries = autoplayQueueEntries,
                    contextSourceTitle = contextSourceTitle,
                    isAutoplayEnabled = isAutoplayEnabled,
                    history = history,
                    audioMetadataExtractor = audioMetadataExtractor,
                    initialPage = nowPlayingInitialPage,
                    onCollapse = { isNowPlayingExpanded = false },
                    onPlayPause = { playerManager.togglePlayPause() },
                    onSkipNext = { playerManager.skipNext() },
                    onSkipPrevious = { playerManager.skipPrevious() },
                    onSeekTo = { playerManager.seekTo(it) },
                    onToggleLike = { scope.launch { playerManager.toggleLikeCurrent() } },
                    onToggleQueueLike = { song -> scope.launch { playerManager.toggleLike(song.stableSongKey) } },
                    onToggleShuffle = { playerManager.toggleShuffle() },
                    onCycleRepeat = { playerManager.cycleRepeatMode() },
                    onToggleAutoplay = { playerManager.queueManager.toggleAutoplay() },
                    onStartOnlineRadio = { song -> playerManager.startOnlineRadio(listOf(song), song.title) },
                    onHideOnlineTrack = playerManager.queueManager::hideOnlineTrack,
                    onRefreshRecommendations = { playerManager.queueManager.refreshRecommendations() },
                    onClearRecommendations = { playerManager.queueManager.clearRecommendations() },
                    onExcludeRecommendation = { song, byArtist ->
                        if (song.isOnline) playerManager.queueManager.hideOnlineTrack(song)
                        else playerManager.queueManager.excludeRecommendation(song, byArtist)
                    },
                    onSpeedChange = { playerManager.setPlaybackSpeed(it) },
                    onLayoutChange = { scope.launch { preferenceManager.setPlayerLayout(it) } },
                    onSleepTimerMinutes = { mins ->
                        playerManager.sleepTimerManager.startTimerMinutes(mins, playerManager::pausePlayback)
                    },
                    onSleepTimerEndOfSong = { playerManager.sleepTimerManager.setEndOfSongMode() },
                    onSleepTimerCancel = { playerManager.sleepTimerManager.cancel() },
                    onAddLyricsClick = {
                        activeTargetSongForLyrics = currentSong
                        pickLyricsLauncher.launch(arrayOf("*/*"))
                    },
                    onLyricsOffsetChange = { offset ->
                        currentSong?.let { s ->
                            scope.launch {
                                lyricsRepository.updateOffset(s.stableSongKey, offset)
                            }
                        }
                    },
                    onJumpToSong = { playerManager.queueManager.jumpToSong(it) },
                    onJumpToQueueId = { playerManager.queueManager.jumpTo(it) },
                    onRemovePriority = { playerManager.queueManager.removePriority(it) },
                    onRemoveBase = { playerManager.queueManager.removeBase(it) },
                    onRemoveQueueId = { playerManager.queueManager.remove(it) },
                    onReorderQueue = { section, from, to ->
                        playerManager.queueManager.reorderWithinSection(section, from, to)
                    },
                    onPlayNextSong = { song ->
                        playerManager.queueManager.playNext(song)
                        scope.launch { snackbarHostState.showSnackbar("Playing next") }
                    },
                    onAddToQueueSong = { song ->
                        playerManager.queueManager.addToQueue(song)
                        scope.launch { snackbarHostState.showSnackbar("Added to queue") }
                    },
                    onGoToAlbum = { song ->
                        val albumKey = Album.generateKey(song.albumId, song.album, song.artist)
                        navController.navigate(NavRoute.AlbumDetail.createRoute(albumKey))
                    },
                    onGoToArtist = { song ->
                        val artistKey = if (song.artistId > 0) "id_${song.artistId}" else song.artist.trim().lowercase()
                        navController.navigate(NavRoute.ArtistDetail.createRoute(artistKey))
                    },
                    onClearQueue = { playerManager.queueManager.clearQueue() },
                    onSaveQueueAsPlaylist = {
                        val online = currentSong?.isOnline == true
                        val local = (priorityQueue + baseQueue).filterNot { it.isOnline }
                        scope.launch {
                            try {
                                if (online) {
                                    if (playerManager.queueManager.saveOnlineQueueAsPlaylist()) {
                                        snackbarHostState.showSnackbar("Queue saved to Online playlists")
                                    }
                                } else if (local.isNotEmpty()) {
                                    val id = playlistRepository.createPlaylist("Saved Queue ${System.currentTimeMillis() % 1000}")
                                    playlistRepository.reorderPlaylist(id, local.map { it.stableSongKey })
                                    snackbarHostState.showSnackbar("Queue saved as a playlist")
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar("Couldn't save the queue")
                            }
                        }
                    },
                    onTrackMoreClick = { song ->
                        selectedTrackForMenu = song.takeUnless { it.isOnline }
                    }
                )

                // Universal Track Context Menu Sheet (3-dot or long-press everywhere)
                TrackMenuSheet(
                    song = selectedTrackForMenu,
                    onDismiss = { selectedTrackForMenu = null },
                    onPlayNext = {
                        selectedTrackForMenu?.let {
                            playerManager.queueManager.playNext(it)
                            scope.launch { snackbarHostState.showSnackbar("Playing next") }
                        }
                    },
                    onAddToQueue = {
                        selectedTrackForMenu?.let {
                            playerManager.queueManager.addToQueue(it)
                            scope.launch { snackbarHostState.showSnackbar("Added to queue") }
                        }
                    },
                    onToggleLike = {
                        selectedTrackForMenu?.let { s ->
                            scope.launch { musicRepository.toggleLike(s.stableSongKey) }
                        }
                    },
                    onAddToPlaylist = {
                        pendingSongForPlaylist = selectedTrackForMenu
                        showAddToPlaylistDialog = true
                    },
                    onGoToAlbum = { album ->
                        val albumKey = selectedTrackForMenu?.let { s ->
                            Album.generateKey(s.albumId, s.album, s.artist)
                        } ?: Album.generateKey(0, album, "")
                        navController.navigate(NavRoute.AlbumDetail.createRoute(albumKey))
                    },
                    onGoToArtist = { artist ->
                        val artistKey = selectedTrackForMenu?.let { s ->
                            if (s.artistId > 0) "id_${s.artistId}" else s.artist.trim().lowercase()
                        } ?: artist.trim().lowercase()
                        navController.navigate(NavRoute.ArtistDetail.createRoute(artistKey))
                    },
                    onAddLyrics = {
                        activeTargetSongForLyrics = selectedTrackForMenu
                        pickLyricsLauncher.launch(arrayOf("*/*"))
                    },
                    onRemoveLyrics = {
                        selectedTrackForMenu?.let { s ->
                            scope.launch {
                                lyricsRepository.deleteLyrics(s.stableSongKey)
                                Toast.makeText(this@MainActivity, "Lyrics removed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDownload = {
                        selectedTrackForMenu?.let { s ->
                            downloadManager.startDownload(s)
                            Toast.makeText(this@MainActivity, "Downloading track...", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onShowSongInfo = {
                        showSongInfoDialogForTrack = selectedTrackForMenu
                    },
                    onRestoreRecommendation = selectedTrackForMenu
                        ?.takeIf { it.stableSongKey in hiddenOfflineTracks }
                        ?.let { song -> { playerManager.queueManager.restoreOfflineRecommendation(song) } }
                )

                // Add to Playlist Dialog
                if (showAddToPlaylistDialog && pendingSongForPlaylist != null) {
                    AddToPlaylistDialog(
                        song = pendingSongForPlaylist,
                        playlists = playlists,
                        onDismiss = {
                            showAddToPlaylistDialog = false
                            pendingSongForPlaylist = null
                        },
                        onPlaylistSelected = { plId ->
                            pendingSongForPlaylist?.let { s ->
                                scope.launch {
                                    playlistRepository.addSongToPlaylist(plId, s.stableSongKey)
                                    Toast.makeText(this@MainActivity, "Added to playlist", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onCreateNewPlaylist = { name ->
                            pendingSongForPlaylist?.let { s ->
                                scope.launch {
                                    val newId = playlistRepository.createPlaylist(name)
                                    playlistRepository.addSongToPlaylist(newId, s.stableSongKey)
                                    Toast.makeText(this@MainActivity, "Created playlist and added song", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }

                // Song Info Dialog from context menu
                if (showSongInfoDialogForTrack != null) {
                    SongInfoDialog(
                        song = showSongInfoDialogForTrack,
                        extractor = audioMetadataExtractor,
                        onDismiss = { showSongInfoDialogForTrack = null }
                    )
                }
            }
        }
    }

    private fun handleLyricsFileSelected(uri: Uri) {
        val song = activeTargetSongForLyrics ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // Get display name to validate extension
                var fileName = ""
                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1 && cursor.moveToFirst()) {
                        fileName = cursor.getString(nameIdx) ?: ""
                    }
                }

                val ext = fileName.substringAfterLast('.', "").lowercase()
                if (ext != "lrc" && ext != "txt") {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "Unsupported file format. Please pick a .lrc or .txt file.", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }

                contentResolver.openInputStream(uri)?.use { inputStream ->
                    val text = LyricsParser.readStringWithEncodingDetection(inputStream)
                    val isLrc = ext == "lrc"
                    lyricsRepository.saveLyrics(song.stableSongKey, text, isLrc)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "Lyrics added for \"${song.title}\"", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Failed to read lyrics: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    private suspend fun refreshLocalLibrary() {
        try {
            musicRepository.rescanLibrary()
        } catch (failure: android.database.SQLException) {
            android.util.Log.w("LayaLibrary", "Could not refresh local library: ${failure.javaClass.simpleName}")
        }
    }

    override fun onStart() {
        super.onStart()
        playerManager.connect()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) playerManager.disconnect()
        super.onDestroy()
    }
}
