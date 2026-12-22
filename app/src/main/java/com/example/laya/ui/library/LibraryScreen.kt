package com.example.laya.ui.library

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.common.TrackRow
import com.example.laya.ui.common.onlineDownloadsContent
import com.example.laya.ui.theme.HarmonyAccentScope
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.online.knownCollections

@Composable
internal fun LibraryScreen(
    onSongClick: (Song) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGenreClick: (String) -> Unit,
    onFolderClick: (String) -> Unit,
    onPlaylistClick: (Long) -> Unit,
    onOnlinePlaylistClick: (String) -> Unit,
    onOnlineCollectionClick: (CollectionKind, String) -> Unit,
    onManageOnline: () -> Unit,
    onNavigateDuplicates: () -> Unit,
    onTrackMoreClick: (Song) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val selectedTab by viewModel.selectedTab.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val isGridView by viewModel.isGridView.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val scanIssue by viewModel.scanIssue.collectAsState()
    val duplicates by viewModel.duplicates.collectAsState()

    val songs by viewModel.allSongs.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val artists by viewModel.artists.collectAsState()
    val genres by viewModel.genres.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val downloads by viewModel.downloadedSongs.collectAsState()
    val downloadRecords by viewModel.onlineDownloads.collectAsState()
    val wifiOnlyDownloads by viewModel.wifiOnlyDownloads.collectAsState()
    var selectingDownloads by remember { mutableStateOf(false) }
    var selectedDownloadKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    val source by viewModel.source.collectAsState()
    HarmonyAccentScope(online = source == LibrarySource.ONLINE) {
    val online by viewModel.onlineLibrary.collectAsState()
    val onlineSongs = remember(online) { online.songs(online.tracks.keys.toList()) }
    val onlineAlbums = remember(online) { knownCollections(online, emptyList(), CollectionKind.ALBUM) }
    val onlineArtists = remember(online) { knownCollections(online, emptyList(), CollectionKind.ARTIST) }
    val showLocal = source != LibrarySource.ONLINE
    val showOnline = source != LibrarySource.OFFLINE
    val supportedSorts = when (selectedTab) {
        LibraryTab.SONGS -> if (source == LibrarySource.OFFLINE) LibrarySort.entries else LibrarySort.entries.filterNot { it == LibrarySort.TITLE_DESC }
        LibraryTab.FAVOURITES, LibraryTab.DOWNLOADS -> LibrarySort.entries.filterNot { it == LibrarySort.TITLE_DESC }
        LibraryTab.ALBUMS -> listOf(LibrarySort.TITLE, LibrarySort.ARTIST)
        LibraryTab.PLAYLISTS -> listOf(LibrarySort.TITLE, LibrarySort.DATE_ADDED)
        LibraryTab.ARTISTS, LibraryTab.GENRES, LibraryTab.FOLDERS -> listOf(LibrarySort.TITLE)
    }
    val displayedSort = sortOrder.takeIf { it in supportedSorts } ?: LibrarySort.TITLE
    val localAlbumsSorted = remember(albums, displayedSort) {
        albums.sortedBy {
            (if (displayedSort == LibrarySort.ARTIST) it.artist else it.title).lowercase()
        }
    }
    val onlineAlbumsSorted = remember(onlineAlbums, displayedSort) {
        onlineAlbums.sortedBy {
            (if (displayedSort == LibrarySort.ARTIST) it.subtitle else it.title).lowercase()
        }
    }
    val localPlaylistsSorted = remember(playlists, displayedSort) {
        if (displayedSort == LibrarySort.DATE_ADDED) playlists.sortedByDescending { it.createdAt }
        else playlists.sortedBy { it.name.lowercase() }
    }
    val onlinePlaylistsSorted = remember(online.playlists, displayedSort) {
        if (displayedSort == LibrarySort.DATE_ADDED) online.playlists.sortedByDescending { it.addedAt }
        else online.playlists.sortedBy { it.name.lowercase() }
    }
    val onlineArtistsSorted = remember(onlineArtists) {
        onlineArtists.sortedBy { it.title.lowercase() }
    }
    val downloadKeys = remember(downloads) { downloads.mapTo(hashSetOf(), Song::stableSongKey) }
    val locale = LocalConfiguration.current.locales[0] ?: java.util.Locale.ROOT
    val combinedSongs = remember(songs, onlineSongs, source, selectedTab, displayedSort, downloadKeys, online.listening, locale) {
        val visible = songs.filter { song ->
            val downloaded = song.stableSongKey in downloadKeys
            (downloaded && showOnline) || (!downloaded && showLocal)
        } + if (showOnline) onlineSongs else emptyList()
        when (displayedSort) {
            LibrarySort.TITLE -> if (source == LibrarySource.OFFLINE && selectedTab == LibraryTab.SONGS)
                sortAlphabeticalSongs(visible, locale, descending = false)
            else visible.sortedBy { it.title.lowercase() }
            LibrarySort.TITLE_DESC -> sortAlphabeticalSongs(visible, locale, descending = true)
            LibrarySort.ARTIST -> visible.sortedBy { it.artist.lowercase() }
            LibrarySort.DATE_ADDED -> visible.sortedByDescending(Song::dateAdded)
            LibrarySort.PLAY_COUNT -> {
                val plays = online.listening.groupBy { it.key }.mapValues { (_, entries) -> entries.sumOf { it.plays } }
                visible.sortedByDescending { if (it.isOnline) plays[it.stableSongKey] ?: 0 else it.playCount }
            }
            LibrarySort.DURATION -> visible.sortedByDescending(Song::durationMs)
        }
    }

    val accent = LocalAccentColor.current
    val view = LocalView.current

    var showSortDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Library Header: Title, Rescan, Sort, Grid/List toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.displayMedium.copy(fontSize = 28.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showLocal) IconButton(onClick = { viewModel.rescanLibrary() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Rescan Library")
                }
                if (supportedSorts.size > 1) IconButton(onClick = { showSortDialog = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                }
                IconButton(onClick = { viewModel.toggleGridView() }) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = "Toggle Grid/List View"
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibrarySource.entries, key = { it.name }) { option ->
                FilterChip(selected = source == option, onClick = {
                    viewModel.source.value = option
                    if ((option == LibrarySource.ONLINE && selectedTab in setOf(LibraryTab.FOLDERS, LibraryTab.GENRES)) ||
                        (option == LibrarySource.OFFLINE && selectedTab == LibraryTab.DOWNLOADS)) {
                        viewModel.selectedTab.value = LibraryTab.SONGS
                    }
                }, modifier = Modifier.testTag("library-source-${option.name}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent,
                        selectedLabelColor = MaterialTheme.colorScheme.background
                    ),
                    shape = RoundedCornerShape(20.dp),
                    label = { Text(option.name.lowercase().replaceFirstChar(Char::uppercase)) })
            }
        }
        if (showOnline) {
            TextButton(onClick = onManageOnline, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Manage online playlists and imports")
            }
        }

        // Scanning progress bar
        if (isScanning && showLocal) {
            val (count, total) = scanProgress
            val progress = if (total > 0) count.toFloat() / total.toFloat() else 0f
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = accent
                )
                Text(
                    text = "Scanning library: $count / $total songs...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        scanIssue?.takeIf { showLocal }?.let { message ->
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Duplicates banner if any exist
        if (showLocal && duplicates.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onNavigateDuplicates() },
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "${duplicates.size} possible duplicate songs detected",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Review", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        // Filter Chips (Playlists, Albums, Artists, Genres, Folders, Songs, Downloads)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = LibraryTab.entries.filter {
                    (showLocal || it !in setOf(LibraryTab.FOLDERS, LibraryTab.GENRES)) &&
                        (showOnline || it != LibraryTab.DOWNLOADS)
                },
                key = { it.name }
            ) { tab ->
                val selected = selectedTab == tab
                FilterChip(
                    selected = selected,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        viewModel.selectedTab.value = tab
                    },
                    label = { Text(tab.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent,
                        selectedLabelColor = MaterialTheme.colorScheme.background
                    ),
                    shape = RoundedCornerShape(20.dp)
                )
            }
        }

        // Tab Content
        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                LibraryTab.SONGS, LibraryTab.FAVOURITES -> {
                    val items = if (selectedTab == LibraryTab.FAVOURITES) combinedSongs.filter(Song::isLiked) else combinedSongs
                    if (items.isEmpty() && !isScanning && selectedTab == LibraryTab.SONGS && showLocal) {
                        EmptyStateView(
                            title = "No Songs Found",
                            subtitle = "Tap scan to search audio files on your device",
                            buttonText = "Scan Library",
                            onButtonClick = { viewModel.rescanLibrary() }
                        )
                    } else {
                        val alphabetical = source == LibrarySource.OFFLINE && selectedTab == LibraryTab.SONGS &&
                            displayedSort in setOf(LibrarySort.TITLE, LibrarySort.TITLE_DESC) && items.isNotEmpty()
                        val listState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            Row(Modifier.fillMaxSize()) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(bottom = 120.dp)
                                ) {
                                    if (items.isEmpty()) item {
                                        Text(if (selectedTab == LibraryTab.FAVOURITES) "No favourites yet" else "No saved online songs",
                                            Modifier.padding(20.dp))
                                    }
                                    items(items, key = { "${it.isOnline}:${it.stableSongKey}" }) { song ->
                                        if (song.isOnline) {
                                            OnlineLibraryTrack(song, onSongClick, viewModel)
                                        } else {
                                            TrackRow(song, isCurrentSong = false, isPlaying = false,
                                                onClick = { onSongClick(song) }, onMoreClick = { onTrackMoreClick(song) },
                                                detail = if (song.stableSongKey in downloadKeys) "Online download" else "Offline")
                                        }
                                    }
                                }
                                if (alphabetical) {
                                    AlphabeticalRail(
                                        songs = items,
                                        listState = listState
                                    )
                                }
                            }
                        }
                    }
                }

                LibraryTab.ALBUMS -> {
                    if (isGridView) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 150.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(localAlbumsSorted.takeIf { showLocal }.orEmpty(), key = { "local-album:${it.key}" }) { album ->
                                Column(modifier = Modifier.clickable { onAlbumClick(album.key) }) {
                                    ArtworkImage(artworkUri = album.artworkUri, size = 160.dp, shape = RoundedCornerShape(12.dp))
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(album.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${album.artist} • ${album.songCount} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(onlineAlbumsSorted.takeIf { showOnline }.orEmpty(), key = { "online-album:${it.key}" }) { album ->
                                Column(Modifier.clickable { onOnlineCollectionClick(CollectionKind.ALBUM, album.key) }) {
                                    ArtworkImage(artworkUri = album.artwork, size = 150.dp, shape = RoundedCornerShape(12.dp))
                                    Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Online album", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                            items(localAlbumsSorted.takeIf { showLocal }.orEmpty(), key = { "local-album:${it.key}" }) { album ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { onAlbumClick(album.key) }.padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArtworkImage(artworkUri = album.artworkUri, size = 52.dp)
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column {
                                        Text(album.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text("${album.artist} • ${album.songCount} songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            items(onlineAlbumsSorted.takeIf { showOnline }.orEmpty(), key = { "online-album:${it.key}" }) { album ->
                                OnlineLibraryEntry(album.title, "Online album", album.artwork) {
                                    onOnlineCollectionClick(CollectionKind.ALBUM, album.key)
                                }
                            }
                        }
                    }
                }

                LibraryTab.ARTISTS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(artists.takeIf { showLocal }.orEmpty(), key = { "local-artist:${it.key}" }) { artist ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onArtistClick(artist.key) }.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkImage(artworkUri = artist.artworkUri, size = 52.dp, shape = RoundedCornerShape(26.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(artist.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${artist.songCount} songs • ${artist.albumCount} albums", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(onlineArtistsSorted.takeIf { showOnline }.orEmpty(), key = { "online-artist:${it.key}" }) { artist ->
                            OnlineLibraryEntry(artist.title, "Online artist", artist.artwork) {
                                onOnlineCollectionClick(CollectionKind.ARTIST, artist.key)
                            }
                        }
                    }
                }

                LibraryTab.PLAYLISTS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(localPlaylistsSorted.takeIf { showLocal }.orEmpty(), key = { "local-playlist:${it.id}" }) { pl ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onPlaylistClick(pl.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkImage(artworkUri = pl.customCoverUri, size = 52.dp)
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(pl.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${pl.songCount} songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(onlinePlaylistsSorted.takeIf { showOnline }.orEmpty(), key = { "online-playlist:${it.id}" }) { playlist ->
                            OnlineLibraryEntry(playlist.name, "Online playlist", playlist.artwork) {
                                onOnlinePlaylistClick(playlist.id)
                            }
                        }
                    }
                }

                LibraryTab.GENRES -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(genres, key = { it }) { genre ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onGenreClick(genre) }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = accent)
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(genre, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                LibraryTab.FOLDERS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(folders, key = { it }) { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onFolderClick(folder) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(folder.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                LibraryTab.DOWNLOADS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        onlineDownloadsContent(
                            records = downloadRecords,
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
                            onPlayAll = { list -> list.firstOrNull()?.let(onSongClick) },
                            songMenu = { song, onPlay ->
                                TrackRow(
                                    song = song,
                                    isCurrentSong = false,
                                    isPlaying = false,
                                    onClick = onPlay,
                                    onMoreClick = { onTrackMoreClick(song) },
                                    detail = "Online download"
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    // Sort dialog
    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            shape = RoundedCornerShape(20.dp),
            title = { Text("Sort Library", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    supportedSorts.forEach { sort ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.sortOrder.value = sort
                                showSortDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = displayedSort == sort,
                                onClick = {
                                    viewModel.sortOrder.value = sort
                                    showSortDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = accent)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(when (sort) {
                                LibrarySort.TITLE -> if (source == LibrarySource.OFFLINE && selectedTab == LibraryTab.SONGS) "Title (A?Z)" else "Title"
                                LibrarySort.TITLE_DESC -> "Title (Z?A)"
                                else -> sort.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                            })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSortDialog = false }) { Text("Cancel") }
            }
        )
    }
    }
}

@Composable
private fun OnlineLibraryEntry(title: String, label: String, artwork: String?, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ArtworkImage(artworkUri = artwork, size = 52.dp)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun OnlineLibraryTrack(song: Song, play: (Song) -> Unit, viewModel: LibraryViewModel) {
    var menu by remember(song.stableSongKey) { mutableStateOf(false) }
    Box {
        TrackRow(song, isCurrentSong = false, isPlaying = false, onClick = { play(song) },
            onMoreClick = { menu = true }, detail = "Online")
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { viewModel.playNext(song); menu = false })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { viewModel.addToQueue(song); menu = false })
            DropdownMenuItem(text = { Text(if (song.isLiked) "Remove favourite" else "Add to favourites") },
                onClick = { viewModel.toggleOnlineFavourite(song); menu = false })
        }
    }
}
