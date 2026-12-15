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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.common.TrackRow
import com.example.laya.ui.theme.LocalAccentColor

@Composable
fun LibraryScreen(
    onSongClick: (Song) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGenreClick: (String) -> Unit,
    onFolderClick: (String) -> Unit,
    onPlaylistClick: (Long) -> Unit,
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
                IconButton(onClick = { viewModel.rescanLibrary() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Rescan Library")
                }
                IconButton(onClick = { showSortDialog = true }) {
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

        // Scanning progress bar
        if (isScanning) {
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

        scanIssue?.let { message ->
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Duplicates banner if any exist
        if (duplicates.isNotEmpty()) {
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
            items(LibraryTab.entries) { tab ->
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
                LibraryTab.SONGS -> {
                    if (songs.isEmpty() && !isScanning) {
                        EmptyStateView(
                            title = "No Songs Found",
                            subtitle = "Tap scan to search audio files on your device",
                            buttonText = "Scan Library",
                            onButtonClick = { viewModel.rescanLibrary() }
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                            items(songs) { song ->
                                TrackRow(
                                    song = song,
                                    isCurrentSong = false,
                                    isPlaying = false,
                                    onClick = { onSongClick(song) },
                                    onMoreClick = { onTrackMoreClick(song) }
                                )
                            }
                        }
                    }
                }

                LibraryTab.ALBUMS -> {
                    if (isGridView) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(albums) { album ->
                                Column(modifier = Modifier.clickable { onAlbumClick(album.key) }) {
                                    ArtworkImage(artworkUri = album.artworkUri, size = 160.dp, shape = RoundedCornerShape(12.dp))
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(album.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${album.artist} • ${album.songCount} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                            items(albums) { album ->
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
                        }
                    }
                }

                LibraryTab.ARTISTS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(artists) { artist ->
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
                    }
                }

                LibraryTab.PLAYLISTS -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(playlists) { pl ->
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
                    }
                }

                LibraryTab.GENRES -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                        items(genres) { genre ->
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
                        items(folders) { folder ->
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
                    if (downloads.isEmpty()) {
                        EmptyStateView(
                            title = "No Offline Downloads",
                            subtitle = "Download songs from the Online tab to listen completely offline.",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                            items(downloads) { song ->
                                TrackRow(
                                    song = song,
                                    isCurrentSong = false,
                                    isPlaying = false,
                                    onClick = { onSongClick(song) },
                                    onMoreClick = { onTrackMoreClick(song) }
                                )
                            }
                        }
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
                    LibrarySort.entries.forEach { sort ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.sortOrder.value = sort
                                showSortDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = sortOrder == sort,
                                onClick = {
                                    viewModel.sortOrder.value = sort
                                    showSortDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = accent)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(sort.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() })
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
