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
import androidx.compose.material.icons.Icons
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
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.TrackRow
import java.util.Locale

private enum class OnlinePage(val label: String) {
    HOME("For you"), SEARCH("Search"), LIBRARY("Library"), INSIGHTS("Insights")
}

private enum class SearchSource(val label: String) {
    ALL("All"), ONLINE("Online"), DEVICE("Offline")
}

private enum class PlaylistSort(val label: String) {
    ADDED("Recently added"), PLAYED("Recently played")
}

private enum class LibraryFilter(val label: String) {
    FAVOURITES("Favourites"), PLAYLISTS("Playlists"), HISTORY("History")
}

@Composable
fun OnlineScreen(
    onSongClick: (Song) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    onSettings: () -> Unit,
    viewModel: OnlineViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val migration: PlaylistMigrationViewModel = hiltViewModel()
    var addPlaylistOpen by rememberSaveable { mutableStateOf(false) }
    var importOpen by rememberSaveable { mutableStateOf(false) }
    var insightsOpen by rememberSaveable { mutableStateOf(false) }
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
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistQuery by rememberSaveable(playlistId) { mutableStateOf("") }
    var editingTracks by rememberSaveable(playlistId) { mutableStateOf(false) }
    var selectedTracks by remember(playlistId) { mutableStateOf<Set<String>>(emptySet()) }
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val currentSong by viewModel.currentSong.collectAsStateWithLifecycle()
    val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(OnlinePage.HOME) }
    var targetSong by remember { mutableStateOf<Song?>(null) }
    var infoSong by remember { mutableStateOf<Song?>(null) }
    var nameDialog by remember { mutableStateOf(false) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.FAVOURITES) }
    var collectionKey by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionKind by rememberSaveable { mutableStateOf(CollectionKind.ALBUM) }
    val albums = remember(library, state.songs) { knownCollections(library, state.songs, CollectionKind.ALBUM) }
    val artists = remember(library, state.songs) { knownCollections(library, state.songs, CollectionKind.ARTIST) }
    val collection = (if (collectionKind == CollectionKind.ALBUM) albums else artists).firstOrNull { it.key == collectionKey }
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
    if (importOpen) {
        val art = remember(library.playlists, library.tracks) {
            library.playlists.associate { it.id to library.songs(it.keys.take(4)) }
        }
        PlaylistImportPanel(onClose = { importOpen = false }, onOpen = { id ->
            importOpen = false
            page = OnlinePage.LIBRARY
            playlistId = id
        }, onPlay = onCollectionPlay, playlistArtwork = art, model = migration)
    }
    if (insightsOpen && playlist != null) {
        PlaylistInsightsPanel(playlist.id, playlist.name, playlistTracks, library.listening,
            onClose = { insightsOpen = false }, onPlay = onCollectionPlay, model = migration)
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

    val searchCollections = remember(results, albums, artists) {
        val keys = results.mapTo(mutableSetOf(), Song::stableSongKey)
        fun matching(collections: List<OnlineCollection>) =
            collections.filter { entry -> entry.songs.any { it.stableSongKey in keys } }.take(8)
        matching(albums) to matching(artists)
    }

    fun openCollection(entry: OnlineCollection) {
        collectionKind = entry.kind
        collectionKey = entry.key
    }

    androidx.activity.compose.BackHandler(playlistId != null || collectionKey != null || page != OnlinePage.HOME) {
        when {
            collectionKey != null -> collectionKey = null
            playlistId != null -> playlistId = null
            else -> page = OnlinePage.HOME
        }
    }

    val row: @Composable (Song, Boolean) -> Unit = { song, editable ->
        OnlineSongRow(song, currentSong?.stableSongKey, playing, {
            focus.clearFocus()
            onSongClick(song)
        }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { viewModel.playNext(song) })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { viewModel.addToQueue(song) })
            DropdownMenuItem(text = { Text(if (song.isLiked) "Remove favourite" else "Add to favourites") },
                onClick = { viewModel.favourite(song) })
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
    val stateKey = collectionKey?.let { "collection-$collectionKind-$it" }
        ?: playlistId?.let { "playlist-$it" }
        ?: when (page) {
            OnlinePage.LIBRARY -> "library-$filter"
            OnlinePage.SEARCH -> "search-$source"
            else -> page.name
        }

    Box(modifier.fillMaxSize().statusBarsPadding()) {
      Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (collectionKey != null || playlistId != null) {
                IconButton(onClick = { if (collectionKey != null) collectionKey = null else playlistId = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            Text(if (collectionKey != null) collectionKind.name.lowercase().replaceFirstChar(Char::uppercase)
                else if (playlistId != null) "Playlist" else "Online",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
        }
        if (collectionKey == null && playlistId == null) {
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
                  val rank = results.mapIndexed { index, song -> "online-${song.stableSongKey}" to index }.toMap()
                  snapshotFlow {
                      listState.layoutInfo.visibleItemsInfo.maxOfOrNull { rank[it.key] ?: -1 } ?: -1
                  }.collect { index ->
                      if (index >= (state.songs.lastIndex - 3).coerceAtLeast(0)) viewModel.loadNext()
                  }
              }
          }
          if (page == OnlinePage.INSIGHTS && collectionKey == null && playlistId == null) {
              OnlineInsightsScreen(listState, viewModel::insights, onSongClick, onCollectionPlay, viewModel::radio,
                  onSave = viewModel::savePlaylist)
          } else LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(bottom = 24.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            when {
                collectionKey != null -> {
                    if (collection == null) item { SectionTitle("No tracks available for this collection") }
                    else {
                        item {
                            CollectionHeader(collection,
                                onRadio = { viewModel.radio(collection.songs, collection.title) },
                                onFavourite = if (collection.kind == CollectionKind.ARTIST) {
                                    { viewModel.favouriteArtist(collection.title, collection.songs) }
                                } else null,
                                favourite = collection.title in library.favouriteArtists
                            ) { onCollectionPlay(collection.songs, collection.title) }
                        }
                        items(collection.songs, key = Song::stableSongKey) { row(it, false) }
                    }
                }
                searching -> {
                    if (source != SearchSource.DEVICE) {
                        item {
                            ResultHeading("Online Songs", results.size, hasMore = state.nextPage != null,
                                seeAll = if (source == SearchSource.ALL) { { source = SearchSource.ONLINE } } else null)
                        }
                        if (source == SearchSource.ONLINE && results.isNotEmpty()) {
                            item {
                                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = {
                                        selectSearchTracks = !selectSearchTracks
                                        if (!selectSearchTracks) selectedSearch = emptySet()
                                    }) { Text(if (selectSearchTracks) "Done" else "Select tracks") }
                                    if (selectSearchTracks) TextButton(enabled = selectedSearch.isNotEmpty(), onClick = {
                                        batchSongKeys = selectedSearch.toList()
                                    }) { Text("Add selected to playlist") }
                                }
                            }
                        }
                        val showing = if (source == SearchSource.ALL) results.take(4) else results
                        items(showing, key = { "online-${it.stableSongKey}" }) { song ->
                            if (selectSearchTracks) {
                                SelectableOnlineTrack(song, song.stableSongKey in selectedSearch, toggle = {
                                    val key = song.stableSongKey
                                    selectedSearch = if (key in selectedSearch) selectedSearch - key else selectedSearch + key
                                })
                            } else row(song, false)
                        }
                        if (state.loading) {
                            if (results.isEmpty()) items(3) {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)))
                            } else item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        }
                        item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                when {
                                    state.offline || state.failed -> {
                                        Text(state.connectionMessage ?: if (state.offline) "Online results unavailable while offline"
                                            else "Online music is unavailable")
                                        TextButton(onClick = viewModel::retry) { Text("Retry") }
                                    }
                                    !state.loading && results.isEmpty() -> Text("No online results")
                                    source == SearchSource.ONLINE && !state.loading && state.nextPage != null ->
                                        TextButton(onClick = viewModel::loadNext) { Text("Load more") }
                                }
                            }
                        }
                        if (source == SearchSource.ONLINE && !selectSearchTracks && state.nextPage == null) {
                            if (searchCollections.first.isNotEmpty()) item { ArtworkRail("Albums in these results", searchCollections.first, ::openCollection) }
                            if (searchCollections.second.isNotEmpty()) item { ArtworkRail("Artists in these results", searchCollections.second, ::openCollection) }
                        }
                    }
                    if (source != SearchSource.ONLINE) {
                        item {
                            ResultHeading("Offline Songs", state.localSongs.size,
                                seeAll = if (source == SearchSource.ALL) { { source = SearchSource.DEVICE } } else null)
                        }
                        val showing = if (source == SearchSource.ALL) state.localSongs.take(4) else state.localSongs
                        items(showing, key = { "device-${it.stableSongKey}" }) { song -> row(song, false) }
                        if (state.localLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        else if (showing.isEmpty()) item {
                            Text(if (state.localFailed) "Device library is unavailable" else "No matches on this device",
                                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                page == OnlinePage.SEARCH -> {
                    if (library.searches.isEmpty()) item { SectionTitle("Search for songs you want to stream") }
                    else {
                        item {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Recent searches", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                TextButton(onClick = { viewModel.clearSearches() }) { Text("Clear history") }
                            }
                        }
                        items(library.searches, key = { it }) { query ->
                            TextButton(onClick = { viewModel.setQuery(query) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                                Text(query)
                            }
                        }
                    }
                }
                page == OnlinePage.HOME -> {
                    val queued = queue.currentItem?.trackKey?.let(viewModel::queuedSong)
                    if (queued != null) item { ContinueListening(queued, viewModel::resumeQueue) }
                    item {
                        OnlineQuickLinks(
                            favourites = { filter = LibraryFilter.FAVOURITES; page = OnlinePage.LIBRARY },
                            playlists = { filter = LibraryFilter.PLAYLISTS; page = OnlinePage.LIBRARY }
                        )
                    }
                    discovery.forEach { shelf ->
                        item("discovery-${shelf.title}") {
                            OnlineTrackRail(shelf.title, shelf.songs, onSongClick)
                        }
                    }
                    val recent = library.songs(library.recentTracks)
                    val inHistory = library.recentTracks.toSet()
                    val recentlyPlayedAlbums = albums.filter { album -> album.songs.any { it.stableSongKey in inHistory } }.take(12)
                    val frequentArtists = artists.filter { it.listenedMs > 0 }.sortedByDescending { it.listenedMs }.take(10)
                    val frequentAlbums = albums.filter { it.listenedMs > 0 }.sortedByDescending { it.listenedMs }.take(10)
                    if (recentlyPlayedAlbums.isNotEmpty()) item { ArtworkRail("Recently played albums", recentlyPlayedAlbums, ::openCollection) }
                    if (recent.isNotEmpty()) {
                        item { SectionTitle("Recently streamed") }
                        items(recent.take(5), key = Song::stableSongKey) { row(it, false) }
                    } else item {
                        Column(Modifier.padding(20.dp)) {
                            Text("Your listening starts here", style = MaterialTheme.typography.headlineSmall)
                            Text("Find a song to build your recently played collection.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { page = OnlinePage.SEARCH }) { Text("Search music") }
                        }
                    }
                    val favouriteArtists = artists.filter { it.title in library.favouriteArtists }
                    if (favouriteArtists.isNotEmpty()) item { ArtworkRail("Favourite Artists", favouriteArtists, ::openCollection) }
                    if (frequentArtists.isNotEmpty()) item { ArtworkRail("Frequently played artists", frequentArtists, ::openCollection) }
                    if (frequentAlbums.isNotEmpty()) item { ArtworkRail("Frequently played albums", frequentAlbums, ::openCollection) }
                    val recentHighlights = library.recentTracks.take(5).toSet()
                    val recommended = library.songs(library.listening.groupBy { it.key }.entries
                        .filterNot { it.key in recentHighlights }
                        .sortedByDescending { entry -> entry.value.sumOf { it.listenedMs } }
                        .map { it.key }.take(6))
                    if (recommended.isNotEmpty()) {
                        item { SectionTitle("Rediscover Your Music") }
                        items(recommended, key = { "recommend-${it.stableSongKey}" }) { row(it, false) }
                    }
                }
                page == OnlinePage.LIBRARY && playlist != null -> {
                    val tracks = playlistTracks
                    val matchingTracks = if (playlistQuery.isBlank()) tracks else
                        tracks.filter { listOf(it.title, it.artist, it.album).any { text -> text.contains(playlistQuery.trim(), ignoreCase = true) } }
                    item {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                IconButton(onClick = { insightsOpen = true }) {
                                    Icon(Icons.Default.Insights, contentDescription = "Playlist insights")
                                }
                                Box {
                                    IconButton(onClick = { playlistMenuOpen = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Playlist options")
                                    }
                                    DropdownMenu(expanded = playlistMenuOpen, onDismissRequest = { playlistMenuOpen = false }) {
                                        DropdownMenuItem(text = { Text("Playlist insights and export") }, onClick = {
                                            playlistMenuOpen = false
                                            insightsOpen = true
                                        })
                                    }
                                }
                            }
                            PlaylistMosaic(playlist.artwork, tracks, 156.dp)
                            Text(playlist.name, style = MaterialTheme.typography.headlineMedium,
                                modifier = Modifier.padding(top = 12.dp))
                            if (playlist.description.isNotBlank()) Text(playlist.description, style = MaterialTheme.typography.bodyMedium)
                            Text("${tracks.size} tracks \u00B7 ${durationLabel(tracks.sumOf(Song::durationMs)).ifEmpty { "0:00" }}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(enabled = tracks.isNotEmpty(), onClick = {
                                    viewModel.markPlaylistPlayed(playlist.id)
                                    onCollectionPlay(tracks, playlist.name)
                                }) { Text("Play all") }
                                TextButton(enabled = tracks.isNotEmpty(), onClick = {
                                    val shuffled = tracks.shuffled()
                                    viewModel.markPlaylistPlayed(playlist.id)
                                    onCollectionPlay(shuffled, playlist.name)
                                }) { Text("Shuffle play") }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item { TextButton(enabled = tracks.isNotEmpty(), onClick = { viewModel.enqueuePlaylist(tracks) }) { Text("Add to queue") } }
                                item { TextButton(enabled = tracks.isNotEmpty(), onClick = { viewModel.radio(tracks, playlist.name) }) { Text("Radio") } }
                                item { TextButton(onClick = { renameId = playlist.id; nameDialog = true }) { Text("Edit details") } }
                                item { TextButton(onClick = { deleteId = playlist.id }) { Text("Delete") } }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(playlistQuery, { playlistQuery = it }, label = { Text("Search playlist") },
                            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { page = OnlinePage.SEARCH; playlistId = null; source = SearchSource.ONLINE;
                                selectSearchTracks = true }) { Text("Find songs") }
                            if (tracks.isNotEmpty()) TextButton(onClick = {
                                editingTracks = !editingTracks
                                selectedTracks = emptySet()
                                draftKeys = playlist.keys
                            }) { Text(if (editingTracks) "Done" else "Edit tracks") }
                            if (editingTracks) TextButton(enabled = selectedTracks.isNotEmpty(), onClick = {
                                viewModel.removeSongs(playlist.id, selectedTracks)
                                selectedTracks = emptySet()
                            }) { Text("Remove selected") }
                        }
                    }
                    if (editingTracks) {
                        val byKey = matchingTracks.associateBy(Song::stableSongKey)
                        itemsIndexed(draftKeys.mapNotNull(byKey::get)) { index, song ->
                            val key = song.stableSongKey
                            val drag: ((Int) -> Unit)? = if (playlistQuery.isBlank()) { offset ->
                                val target = index + offset
                                if (index >= 0 && target in draftKeys.indices) {
                                    draftKeys = draftKeys.toMutableList().apply { add(target, removeAt(index)) }
                                }
                            } else null
                            SelectableOnlineTrack(song, key in selectedTracks, {
                                selectedTracks = if (key in selectedTracks) selectedTracks - key else selectedTracks + key
                            }, onMove = drag, onDragFinished = { viewModel.reorderPlaylist(playlist.id, draftKeys) },
                                onDragCancelled = { draftKeys = playlist.keys })
                        }
                    } else {
                        itemsIndexed(matchingTracks, key = { index, song -> "$index-${song.stableSongKey}" }) { _, song -> row(song, true) }
                    }
                    if (matchingTracks.isEmpty()) item {
                        SectionTitle(if (tracks.isEmpty()) "This playlist is empty" else "No matching tracks")
                    }
                    if (!editingTracks && playlistSuggestions.isNotEmpty()) {
                        item { SectionTitle("Suggested for this playlist") }
                        items(playlistSuggestions, key = { "suggested-${it.stableSongKey}" }) { song ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(song.title); Text(song.artist, style = MaterialTheme.typography.bodySmall) }
                                TextButton(onClick = { viewModel.addSongsToPlaylist(playlist.id, listOf(song)) }) { Text("Add") }
                            }
                        }
                    }
                }
                page == OnlinePage.LIBRARY -> {
                    when (filter) {
                        LibraryFilter.FAVOURITES -> {
                            val favourites = library.songs(library.favourites)
                            items(favourites, key = Song::stableSongKey) { row(it, false) }
                            if (favourites.isEmpty()) item { SectionTitle("Favourite a song to save it here") }
                            if (library.hidden.isNotEmpty()) {
                                item { TextButton(onClick = { showHidden = !showHidden }) { Text("Not interested (${library.hidden.size})") } }
                                if (showHidden) items(library.hidden.toList(), key = { "hidden-$it" }) { key ->
                                    val title = library.tracks[key]?.title ?: "Hidden song"
                                    TextButton(onClick = { viewModel.unhide(key) }) { Text("Restore $title") }
                                }
                            }
                        }
                        LibraryFilter.PLAYLISTS -> {
                            item {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Your playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                    Button(onClick = { addPlaylistOpen = true }) {
                                        Icon(Icons.Default.Add, null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Add playlist")
                                    }
                                }
                            }
                            item { OnlineSections(PlaylistSort.entries, playlistSort, PlaylistSort::label) { playlistSort = it } }
                            val sorted = if (playlistSort == PlaylistSort.PLAYED) library.playlists.sortedByDescending { it.playedAt }
                                else library.playlists.sortedByDescending { it.addedAt }
                            items(sorted, key = { it.id }) { entry ->
                                val artwork = library.songs(entry.keys.take(4))
                                Row(
                                    Modifier.fillMaxWidth().clickable { playlistId = entry.id }.padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlaylistMosaic(entry.artwork, artwork, 48.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                        Text("${entry.keys.size} tracks", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (library.playlists.isEmpty()) item { SectionTitle("Create a playlist to collect your favourites") }
                            val listened = library.listening.groupBy { it.key }
                            val smart = listOf(
                                "Most replayed" to library.songs(listened.entries.filter { it.value.sumOf { entry -> entry.plays } >= 2 }
                                    .sortedByDescending { it.value.sumOf { entry -> entry.plays } }.map { it.key }.take(20)),
                                "Played to the end" to library.songs(listened.entries.filter { it.value.sumOf { entry -> entry.completions } > 0 }
                                    .sortedByDescending { it.value.sumOf { entry -> entry.completions } }.map { it.key }.take(20)),
                                "Recently played mix" to library.songs(library.recentTracks.take(20))
                            ).map { (title, tracks) -> title to tracks.filterNot { it.stableSongKey in library.hidden } }
                                .filter { it.second.isNotEmpty() }
                            if (smart.isNotEmpty()) item { SectionTitle("Smart playlists") }
                            items(smart, key = { it.first }) { (title, tracks) ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onCollectionPlay(tracks, title) }, modifier = Modifier.weight(1f)) {
                                        Text("$title \u00B7 ${tracks.size} tracks")
                                    }
                                    TextButton(onClick = { viewModel.savePlaylist(title, tracks) }) { Text("Save") }
                                }
                            }
                        }
                        LibraryFilter.HISTORY -> {
                            val history = library.songs(library.recentTracks)
                            items(history, key = Song::stableSongKey) { row(it, false) }
                            if (history.isEmpty()) item { SectionTitle("Recently played songs will appear here") }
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
}

@Composable
private fun OnlineSongRow(
    song: Song,
    currentKey: String?,
    playing: Boolean,
    onPlay: () -> Unit,
    menu: @Composable () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TrackRow(song, song.stableSongKey == currentKey, playing, onPlay,
            onMoreClick = { expanded = true },
            detail = listOf(if (song.isOnline) "Online" else "On device", durationLabel(song.durationMs))
                .filter(String::isNotBlank).joinToString(" \u00B7 "))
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
        items(entries) { item ->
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
    favourite: Boolean, onPlay: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val artwork = minOf(maxWidth * 0.72f, 260.dp)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ArtworkImage(collection.artwork, size = artwork,
                shape = if (collection.kind == CollectionKind.ARTIST) CircleShape else RoundedCornerShape(14.dp))
            Spacer(Modifier.height(18.dp))
            Text(collection.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (collection.subtitle.isNotBlank()) Text(collection.subtitle, style = MaterialTheme.typography.bodyMedium)
            Text("${collection.songs.size} tracks in results or your library", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPlay) { Text("Play") }
                TextButton(onClick = onRadio) { Text("Radio") }
                if (onFavourite != null) TextButton(onClick = onFavourite) {
                    Text(if (favourite) "Unfavourite" else "Favourite")
                }
            }
        }
    }
}
