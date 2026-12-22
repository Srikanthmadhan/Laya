package com.example.laya.ui.online

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Button
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.example.laya.ui.common.ArtworkImage
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.laya.data.remote.ArtistDiscographyKind
import com.example.laya.data.remote.LayaCataloguePlaylist
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.OnlineDownloadRecord
import com.example.laya.playback.download.OnlineDownloadStatus
import com.example.laya.playback.player.catalogText
import com.example.laya.playlistmigration.ImportPhase
import com.example.laya.ui.common.ResonanceExplanationDialog
import com.example.laya.ui.common.TrackDownloadButton
import com.example.laya.ui.common.TrackRow
import com.example.laya.ui.common.onlineDownloadsContent
import java.util.Locale

internal enum class OnlinePage(val label: String) {
    HOME("For you"), SEARCH("Search"), LIBRARY("Library"), PLAYLISTS("Playlists")
}

private enum class SearchSource(val label: String) {
    ALL("All"), ONLINE("Online"), DEVICE("Offline")
}

private enum class PlaylistSort(val label: String) {
    ADDED("Recently added"), PLAYED("Recently played"), NAME("A-Z")
}

private enum class LibraryFilter(val label: String) {
    FAVOURITES("Favourites"), DOWNLOADS("Downloads"), HISTORY("History")
}

private data class HomeCollectionsSnapshot(
    val recent: List<Song>,
    val recentlyPlayedAlbums: List<OnlineCollection>,
    val frequentArtists: List<OnlineCollection>,
    val frequentAlbums: List<OnlineCollection>,
    val favouriteArtists: List<OnlineCollection>,
    val recommended: List<Song>
)

@Composable
internal fun OnlineInsightsHost(
    onSongClick: (Song) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    viewModel: OnlineViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val message by viewModel.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.dismissMessage() }
    }
    Box(modifier.fillMaxSize()) {
        OnlineInsightsScreen(
            listState,
            viewModel::insights,
            onSongClick,
            onCollectionPlay,
            viewModel::radio,
            onSave = viewModel::savePlaylist
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
internal fun OnlineScreen(
    onSongClick: (Song) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    onSettings: () -> Unit,
    viewModel: OnlineViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    applyStatusBarPadding: Boolean = true,
    initialPage: OnlinePage = OnlinePage.HOME,
    initialPlaylistId: String? = null,
    initialCollection: Pair<CollectionKind, String>? = null,
    onExit: (() -> Unit)? = null,
    showSectionTabs: Boolean = true,
    onOpenPlaylistDetail: ((String) -> Unit)? = null,
    onRecommendationAlbum: (Song) -> Unit = {},
    onRecommendationMore: (Song) -> Unit = {},
    highlightedTrackKey: String? = null,
    rootReset: Int = 0,
    onCollectionPlayAt: (List<Song>, Int, String, Boolean?) -> Unit = { songs, startIndex, title, _ ->
        onCollectionPlay(songs.drop(startIndex), title)
    }
) {
    val playlistGridColumns = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 650) 4 else 2
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val migration: PlaylistMigrationViewModel = hiltViewModel()
    var addPlaylistOpen by rememberSaveable { mutableStateOf(false) }
    var importOpen by rememberSaveable { mutableStateOf(false) }
    var insightsOpen by rememberSaveable { mutableStateOf(false) }
    var reviewImportId by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistGrid by rememberSaveable { mutableStateOf(true) }
    var playlistMenuOpen by remember { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val discovery by viewModel.discoveryShelves.collectAsStateWithLifecycle()
    val playlistSuggestions by viewModel.playlistSuggestions.collectAsStateWithLifecycle()
    var source by rememberSaveable { mutableStateOf(SearchSource.ALL) }
    var selectSearchTracks by rememberSaveable { mutableStateOf(false) }
    var selectedSearch by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batchSongKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var playlistSort by rememberSaveable { mutableStateOf(PlaylistSort.ADDED) }
    var playlistSearchQuery by rememberSaveable { mutableStateOf("") }
    var playlistId by rememberSaveable { mutableStateOf(initialPlaylistId) }
    var playlistQuery by rememberSaveable(playlistId) { mutableStateOf("") }
    var playlistTrackSort by rememberSaveable(playlistId) { mutableStateOf(com.example.laya.ui.common.PlaylistSort.ORIGINAL) }
    var editingTracks by rememberSaveable(playlistId) { mutableStateOf(false) }
    var selectedTracks by remember(playlistId) { mutableStateOf<Set<String>>(emptySet()) }
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val currentSong by viewModel.currentSong.collectAsStateWithLifecycle()
    val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by viewModel.wifiOnlyDownloads.collectAsStateWithLifecycle()
    var selectingDownloads by rememberSaveable { mutableStateOf(false) }
    var selectedDownloadKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var targetSong by remember { mutableStateOf<Song?>(null) }
    var infoSong by remember { mutableStateOf<Song?>(null) }
    var whySong by remember { mutableStateOf<Song?>(null) }
    var nameDialog by remember { mutableStateOf(false) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.FAVOURITES) }
    var collectionKey by rememberSaveable { mutableStateOf(initialCollection?.second) }
    var collectionKind by rememberSaveable { mutableStateOf(initialCollection?.first ?: CollectionKind.ALBUM) }
    var handledReset by rememberSaveable { mutableStateOf(rootReset) }
    LaunchedEffect(rootReset) {
        if (handledReset != rootReset) {
            handledReset = rootReset
            page = initialPage
            collectionKey = initialCollection?.second
            playlistId = initialPlaylistId
        }
    }
    var artistSongQuery by rememberSaveable(collectionKey) { mutableStateOf("") }
    var showAllTopSongs by rememberSaveable(collectionKey) { mutableStateOf(false) }
    var discographyFilter by rememberSaveable(collectionKey) { mutableStateOf<ArtistDiscographyKind?>(null) }
    var activeCataloguePlaylist by remember { mutableStateOf<LayaCataloguePlaylist?>(null) }
    val importHistory by migration.history.collectAsStateWithLifecycle()
    val importedPlaylistIds = remember(importHistory) {
        importHistory.filter { it.phase in setOf(ImportPhase.SAVED, ImportPhase.READY, ImportPhase.RUNNING, ImportPhase.PAUSED) }
            .mapTo(mutableSetOf()) { it.playlistId }
    }
    val albums = remember(library, state.songs, state.albums) {
        catalogueCollections(knownCollections(library, state.songs, CollectionKind.ALBUM), state.albums)
    }
    val artists = remember(library, state.songs, state.artists) {
        artistCollections(knownCollections(library, state.songs, CollectionKind.ARTIST), state.artists)
    }
    val collection = (if (collectionKind == CollectionKind.ALBUM) albums else artists).firstOrNull { it.key == collectionKey }
        ?: collectionKey?.let { key ->
            when {
                collectionKind == CollectionKind.ARTIST && key.startsWith("artist:") ->
                    OnlineCollection(key, "Artist", "", null, emptyList(), CollectionKind.ARTIST, 0, artistId = key.removePrefix("artist:"))
                collectionKind == CollectionKind.ALBUM && key.startsWith("album:") ->
                    OnlineCollection(key, "Album", "", null, emptyList(), CollectionKind.ALBUM, 0, albumId = key.removePrefix("album:"))
                collectionKind == CollectionKind.ALBUM && key.startsWith("album-track:") ->
                    OnlineCollection(key, "Album", "", null, emptyList(), CollectionKind.ALBUM, 0,
                        seedTrackKey = key.removePrefix("album-track:"))
                collectionKind == CollectionKind.ALBUM -> albums.firstOrNull { item -> item.songs.any { song ->
                    val title = song.album.trim().lowercase(java.util.Locale.ROOT)
                    key == "legacy:${title.length}:$title:${song.artworkUri.orEmpty()}" ||
                        key == "${title.length}:$title${song.artist.trim().lowercase(java.util.Locale.ROOT)}"
                } }
                else -> null
            }
        }
    val (albumState, retryAlbum) = rememberAlbumCollection(collection, viewModel::fetchAlbum)
    val artistController = rememberArtistProfile(collection, viewModel::fetchArtist, viewModel::loadMoreArtistSongs)
    val displayedCollection = collection?.let { current ->
        albumState.details?.album?.let { album -> current.copy(title = album.title, subtitle = album.artist, artwork = album.artwork ?: current.artwork) } ?: current
    }
    val collectionSongs = if (collection?.kind == CollectionKind.ALBUM && albumState.loading) {
        emptyList()
    } else {
        albumState.songs(collection?.songs.orEmpty())
    }
    val playableCollectionSongs = collectionSongs.filter(Song::isAvailable)
    val playlist = library.playlists.firstOrNull { it.id == playlistId }
    var draftKeys by remember(playlistId) { mutableStateOf(playlist?.keys.orEmpty()) }
    LaunchedEffect(playlist?.keys) { draftKeys = playlist?.keys.orEmpty() }
    val playlistTracks = remember(playlist?.keys, library.tracks, library.favourites) {
        library.songs(playlist?.keys.orEmpty())
    }
    if (addPlaylistOpen) {
        AddOnlinePlaylistSheet(onClose = { addPlaylistOpen = false }, create = {
            addPlaylistOpen = false
            renameId = null
            nameDialog = true
        }, importFile = {
            addPlaylistOpen = false
            importOpen = true
        })
    }
    activeCataloguePlaylist?.let { catPlaylist ->
        CataloguePlaylistDialog(
            playlist = catPlaylist,
            fetchDetails = viewModel::fetchCataloguePlaylist,
            onDismiss = { activeCataloguePlaylist = null },
            onPlayAt = onCollectionPlayAt,
            onSaveToPlaylists = { title, songs -> viewModel.savePlaylist(title, songs) }
        )
    }
    if (importOpen) {
        val art = remember(library.playlists, library.tracks) {
            library.playlists.associate { it.id to library.songs(it.keys.take(4)) }
        }
        PlaylistImportPanel(onClose = { importOpen = false; reviewImportId = null }, onOpen = { id ->
            reviewImportId = null
            importOpen = false
            page = OnlinePage.PLAYLISTS
            if (onOpenPlaylistDetail != null) onOpenPlaylistDetail(id) else playlistId = id
        }, onPlay = onCollectionPlay, playlistArtwork = art, model = migration, reviewJobId = reviewImportId)
    }
    LaunchedEffect(playlist?.id, playlist?.keys) {
        if (playlist != null) viewModel.recommendForPlaylist(playlistTracks)
    }
    LaunchedEffect(state.query) { selectedSearch = emptySet() }
    val holder = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val message by viewModel.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.dismissMessage() }
    }
    val searching = page == OnlinePage.SEARCH && state.query.isNotBlank()
    val results = remember(state.songs, library.favourites) {
        val favourites = library.favourites.toSet()
        state.songs.map { it.copy(isLiked = it.stableSongKey in favourites) }
    }

    val searchCollections = remember(results, albums, artists, state.albums, state.artists) {
        val keys = results.mapTo(mutableSetOf(), Song::stableSongKey)
        val remoteArtistIds = state.artists.mapTo(mutableSetOf()) { it.id }
        val matchingArtists = artists.filter { entry ->
            entry.artistId in remoteArtistIds || entry.songs.any { it.stableSongKey in keys }
        }.take(12)
        val remoteIds = state.albums.map { it.id }.toSet()
        albums.filter { it.albumId in remoteIds || it.songs.any { song -> song.stableSongKey in keys } }.take(20) to matchingArtists
    }

    fun openCollection(entry: OnlineCollection) {
        collectionKind = entry.kind
        collectionKey = entry.key
    }

    if (insightsOpen && playlist != null) {
        PlaylistInsightsPanel(playlist.id, playlist.name, playlistTracks, library.listening,
            onClose = { insightsOpen = false }, onPlay = onCollectionPlay, model = migration,
            artwork = playlist.artwork, onReview = { id ->
                reviewImportId = id
                importOpen = true
            })
        return
    }
    fun goBack() {
        when {
            onExit != null && (initialPlaylistId != null && playlistId == initialPlaylistId ||
                initialCollection != null && collectionKey == initialCollection.second) -> onExit()
            collectionKey != null -> collectionKey = null
            playlistId != null -> playlistId = null
            page == initialPage && onExit != null -> onExit()
            onExit != null -> page = initialPage
            else -> page = initialPage
        }
    }
    androidx.activity.compose.BackHandler(onExit != null || playlistId != null || collectionKey != null || page != initialPage) {
        goBack()
    }

    val rowWithAction: @Composable (Song, Boolean, (() -> Unit)?) -> Unit = { song, editable, onPlayOverride ->
        val dlRecord = downloads[song.stableSongKey]
        OnlineSongRow(
            song = song,
            currentKey = currentSong?.stableSongKey,
            playing = playing,
            highlighted = song.stableSongKey == highlightedTrackKey,
            onPlay = {
                focus.clearFocus()
                if (onPlayOverride != null) onPlayOverride() else onSongClick(song)
            },
            downloadRecord = dlRecord,
            onDownloadAction = {
                when (dlRecord?.status) {
                    OnlineDownloadStatus.QUEUED, OnlineDownloadStatus.DOWNLOADING -> viewModel.cancelDownload(song.stableSongKey)
                    OnlineDownloadStatus.COMPLETED -> viewModel.deleteDownload(song.stableSongKey)
                    OnlineDownloadStatus.FAILED -> viewModel.retryDownload(song.stableSongKey)
                    null, OnlineDownloadStatus.CANCELLED -> viewModel.downloadSong(song)
                }
            }
        ) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { viewModel.playNext(song) })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { viewModel.addToQueue(song) })
            DropdownMenuItem(text = { Text(if (song.isLiked) "Remove favourite" else "Add to favourites") },
                onClick = { viewModel.favourite(song) })
            if (song.isDownloadPermitted()) {
                when (dlRecord?.status) {
                    OnlineDownloadStatus.QUEUED, OnlineDownloadStatus.DOWNLOADING -> {
                        DropdownMenuItem(text = { Text("Cancel download") }, onClick = { viewModel.cancelDownload(song.stableSongKey) })
                    }
                    OnlineDownloadStatus.COMPLETED -> {
                        DropdownMenuItem(text = { Text("Remove download") }, onClick = { viewModel.deleteDownload(song.stableSongKey) })
                    }
                    OnlineDownloadStatus.FAILED -> {
                        DropdownMenuItem(text = { Text("Retry download") }, onClick = { viewModel.retryDownload(song.stableSongKey) })
                    }
                    null, OnlineDownloadStatus.CANCELLED -> {
                        DropdownMenuItem(text = { Text("Download") }, onClick = { viewModel.downloadSong(song) })
                    }
                }
            }
            if (song.isOnline) {
                DropdownMenuItem(text = { Text("Start Radio") }, onClick = { viewModel.radio(listOf(song), song.title) })
                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { targetSong = song })
                DropdownMenuItem(text = { Text(if (song.stableSongKey in library.hidden) "Restore recommendations" else "Not interested") },
                    onClick = {
                        if (song.stableSongKey in library.hidden) viewModel.unhide(song.stableSongKey)
                        else viewModel.hide(song)
                    })
            }
            DropdownMenuItem(text = { Text("Song information") }, onClick = { infoSong = song })
            DropdownMenuItem(text = { Text("Why this song?") }, onClick = { whySong = song })
            if (editable && playlist != null) {
                val index = playlist.keys.indexOf(song.stableSongKey)
                DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0,
                    onClick = { viewModel.moveInPlaylist(playlist.id, song, -1) })
                DropdownMenuItem(text = { Text("Move down") }, enabled = index in 0 until playlist.keys.lastIndex,
                    onClick = { viewModel.moveInPlaylist(playlist.id, song, 1) })
                DropdownMenuItem(text = { Text("Remove from playlist") },
                    onClick = { viewModel.removeFromPlaylist(playlist.id, song) })
            }
        }
    }
    val row: @Composable (Song, Boolean) -> Unit = { song, editable -> rowWithAction(song, editable, null) }
    val stateKey = collectionKey?.let { "collection-$collectionKind-$it" }
        ?: playlistId?.let { "playlist-$it" }
        ?: when (page) {
            OnlinePage.LIBRARY -> "library-$filter"
            OnlinePage.SEARCH -> "search-$source"
            else -> page.name
        }

    val homeShelves = remember(library, albums, artists) {
        val recent = library.songs(library.recentTracks)
        val inHistory = library.recentTracks.toSet()
        val recentlyPlayedAlbums = albums.filter { album -> album.songs.any { it.stableSongKey in inHistory } }.take(12)
        val frequentArtists = artists.filter { it.listenedMs > 0 }.sortedByDescending { it.listenedMs }.take(10)
        val frequentAlbums = albums.filter { it.listenedMs > 0 }.sortedByDescending { it.listenedMs }.take(10)
        val favouriteArtists = artists.filter { it.title in library.favouriteArtists }
        val recentHighlights = library.recentTracks.take(5).toSet()
        val recommended = library.songs(library.listening.groupBy { it.key }.entries
            .filterNot { it.key in recentHighlights }
            .sortedByDescending { entry -> entry.value.sumOf { it.listenedMs } }
            .map { it.key }.take(6))
        HomeCollectionsSnapshot(recent, recentlyPlayedAlbums, frequentArtists, frequentAlbums, favouriteArtists, recommended)
    }

    Box(modifier.fillMaxSize().then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)) {
      Column(Modifier.fillMaxSize()) {
        if (playlistId == null) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = if (applyStatusBarPadding) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (collectionKey != null || playlistId != null || onExit != null) {
                IconButton(onClick = ::goBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            Text(if (collectionKey != null) collectionKind.name.lowercase().replaceFirstChar(Char::uppercase)
                else if (playlistId != null) "Playlist" else "Online",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
        }
        if (showSectionTabs && collectionKey == null && playlistId == null) {
            OnlineSections(OnlinePage.entries, page, OnlinePage::label) { page = it }
        }
        if (page == OnlinePage.SEARCH && collectionKey == null) {
            OutlinedTextField(
                value = state.query, onValueChange = viewModel::setQuery,
                placeholder = { Text("Songs, albums or artists") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                trailingIcon = {
                    if (state.query.isNotEmpty()) TextButton(onClick = { viewModel.setQuery("") }) { Text("Clear") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
        if (page == OnlinePage.SEARCH && collectionKey == null) OnlineSections(SearchSource.entries, source, SearchSource::label) {
            source = it
            selectSearchTracks = false
            selectedSearch = emptySet()
        }
        if (page == OnlinePage.LIBRARY && playlistId == null && collectionKey == null) {
            OnlineSections(LibraryFilter.entries, filter, LibraryFilter::label) { filter = it }
        }
        holder.SaveableStateProvider(stateKey) {
          val listState = rememberLazyListState()
          if (playlistId != null) {
              val collapsed by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
              com.example.laya.ui.common.PlaylistToolbar(playlist?.name.orEmpty(), collapsed, ::goBack)
          }

          var previousQuery by rememberSaveable { mutableStateOf(state.query) }
          LaunchedEffect(state.query) {
              if (page == OnlinePage.SEARCH && previousQuery != state.query) {
                  previousQuery = state.query
                  listState.scrollToItem(0)
              }
          }
          LaunchedEffect(searching, source, collectionKey, state.songs.size, state.nextPage, state.loading, state.failed, state.offline) {
              if (searching && collectionKey == null && source == SearchSource.ONLINE && !state.loading && !state.failed &&
                  !state.offline && state.nextPage != null && state.songs.isNotEmpty()
              ) {
                  val rank = results.mapIndexed { index, song -> "online-$index-${song.stableSongKey}" to index }.toMap()
                  snapshotFlow {
                      listState.layoutInfo.visibleItemsInfo.maxOfOrNull { rank[it.key] ?: -1 } ?: -1
                  }.collect { index ->
                      if (index >= (state.songs.lastIndex - 3).coerceAtLeast(0)) viewModel.loadNext()
                  }
              }
          }
          // Lazy list content executes later than composition (inside DerivedSnapshotState).
          // Snapshot the route and all branch inputs together so tab transitions never read stale state.
          val contentPage = page
          val contentCollectionKey = collectionKey
          val contentFilter = filter
          val contentSource = source
          val contentSearching = searching
          val contentResults = results
          val contentState = state
          val contentLibrary = library
          val contentDiscovery = discovery
          val contentQueue = queue
          val contentCollection = collection
          val contentAlbumState = albumState
          val contentDisplayedCollection = displayedCollection
          val contentCollectionSongs = collectionSongs
          val contentPlayableCollectionSongs = playableCollectionSongs
          val contentSearchCollections = searchCollections
          val contentPlaylistId = playlistId
          val contentPlaylist = playlist
          val contentPlaylistTracks = playlistTracks
          val contentShowHidden = showHidden
          val contentSelectSearchTracks = selectSearchTracks
          val contentEditingTracks = editingTracks
          val contentPlaylistSuggestions = playlistSuggestions
          LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(bottom = 24.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            when {
                contentCollectionKey != null -> {
                    if (contentCollection == null) item(key = "collection-empty") { SectionTitle("No tracks available for this collection") }
                    else if (contentCollection.kind == CollectionKind.ARTIST) {
                        val artistName = artistController.state.profile?.artist?.name ?: contentCollection.title
                        val artistId = artistController.state.profile?.artist?.id ?: contentCollection.artistId
                        val personalPlaylists = matchingPersonalPlaylistsForArtist(
                            contentLibrary.playlists,
                            contentLibrary::songs,
                            artistId,
                            artistName
                        )
                        val followed = contentLibrary.favouriteArtists.any { catalogText(it) == catalogText(artistName) }
                        artistProfileContent(
                            collection = contentCollection,
                            controller = artistController,
                            personalPlaylists = personalPlaylists,
                            personalPlaylistArtwork = { library.songs(it.keys.take(4)) },
                            favourite = followed,
                            showAllTopSongs = showAllTopSongs,
                            onToggleTopSongs = { showAllTopSongs = !showAllTopSongs },
                            songQuery = artistSongQuery,
                            onSongQueryChange = { artistSongQuery = it },
                            discographyFilter = discographyFilter,
                            onDiscographyFilterChange = { discographyFilter = it },
                            onFavourite = {
                                viewModel.favouriteArtist(
                                    artistName,
                                    artistController.state.profile?.songs ?: collection.songs
                                )
                            },
                            onRadio = viewModel::radio,
                            onPlayAt = onCollectionPlayAt,
                            onOpenAlbum = { album ->
                                collectionKind = CollectionKind.ALBUM
                                collectionKey = "album:${album.id}"
                            },
                            onOpenArtist = { rel ->
                                collectionKind = CollectionKind.ARTIST
                                collectionKey = "artist:${rel.id}"
                            },
                            onOpenPersonalPlaylist = { id ->
                                collectionKey = null
                                page = OnlinePage.PLAYLISTS
                                if (onOpenPlaylistDetail != null) onOpenPlaylistDetail(id) else playlistId = id
                            },
                            onOpenCataloguePlaylist = { pl -> activeCataloguePlaylist = pl }
                        ) { song, playAction ->
                            rowWithAction(song, false, playAction)
                        }
                    } else {
                        item(key = "col-header") {
                            val albumTitle = contentDisplayedCollection?.title ?: contentCollection.title
                            CollectionHeader((contentDisplayedCollection ?: contentCollection).copy(songs = if (contentAlbumState.loading) emptyList() else contentPlayableCollectionSongs),
                                onRadio = { if (!contentAlbumState.loading) viewModel.radio(contentPlayableCollectionSongs, albumTitle) },
                                onFavourite = null,
                                favourite = false,
                                onDownloadAlbum = {
                                    if (!contentAlbumState.loading && contentPlayableCollectionSongs.isNotEmpty()) {
                                        viewModel.downloadCollection(contentPlayableCollectionSongs, albumTitle)
                                    }
                                }.takeIf { contentCollection.kind == CollectionKind.ALBUM && contentPlayableCollectionSongs.isNotEmpty() }
                            ) { if (!contentAlbumState.loading && contentPlayableCollectionSongs.isNotEmpty()) onCollectionPlay(contentPlayableCollectionSongs, albumTitle) }
                            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { AlbumCollectionStatus(contentAlbumState, contentCollection.songs.size, retryAlbum) }
                        }
                        itemsIndexed(contentCollectionSongs, key = { index, song -> "col-$index-${song.stableSongKey}" }) { _, song ->
                            val collectionTitle = contentDisplayedCollection?.title ?: contentCollection.title
                            rowWithAction(song, false) {
                                val startIdx = contentPlayableCollectionSongs.indexOfFirst { it.stableSongKey == song.stableSongKey }
                                if (startIdx >= 0) {
                                    onCollectionPlayAt(contentPlayableCollectionSongs, startIdx, collectionTitle, null)
                                }
                            }
                        }
                    }
                }
                contentSearching -> {
                    if (contentSource != SearchSource.DEVICE) {
                        item(key = "search-online-heading") {
                            ResultHeading("Online Songs", contentResults.size, hasMore = contentState.nextPage != null,
                                seeAll = if (contentSource == SearchSource.ALL) { { source = SearchSource.ONLINE } } else null)
                        }
                        if (contentSource == SearchSource.ONLINE && contentResults.isNotEmpty()) {
                            item(key = "search-online-select-bar") {
                                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = {
                                        selectSearchTracks = !selectSearchTracks
                                        if (!selectSearchTracks) selectedSearch = emptySet()
                                    }) { Text(if (contentSelectSearchTracks) "Done" else "Select tracks") }
                                    if (contentSelectSearchTracks) {
                                        TextButton(enabled = selectedSearch.isNotEmpty(), onClick = {
                                            batchSongKeys = selectedSearch.toList()
                                        }) { Text("Add selected") }
                                        TextButton(enabled = selectedSearch.isNotEmpty(), onClick = {
                                            val chosen = contentResults.filter { it.stableSongKey in selectedSearch }
                                            viewModel.downloadCollection(chosen, "${chosen.size} tracks")
                                            selectedSearch = emptySet()
                                            selectSearchTracks = false
                                        }) { Text("Download selected") }
                                    }
                                }
                            }
                        }
                        val showing = if (contentSource == SearchSource.ALL) contentResults.take(4) else contentResults
                        itemsIndexed(showing, key = { index, song -> "online-$index-${song.stableSongKey}" }) { _, song ->
                            if (contentSelectSearchTracks) {
                                SelectableOnlineTrack(song, song.stableSongKey in selectedSearch, toggle = {
                                    val key = song.stableSongKey
                                    selectedSearch = if (key in selectedSearch) selectedSearch - key else selectedSearch + key
                                })
                            } else row(song, false)
                        }
                        if (contentState.loading) {
                            if (contentResults.isEmpty()) items(3, key = { "search-shimmer-$it" }) {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)))
                            } else item(key = "search-online-progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        }
                        item(key = "search-online-status") {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                when {
                                    contentState.offline || contentState.failed -> {
                                        Text(contentState.connectionMessage ?: if (contentState.offline) "Online results unavailable while offline"
                                            else "Online music is unavailable")
                                        TextButton(onClick = viewModel::retry) { Text("Retry") }
                                    }
                                    !contentState.loading && contentResults.isEmpty() -> Text("No online results")
                                    contentSource == SearchSource.ONLINE && !contentState.loading && contentState.nextPage != null ->
                                        TextButton(onClick = viewModel::loadNext) { Text("Load more") }
                                }
                            }
                        }
                        if (!contentSelectSearchTracks) {
                            if (contentSearchCollections.first.isNotEmpty()) item(key = "search-albums") { ArtworkRail("Albums in these results", contentSearchCollections.first, ::openCollection) }
                            if (contentSearchCollections.second.isNotEmpty()) item(key = "search-artists") { ArtworkRail("Artists in these results", contentSearchCollections.second, ::openCollection) }
                        }
                    }
                    if (contentSource != SearchSource.ONLINE) {
                        item(key = "search-device-heading") {
                            ResultHeading("Offline Songs", contentState.localSongs.size,
                                seeAll = if (contentSource == SearchSource.ALL) { { source = SearchSource.DEVICE } } else null)
                        }
                        val showing = if (contentSource == SearchSource.ALL) contentState.localSongs.take(4) else contentState.localSongs
                        itemsIndexed(showing, key = { index, song -> "device-$index-${song.stableSongKey}" }) { _, song -> row(song, false) }
                        if (contentState.localLoading) item(key = "search-device-progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        else if (showing.isEmpty()) item(key = "search-device-empty") {
                            Text(if (contentState.localFailed) "Device library is unavailable" else "No matches on this device",
                                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                contentPage == OnlinePage.SEARCH -> {
                    if (contentLibrary.searches.isEmpty()) item(key = "search-empty-history") { SectionTitle("Search for songs you want to stream") }
                    else {
                        item(key = "search-history-header") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Recent searches", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                TextButton(onClick = { viewModel.clearSearches() }) { Text("Clear history") }
                            }
                        }
                        itemsIndexed(contentLibrary.searches, key = { index, query -> "search-hist-$index-$query" }) { _, query ->
                            TextButton(onClick = { viewModel.setQuery(query) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                                Text(query)
                            }
                        }
                    }
                }
                contentPage == OnlinePage.HOME -> {
                    val queued = contentQueue.currentItem?.trackKey?.let(viewModel::queuedSong)
                    if (queued != null) item(key = "home-continue") { ContinueListening(queued, viewModel::resumeQueue) }
                    item(key = "home-quick-links") {
                        OnlineQuickLinks(
                            favourites = { filter = LibraryFilter.FAVOURITES; page = OnlinePage.LIBRARY },
                            playlists = { playlistId = null; page = OnlinePage.PLAYLISTS }
                        )
                    }
                    if (contentDiscovery.isNotEmpty()) item(key = "home-refresh-mixes") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = viewModel::refreshDiscovery) { Text("Refresh mixes") }
                        }
                    }
                    contentDiscovery.forEachIndexed { index, shelf ->
                        item(key = "discovery-$index-${shelf.title}") {
                            OnlineTrackRail(shelf.title, shelf.songs.filterNot { it.stableSongKey in contentLibrary.hidden }, onSongClick, onRecommendationAlbum, onRecommendationMore)
                        }
                    }
                    if (homeShelves.recentlyPlayedAlbums.isNotEmpty()) item(key = "home-recent-albums") {
                        ArtworkRail("Recently played albums", homeShelves.recentlyPlayedAlbums, ::openCollection)
                    }
                    if (homeShelves.recent.isNotEmpty()) {
                        item(key = "home-recent-heading") { SectionTitle("Recently streamed") }
                        itemsIndexed(homeShelves.recent.take(5), key = { index, song -> "recent-$index-${song.stableSongKey}" }) { _, song -> row(song, false) }
                    } else item(key = "home-empty") {
                        Column(Modifier.padding(20.dp)) {
                            Text("Your listening starts here", style = MaterialTheme.typography.headlineSmall)
                            Text("Find a song to build your recently played collection.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { page = OnlinePage.SEARCH }) { Text("Search music") }
                        }
                    }
                    if (homeShelves.favouriteArtists.isNotEmpty()) item(key = "home-fav-artists") { ArtworkRail("Favourite Artists", homeShelves.favouriteArtists, ::openCollection) }
                    if (homeShelves.frequentArtists.isNotEmpty()) item(key = "home-freq-artists") { ArtworkRail("Frequently played artists", homeShelves.frequentArtists, ::openCollection) }
                    if (homeShelves.frequentAlbums.isNotEmpty()) item(key = "home-freq-albums") { ArtworkRail("Frequently played albums", homeShelves.frequentAlbums, ::openCollection) }
                    if (homeShelves.recommended.isNotEmpty()) {
                        item(key = "home-rediscover-heading") { SectionTitle("Rediscover Your Music") }
                        itemsIndexed(homeShelves.recommended.filterNot { it.stableSongKey in contentLibrary.hidden },
                            key = { index, song -> "recommend-$index-${song.stableSongKey}" }) { _, song ->
                            TrackRow(song, isCurrentSong = song.stableSongKey == currentSong?.stableSongKey,
                                isPlaying = playing, onClick = { onRecommendationAlbum(song) },
                                onMoreClick = { onRecommendationMore(song) },
                                trailingAction = {
                                    FilledIconButton(onClick = { onSongClick(song) }, enabled = song.isAvailable,
                                        modifier = Modifier.size(38.dp)) {
                                        Icon(Icons.Default.PlayArrow, "Play ${song.title}")
                                    }
                                })
                        }
                    }
                }
                contentPlaylistId != null && contentPlaylist == null -> {
                    item(key = "playlist-immersive-header") {
                        com.example.laya.ui.common.ImmersivePlaylistHeader(
                            "", "", null, emptyList(), {}, {}, loading = true, actions = {}
                        )
                    }
                }
                contentPage == OnlinePage.PLAYLISTS && contentPlaylist != null -> {
                    val tracks = contentPlaylistTracks
                    val rows = com.example.laya.ui.common.playlistRows(tracks, playlistQuery, playlistTrackSort)
                    val matchingTracks = rows.map { it.value }
                    item(key = "playlist-immersive-header") {
                        com.example.laya.ui.common.ImmersivePlaylistHeader(
                            playlist.name, playlist.description, playlist.artwork, tracks,
                            onPlay = { viewModel.markPlaylistPlayed(playlist.id); onCollectionPlay(tracks, playlist.name) },
                            onShuffle = {
                                val playable = tracks.filter(Song::isAvailable)
                                if (playable.isNotEmpty()) {
                                    viewModel.markPlaylistPlayed(playlist.id)
                                    onCollectionPlayAt(playable, playable.indices.random(), playlist.name, true)
                                }
                            },
                            actions = {
                                IconButton(onClick = { insightsOpen = true }) { Icon(Icons.Default.Insights, "Playlist insights") }
                                IconButton(enabled = tracks.any { it.isDownloadPermitted() }, onClick = {
                                    viewModel.downloadCollection(tracks, playlist.name)
                                }) { Icon(Icons.Default.Download, "Download playlist") }
                                Box {
                                    IconButton(onClick = { playlistMenuOpen = true }) { Icon(Icons.Default.MoreVert, "Playlist options") }
                                    DropdownMenu(expanded = playlistMenuOpen, onDismissRequest = { playlistMenuOpen = false }) {
                                        DropdownMenuItem(text = { Text("Add to queue") }, onClick = { playlistMenuOpen = false; viewModel.enqueuePlaylist(tracks) })
                                        DropdownMenuItem(text = { Text("Radio") }, onClick = { playlistMenuOpen = false; viewModel.radio(tracks, playlist.name) })
                                        DropdownMenuItem(text = { Text("Edit details") }, onClick = { playlistMenuOpen = false; renameId = playlist.id; nameDialog = true })
                                        DropdownMenuItem(text = { Text("Playlist insights and export") }, onClick = { playlistMenuOpen = false; insightsOpen = true })
                                        DropdownMenuItem(text = { Text("Delete") }, onClick = { playlistMenuOpen = false; deleteId = playlist.id })
                                    }
                                }
                            })
                    }
                    item(key = "playlist-search") {
                        com.example.laya.ui.common.PlaylistSearchSort(playlistQuery, { playlistQuery = it }, playlistTrackSort, { playlistTrackSort = it })
                        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { page = OnlinePage.SEARCH; playlistId = null; source = SearchSource.ONLINE; selectSearchTracks = true }) { Text("Find songs") }
                            if (tracks.isNotEmpty()) TextButton(onClick = {
                                editingTracks = !editingTracks
                                selectedTracks = emptySet()
                                draftKeys = playlist.keys
                                playlistTrackSort = com.example.laya.ui.common.PlaylistSort.ORIGINAL
                            }) { Text(if (editingTracks) "Done" else "Edit tracks") }
                            if (editingTracks) {
                                TextButton(enabled = selectedTracks.isNotEmpty(), onClick = {
                                    viewModel.removeSongs(playlist.id, selectedTracks)
                                    selectedTracks = emptySet()
                                }) { Text("Remove selected") }
                                TextButton(enabled = selectedTracks.isNotEmpty(), onClick = {
                                    val chosen = tracks.filter { it.stableSongKey in selectedTracks }
                                    viewModel.downloadCollection(chosen, "${chosen.size} tracks")
                                    selectedTracks = emptySet()
                                    editingTracks = false
                                }) { Text("Download selected") }
                            }
                        }
                    }
                    if (contentEditingTracks) {
                        val byKey = matchingTracks.associateBy(Song::stableSongKey)
                        itemsIndexed(
                            items = draftKeys.mapNotNull(byKey::get),
                            key = { index, song -> "edit-$index-${song.stableSongKey}" }
                        ) { index, song ->
                            val key = song.stableSongKey
                            val drag: ((Int) -> Unit)? = if (playlistQuery.isBlank() && playlistTrackSort == com.example.laya.ui.common.PlaylistSort.ORIGINAL) { offset ->
                                val target = index + offset
                                if (index >= 0 && target in draftKeys.indices) {
                                    draftKeys = draftKeys.toMutableList().apply { add(target, removeAt(index)) }
                                }
                            } else null
                            SelectableOnlineTrack(song, key in selectedTracks, {
                                selectedTracks = if (key in selectedTracks) selectedTracks - key else selectedTracks + key
                            }, onMove = drag, onDragFinished = { viewModel.reorderPlaylist(contentPlaylist.id, draftKeys) },
                                onDragCancelled = { draftKeys = contentPlaylist.keys })
                        }
                    } else {
                        val playablePlaylist = tracks.filter(Song::isAvailable)
                        items(rows, key = { "pl-${it.index}-${it.value.stableSongKey}" }) { entry ->
                            val song = entry.value
                            rowWithAction(song, true) {
                                val startIdx = if (song.isAvailable) tracks.take(entry.index).count(Song::isAvailable) else -1
                                if (startIdx >= 0) {
                                    viewModel.markPlaylistPlayed(contentPlaylist.id)
                                    onCollectionPlayAt(playablePlaylist, startIdx, contentPlaylist.name, null)
                                }
                            }
                        }
                    }
                    if (matchingTracks.isEmpty()) item(key = "pl-empty") {
                        SectionTitle(if (tracks.isEmpty()) "This playlist is empty" else "No matching tracks")
                    }
                    if (!contentEditingTracks && contentPlaylistSuggestions.isNotEmpty()) {
                        item(key = "pl-suggested-heading") { SectionTitle("Suggested for this playlist") }
                        itemsIndexed(contentPlaylistSuggestions, key = { index, song -> "suggested-$index-${song.stableSongKey}" }) { _, song ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(song.title); Text(song.artist, style = MaterialTheme.typography.bodySmall) }
                                TextButton(onClick = { viewModel.addSongsToPlaylist(contentPlaylist.id, listOf(song)) }) { Text("Add") }
                            }
                        }
                    }
                }
                contentPage == OnlinePage.PLAYLISTS -> {
                    item(key = "spotify-import-card") {
                        androidx.compose.material3.Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Import from Spotify",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                    Text(
                                        "Bring your music collection into Laya",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    importHistory.firstOrNull()?.let { latest ->
                                        Text(
                                            "Latest: ${latest.name} (${latest.matched}/${latest.total} matched)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Button(onClick = { importOpen = true }) { Text("Import playlist") }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = playlistSearchQuery,
                            onValueChange = { playlistSearchQuery = it },
                            placeholder = { Text("Search playlists") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (playlistSearchQuery.isNotEmpty()) {
                                    TextButton(onClick = { playlistSearchQuery = "" }) { Text("Clear") }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }
                    item {
                        PlaylistLibraryHeader(playlistGrid, { playlistGrid = !playlistGrid },
                            { addPlaylistOpen = true })
                    }
                    item { OnlineSections(PlaylistSort.entries, playlistSort, PlaylistSort::label) { playlistSort = it } }
                    val sorted = when (playlistSort) {
                        PlaylistSort.PLAYED -> library.playlists.sortedByDescending { it.playedAt }
                        PlaylistSort.ADDED -> library.playlists.sortedByDescending { it.addedAt }
                        PlaylistSort.NAME -> library.playlists.sortedBy { it.name.lowercase(Locale.ROOT) }
                    }.let { items ->
                        val term = playlistSearchQuery.trim()
                        if (term.isEmpty()) items else items.filter {
                            it.name.contains(term, ignoreCase = true) ||
                                it.description.contains(term, ignoreCase = true)
                        }
                    }
                    val columns = if (!playlistGrid) 1 else playlistGridColumns
                    val rows = sorted.chunked(columns)
                    items(rows, key = { it.first().id }) { entries ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            entries.forEach { entry ->
                                PlaylistLibraryCard(entry, library.songs(entry.keys.take(12)), playlistGrid,
                                    Modifier.weight(1f),
                                    imported = entry.id in importedPlaylistIds,
                                    onOpen = { if (onOpenPlaylistDetail != null) onOpenPlaylistDetail(entry.id) else playlistId = entry.id },
                                    onPlay = { viewModel.markPlaylistPlayed(entry.id); onCollectionPlay(library.songs(entry.keys), entry.name) },
                                    onEdit = { renameId = entry.id; nameDialog = true },
                                    onDelete = { deleteId = entry.id })
                            }
                            repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (sorted.isEmpty()) item {
                        if (playlistSearchQuery.isBlank()) PlaylistLibraryEmpty { addPlaylistOpen = true }
                        else SectionTitle("No matching playlists")
                    }
                    val listened = library.listening.groupBy { it.key }
                    val smart = listOf(
                        "Most replayed" to library.songs(listened.entries.filter { it.value.sumOf { entry -> entry.plays } >= 2 }
                            .sortedByDescending { it.value.sumOf { entry -> entry.plays } }.map { it.key }.take(20)),
                        "Played to the end" to library.songs(listened.entries.filter { it.value.sumOf { entry -> entry.completions } > 0 }
                            .sortedByDescending { it.value.sumOf { entry -> entry.completions } }.map { it.key }.take(20)),
                        "Recently played mix" to library.songs(library.recentTracks.take(20))
                    ).map { (title, tracks) -> title to tracks.filterNot { it.stableSongKey in library.hidden } }
                        .filter { it.second.isNotEmpty() }
                        .let { items ->
                            val term = playlistSearchQuery.trim()
                            if (term.isEmpty()) items else items.filter { it.first.contains(term, ignoreCase = true) }
                        }
                    if (smart.isNotEmpty()) item { SectionTitle("Smart playlists") }
                    items(smart, key = { it.first }) { (title, tracks) ->
                        SmartPlaylistCard(title, tracks.size, onPlay = { onCollectionPlay(tracks, title) },
                            onSave = { viewModel.savePlaylist(title, tracks) })
                    }
                }
                contentPage == OnlinePage.LIBRARY -> {
                    when (contentFilter) {
                        LibraryFilter.FAVOURITES -> {
                            val favourites = contentLibrary.songs(contentLibrary.favourites)
                            itemsIndexed(favourites, key = { index, song -> "fav-$index-${song.stableSongKey}" }) { _, song -> row(song, false) }
                            if (favourites.isEmpty()) item(key = "fav-empty") { SectionTitle("Favourite a song to save it here") }
                            if (contentLibrary.hidden.isNotEmpty()) {
                                item(key = "fav-hidden-toggle") { TextButton(onClick = { showHidden = !showHidden }) { Text("Not interested (${contentLibrary.hidden.size})") } }
                                if (contentShowHidden) itemsIndexed(contentLibrary.hidden.toList(), key = { index, key -> "hidden-$index-$key" }) { _, key ->
                                    val title = contentLibrary.tracks[key]?.title ?: "Hidden song"
                                    TextButton(onClick = { viewModel.unhide(key) }) { Text("Restore $title") }
                                }
                            }
                        }
                        LibraryFilter.DOWNLOADS -> {
                            onlineDownloadsContent(
                                records = downloads,
                                wifiOnly = wifiOnlyDownloads,
                                onToggleWifiOnly = viewModel::setWifiOnlyDownloads,
                                selectingForDelete = selectingDownloads,
                                selectedKeys = selectedDownloadKeys,
                                onToggleSelectMode = {
                                    selectingDownloads = !selectingDownloads
                                    if (!selectingDownloads) selectedDownloadKeys = emptySet()
                                },
                                onToggleSelectKey = { key ->
                                    selectedDownloadKeys = if (key in selectedDownloadKeys) {
                                        selectedDownloadKeys - key
                                    } else selectedDownloadKeys + key
                                },
                                onDeleteSelected = { keys ->
                                    viewModel.deleteDownloads(keys)
                                    selectedDownloadKeys = emptySet()
                                    selectingDownloads = false
                                },
                                onCancelDownload = viewModel::cancelDownload,
                                onRetryDownload = viewModel::retryDownload,
                                onDeleteDownload = viewModel::deleteDownload,
                                onPlaySong = onSongClick,
                                onPlayAll = { list -> onCollectionPlay(list, "Downloads") },
                                songMenu = { song, onPlay -> rowWithAction(song, false, onPlay) }
                            )
                        }
                        LibraryFilter.HISTORY -> {
                            val history = contentLibrary.songs(contentLibrary.recentTracks)
                            itemsIndexed(history, key = { index, song -> "hist-$index-${song.stableSongKey}" }) { _, song -> row(song, false) }
                            if (history.isEmpty()) item(key = "hist-empty") { SectionTitle("Recently played songs will appear here") }
                        }
                    }
                }
                else -> Unit
            }
            if (library.readFailed) item { SectionTitle("Your online library couldn't be loaded") }
          }
        }
      }
      SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (batchSongKeys.isNotEmpty()) {
        val tracks = results.filter { it.stableSongKey in batchSongKeys }
        PlaylistPicker(library.playlists, tracks.size, onDismiss = { batchSongKeys = emptyList() },
            onExisting = { id ->
                viewModel.addSongsToPlaylist(id, tracks)
                batchSongKeys = emptyList()
                selectedSearch = emptySet()
            },
            onCreate = { name ->
                viewModel.savePlaylist(name, tracks)
                batchSongKeys = emptyList()
                selectedSearch = emptySet()
            })
    }
    targetSong?.takeUnless { nameDialog }?.let { song ->
        AlertDialog(onDismissRequest = { targetSong = null }, title = { Text("Add to playlist") },
            text = {
                LazyColumn {
                    items(library.playlists, key = { it.id }) { entry ->
                        TextButton(onClick = { viewModel.addToPlaylist(entry.id, song); targetSong = null }) { Text(entry.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { renameId = null; nameDialog = true }) { Text("New playlist") } })
    }
    if (nameDialog) {
        val editing = library.playlists.firstOrNull { it.id == renameId }
        PlaylistMetadataDialog(editing, dismiss = { nameDialog = false }) { name, description, artwork ->
            if (editing != null) viewModel.editPlaylist(editing.id, name, description, artwork)
            else viewModel.savePlaylist(name, listOfNotNull(targetSong), description, artwork)
            nameDialog = false
            targetSong = null
        }
    }
    deleteId?.let { id ->
        AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Delete playlist?") },
            confirmButton = { TextButton(onClick = { viewModel.removePlaylist(id); deleteId = null; playlistId = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } })
    }
    infoSong?.let { song ->
        AlertDialog(onDismissRequest = { infoSong = null }, title = { Text(song.title) },
            text = { Column { listOf(song.artist, song.album, durationLabel(song.durationMs)).filter(String::isNotBlank).forEach { Text(it) } } },
            confirmButton = { TextButton(onClick = { infoSong = null }) { Text("Done") } })
    }
    whySong?.let { song ->
        ResonanceExplanationDialog(
            song = song,
            breakdown = viewModel.explainTrack(song),
            onDismiss = { whySong = null },
            onNotInterested = if (song.isOnline) { { viewModel.hide(song) } } else null
        )
    }
}

@Composable
private fun OnlineSongRow(
    song: Song,
    currentKey: String?,
    playing: Boolean,
    onPlay: () -> Unit,
    downloadRecord: OnlineDownloadRecord?,
    highlighted: Boolean = false,
    onDownloadAction: () -> Unit,
    menu: @Composable () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TrackRow(
            song = song,
            isCurrentSong = song.stableSongKey == currentKey,
            isPlaying = playing,
            highlighted = highlighted,
            onClick = onPlay,
            onMoreClick = { expanded = true },
            detail = listOf(if (song.isOnline) "Online" else "On device", durationLabel(song.durationMs))
                .filter(String::isNotBlank).joinToString(" \u00B7 "),
            trailingAction = if (song.isDownloadPermitted()) {
                {
                    TrackDownloadButton(
                        song = song,
                        record = downloadRecord,
                        onDownload = onDownloadAction,
                        onCancel = onDownloadAction,
                        onRetry = onDownloadAction,
                        onRemove = onDownloadAction
                    )
                }
            } else null
        )
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)) {
            DropdownMenu(expanded, { expanded = false }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalDismissMenu provides { expanded = false }) { menu() }
            }
        }
    }
}

private val LocalDismissMenu = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

@Composable
private fun DropdownMenuItem(text: @Composable () -> Unit, enabled: Boolean = true, onClick: () -> Unit) {
    val close = LocalDismissMenu.current
    androidx.compose.material3.DropdownMenuItem(text = text, enabled = enabled, onClick = { close(); onClick() })
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
}

private fun durationLabel(ms: Long): String =
    if (ms <= 0) "" else String.format(Locale.ROOT, "%d:%02d", ms / 60_000, (ms / 1000) % 60)

@Composable
private fun <T> OnlineSections(entries: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(entries, key = { it.toString() }) { item ->
            val active = item == selected
            val color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainer
            val textColor = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
            Text(title(item),
                Modifier.clip(CircleShape).background(color).selectable(active, role = Role.Tab) { onSelect(item) }
                    .padding(horizontal = 15.dp, vertical = 11.dp),
                style = MaterialTheme.typography.labelLarge,
                color = textColor)
        }
    }
}

@Composable
private fun CollectionHeader(
    collection: OnlineCollection, onRadio: () -> Unit, onFavourite: (() -> Unit)?,
    favourite: Boolean, onDownloadAlbum: (() -> Unit)? = null, onPlay: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val artwork = minOf(maxWidth * 0.72f, 260.dp)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ArtworkImage(collection.artwork, size = artwork,
                shape = if (collection.kind == CollectionKind.ARTIST) CircleShape else RoundedCornerShape(14.dp))
            Spacer(Modifier.height(18.dp))
            Text(collection.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (collection.subtitle.isNotBlank()) Text(collection.subtitle, style = MaterialTheme.typography.bodyMedium)
            if (collection.kind == CollectionKind.ARTIST) Text("${collection.songs.size} known tracks", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPlay, enabled = collection.songs.isNotEmpty()) { Text("Play") }
                TextButton(onClick = onRadio, enabled = collection.songs.isNotEmpty()) { Text("Radio") }
                if (onDownloadAlbum != null) TextButton(onClick = onDownloadAlbum) { Text("Download album") }
                if (onFavourite != null) TextButton(onClick = onFavourite) {
                    Text(if (favourite) "Unfavourite" else "Favourite")
                }
            }
        }
    }
}
