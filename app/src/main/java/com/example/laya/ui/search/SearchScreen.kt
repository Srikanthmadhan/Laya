package com.example.laya.ui.search

import android.view.HapticFeedbackConstants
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.data.remote.ArtistDiscographyKind
import com.example.laya.data.remote.LayaCataloguePlaylist
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.TrackRow
import com.example.laya.ui.theme.HarmonyAccentScope
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.online.CollectionKind
import com.example.laya.ui.online.OnlineCollection
import com.example.laya.ui.online.artistCollections
import com.example.laya.ui.online.artistProfileContent
import com.example.laya.ui.online.CataloguePlaylistDialog
import com.example.laya.ui.online.knownCollections
import com.example.laya.ui.online.catalogueCollections
import com.example.laya.ui.online.matchingPersonalPlaylistsForArtist
import com.example.laya.ui.online.rememberAlbumCollection
import com.example.laya.ui.online.rememberArtistProfile
import com.example.laya.ui.online.AlbumCollectionStatus
import com.example.laya.ui.online.songs
import com.example.laya.playback.player.catalogText

@Composable
fun SearchScreen(
    onSongClick: (Song) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (Long) -> Unit,
    onCollectionPlay: (List<Song>, String) -> Unit,
    onCollectionPlayAt: (List<Song>, Int, String, Boolean?) -> Unit = { songs, startIndex, title, _ ->
        onCollectionPlay(songs.drop(startIndex), title)
    },
    onGenreClick: (String) -> Unit,
    onFolderClick: (String) -> Unit,
    onTrackMoreClick: (Song) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    rootReset: Int = 0
) {
    val query by viewModel.searchQuery.collectAsState()
    val categoryFilter by viewModel.categoryFilter.collectAsState()

    val songResults by viewModel.songResults.collectAsState()
    val albumResults by viewModel.albumResults.collectAsState()
    val artistResults by viewModel.artistResults.collectAsState()
    val playlistResults by viewModel.playlistResults.collectAsState()
    val lyricsResults by viewModel.lyricsMatchSongs.collectAsState()

    val genres by viewModel.genres.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val source by viewModel.source.collectAsState()
    HarmonyAccentScope(online = source == SearchScope.ONLINE) {
    val localStatus by viewModel.localStatus.collectAsState()
    val remote by viewModel.remote.collectAsState()
    val online by viewModel.online.collectAsState()
    val onlineSongs = remote.songs.takeIf { remote.query == query.trim() }.orEmpty()
    val pairedSongs = remember(source, songResults, onlineSongs) {
        if (source == SearchScope.ALL) crossSourceMatches(songResults, onlineSongs) else emptyList()
    }
    val pairedOffline = remember(pairedSongs) { pairedSongs.mapTo(hashSetOf()) { it.first.stableSongKey } }
    val pairedOnline = remember(pairedSongs) { pairedSongs.mapTo(hashSetOf()) { it.second.stableSongKey } }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    var handledReset by rememberSaveable { mutableStateOf(rootReset) }
    LaunchedEffect(rootReset) {
        if (handledReset != rootReset) {
            handledReset = rootReset
            selection = null
        }
    }
    var artistSongQuery by rememberSaveable(selection) { mutableStateOf("") }
    var showAllTopSongs by rememberSaveable(selection) { mutableStateOf(false) }
    var discographyFilter by rememberSaveable(selection) { mutableStateOf<ArtistDiscographyKind?>(null) }
    var activeCataloguePlaylist by remember { mutableStateOf<LayaCataloguePlaylist?>(null) }
    val onlinePlaylists = remember(online, query) { online.playlists.sortedMatches(query) { listOf(it.name) } }
    val collections = remember(online, onlineSongs, remote.albums, remote.artists, query) {
        val artists = artistCollections(
            creditedArtistCollections(onlineSongs + online.songs(online.tracks.keys.toList())),
            remote.artists.takeIf { remote.query == query.trim() }.orEmpty()
        )
        val albums = catalogueCollections(knownCollections(online, onlineSongs, CollectionKind.ALBUM),
            remote.albums.takeIf { remote.query == query.trim() }.orEmpty())
        val matches = (artists + albums).sortedMatches(query) { listOf(it.title) }
        val providerIds = remote.albums.takeIf { remote.query == query.trim() }.orEmpty().map { it.id }.toSet()
        val providerArtistIds = remote.artists.takeIf { remote.query == query.trim() }.orEmpty().map { it.id }.toSet()
        (matches +
            albums.filter { it.albumId in providerIds } +
            artists.filter { it.artistId in providerArtistIds }).distinctBy { it.kind to it.key }
    }
    val visibleCollections = collections.filter {
        categoryFilter == SearchResultCategory.ALL ||
            (it.kind == CollectionKind.ARTIST && categoryFilter == SearchResultCategory.ARTISTS) ||
            (it.kind == CollectionKind.ALBUM && categoryFilter == SearchResultCategory.ALBUMS)
    }
    val hasOnlineResults = when (categoryFilter) {
        SearchResultCategory.SONGS -> onlineSongs.isNotEmpty()
        SearchResultCategory.ARTISTS, SearchResultCategory.ALBUMS -> visibleCollections.isNotEmpty()
        SearchResultCategory.PLAYLISTS -> onlinePlaylists.isNotEmpty()
        SearchResultCategory.ALL -> onlineSongs.isNotEmpty() || visibleCollections.isNotEmpty() || onlinePlaylists.isNotEmpty()
        SearchResultCategory.LYRICS -> false
    }
    val selectedCollection = collections.firstOrNull { "${it.kind.name}:${it.key}" == selection }
        ?: selection?.let { sel ->
            when {
                sel.startsWith("ALBUM:album:") -> {
                    val albumId = sel.removePrefix("ALBUM:album:")
                    OnlineCollection("album:$albumId", "Album", "", null, emptyList(), CollectionKind.ALBUM, 0, albumId = albumId)
                }
                sel.startsWith("ARTIST:artist:") -> {
                    val artistId = sel.removePrefix("ARTIST:artist:")
                    OnlineCollection("artist:$artistId", "Artist", "", null, emptyList(), CollectionKind.ARTIST, 0, artistId = artistId)
                }
                else -> null
            }
        }
    val selectedPlaylist = onlinePlaylists.firstOrNull { "playlist:${it.id}" == selection }
    val detailTitle = selectedCollection?.title ?: selectedPlaylist?.name
    val (albumState, retryAlbum) = rememberAlbumCollection(selectedCollection, viewModel::fetchAlbum)
    val artistController = rememberArtistProfile(selectedCollection, viewModel::fetchArtist, viewModel::loadMoreArtistSongs)
    val detailSongs = if (selectedCollection?.kind == CollectionKind.ALBUM && albumState.loading) {
        emptyList()
    } else {
        albumState.songs(selectedCollection?.songs ?: selectedPlaylist?.let { online.songs(it.keys) }.orEmpty())
    }
    val playableSongs = detailSongs.filter(Song::isAvailable)
    val hasOfflineResults = when (categoryFilter) {
        SearchResultCategory.SONGS -> songResults.isNotEmpty()
        SearchResultCategory.ALBUMS -> albumResults.isNotEmpty()
        SearchResultCategory.ARTISTS -> artistResults.isNotEmpty()
        SearchResultCategory.PLAYLISTS -> playlistResults.isNotEmpty()
        SearchResultCategory.LYRICS -> lyricsResults.isNotEmpty()
        SearchResultCategory.ALL -> songResults.isNotEmpty() || albumResults.isNotEmpty() ||
            artistResults.isNotEmpty() || playlistResults.isNotEmpty() || lyricsResults.isNotEmpty()
    }

    val accent = LocalAccentColor.current
    val view = LocalView.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        BackHandler(enabled = detailTitle != null) { selection = null }
        activeCataloguePlaylist?.let { catPlaylist ->
            CataloguePlaylistDialog(
                playlist = catPlaylist,
                fetchDetails = viewModel::fetchCataloguePlaylist,
                onDismiss = { activeCataloguePlaylist = null },
                onPlayAt = onCollectionPlayAt
            )
        }
        if (detailTitle != null) {
            LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
                item {
                    TextButton(onClick = { selection = null }) { Text("Back to search") }
                }
                if (selectedCollection?.kind == CollectionKind.ARTIST) {
                    val artistName = artistController.state.profile?.artist?.name ?: selectedCollection.title
                    val artistId = artistController.state.profile?.artist?.id ?: selectedCollection.artistId
                    val followed = online.favouriteArtists.any { catalogText(it) == catalogText(artistName) }
                    val personal = matchingPersonalPlaylistsForArtist(
                        online.playlists,
                        online::songs,
                        artistId,
                        artistName
                    )
                    artistProfileContent(
                        collection = selectedCollection,
                        controller = artistController,
                        personalPlaylists = personal,
                        personalPlaylistArtwork = { online.songs(it.keys.take(4)) },
                        favourite = followed,
                        showAllTopSongs = showAllTopSongs,
                        onToggleTopSongs = { showAllTopSongs = !showAllTopSongs },
                        songQuery = artistSongQuery,
                        onSongQueryChange = { artistSongQuery = it },
                        discographyFilter = discographyFilter,
                        onDiscographyFilterChange = { discographyFilter = it },
                        onFavourite = { viewModel.toggleArtist(artistName, artistController.state.profile?.songs ?: selectedCollection.songs) },
                        onRadio = { songs, title -> onCollectionPlay(songs, title) },
                        onPlayAt = onCollectionPlayAt,
                        onOpenAlbum = { album -> selection = "ALBUM:album:${album.id}" },
                        onOpenArtist = { rel -> selection = "ARTIST:artist:${rel.id}" },
                        onOpenPersonalPlaylist = { id -> selection = "playlist:$id" },
                        onOpenCataloguePlaylist = { pl -> activeCataloguePlaylist = pl }
                    ) { song, onPlay ->
                        OnlineSearchTrack(song, { onPlay() }, viewModel)
                    }
                } else {
                    item {
                        selectedCollection?.let { collection ->
                            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                                ArtworkImage(
                                    artworkUri = collection.artwork,
                                    size = 112.dp,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }
                        val headerTitle = albumState.details?.album?.title ?: detailTitle
                        Text(headerTitle, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (selectedCollection?.kind == CollectionKind.ALBUM) "Online album" else "Online playlist",
                            Modifier.padding(horizontal = 20.dp)
                        )
                        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { AlbumCollectionStatus(albumState, selectedCollection?.songs?.size ?: 0, retryAlbum) }
                        Row(Modifier.padding(horizontal = 12.dp)) {
                            TextButton(enabled = !albumState.loading && playableSongs.isNotEmpty(), onClick = { onCollectionPlay(playableSongs, headerTitle) }) { Text("Play") }
                            TextButton(enabled = !albumState.loading && playableSongs.isNotEmpty(), onClick = {
                                onCollectionPlayAt(playableSongs, playableSongs.indices.random(), headerTitle, true)
                            }) { Text("Shuffle") }
                        }
                    }
                    items(detailSongs) { song ->
                        val headerTitle = albumState.details?.album?.title ?: detailTitle
                        OnlineSearchTrack(song, { clicked ->
                            val startIdx = playableSongs.indexOfFirst { it.stableSongKey == clicked.stableSongKey }
                            if (startIdx >= 0) {
                                onCollectionPlayAt(playableSongs, startIdx, headerTitle, null)
                            }
                        }, viewModel)
                    }
                }
            }
            return@Column
        }

        OutlinedTextField(
            value = query,
            onValueChange = { viewModel.searchQuery.value = it },
            placeholder = { Text("Search songs, artists, lyrics...") },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = "Search", tint = accent)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.searchQuery.value = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (query.isNotBlank()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchScope.entries) { option ->
                    FilterChip(
                        selected = source == option,
                        onClick = { viewModel.source.value = option },
                        modifier = Modifier.testTag("search-scope-${option.name}"),
                        label = { Text(option.name.lowercase().replaceFirstChar(Char::uppercase)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = MaterialTheme.colorScheme.background
                        ),
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            }
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchResultCategory.entries) { cat ->
                    val selected = categoryFilter == cat
                    FilterChip(
                        selected = selected,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.categoryFilter.value = cat
                        },
                        modifier = Modifier.testTag("search-category-${cat.name}"),
                        label = { Text(cat.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            selectedLabelColor = accent
                        ),
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            }
        }

        // Body Content: Results vs Browse Categories
        if (query.isBlank()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp)
            ) {
                // Recent Searches
                if (recentSearches.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Searches",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = { viewModel.clearRecentSearches() }) {
                                Text("Clear", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    items(recentSearches) { recent ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    viewModel.searchQuery.value = recent
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = recent,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.removeRecentSearch(recent) }
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Delete",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    }
                }

                // Browse Genres Grid
                item {
                    Text(
                        text = "Browse Genres",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }

                item {
                    val genreColors = listOf(
                        Color(0xFF2E2E2E), Color(0xFF383838), Color(0xFF424242), Color(0xFF262626)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val chunks = genres.chunked(2)
                        chunks.forEachIndexed { rIdx, row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                row.forEachIndexed { cIdx, genre ->
                                    val bg = genreColors[(rIdx * 2 + cIdx) % genreColors.size]
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(72.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                onGenreClick(genre)
                                            },
                                        color = bg,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(14.dp),
                                            contentAlignment = Alignment.BottomStart
                                        ) {
                                            Text(
                                                text = genre,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                if (row.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Search Results List
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 120.dp)
            ) {
                if (source != SearchScope.ONLINE && (localStatus != LocalSearchStatus.READY || !hasOfflineResults)) {
                    item {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            when (localStatus) {
                                LocalSearchStatus.LOADING -> Text("Searching offline library…")
                                LocalSearchStatus.READY -> Text("No offline results")
                                LocalSearchStatus.FAILED -> {
                                    Text("Offline search is unavailable")
                                    TextButton(onClick = viewModel::retryLocalSearch) { Text("Retry offline search") }
                                }
                            }
                        }
                    }
                }
                if (pairedSongs.isNotEmpty() && categoryFilter in setOf(SearchResultCategory.ALL, SearchResultCategory.SONGS)) {
                    item {
                        Text("Available offline and online", Modifier.padding(start = 20.dp, top = 12.dp),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    items(pairedSongs, key = { "pair:${it.first.stableSongKey}" }) { (localSong, onlineSong) ->
                        Column {
                            TrackRow(localSong, isCurrentSong = false, isPlaying = false,
                                onClick = { onSongClick(localSong) }, onMoreClick = { onTrackMoreClick(localSong) },
                                detail = "Offline")
                            OnlineSearchTrack(onlineSong, onSongClick, viewModel)
                        }
                    }
                }
                // Songs section
                val unmatchedOffline = songResults.filterNot { it.stableSongKey in pairedOffline }
                if (source != SearchScope.ONLINE && unmatchedOffline.isNotEmpty() && (categoryFilter == SearchResultCategory.ALL || categoryFilter == SearchResultCategory.SONGS)) {
                    item {
                        Text(
                            text = "Offline songs (${unmatchedOffline.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }

                    items(unmatchedOffline) { song ->
                        TrackRow(
                            song = song,
                            isCurrentSong = false,
                            isPlaying = false,
                            onClick = { onSongClick(song) },
                            onMoreClick = { onTrackMoreClick(song) },
                            detail = "Offline"
                        )
                    }
                }

                // Lyrics Matches Section (FTS inside lyrics!)
                if (source != SearchScope.ONLINE && lyricsResults.isNotEmpty() && (categoryFilter == SearchResultCategory.ALL || categoryFilter == SearchResultCategory.LYRICS)) {
                    item {
                        Text(
                            text = "Lyrics Matches (${lyricsResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }

                    items(lyricsResults) { song ->
                        TrackRow(
                            song = song,
                            isCurrentSong = false,
                            isPlaying = false,
                            hasLyrics = true,
                            onClick = { onSongClick(song) },
                            onMoreClick = { onTrackMoreClick(song) }
                        )
                    }
                }

                // Albums section
                if (source != SearchScope.ONLINE && albumResults.isNotEmpty() && (categoryFilter == SearchResultCategory.ALL || categoryFilter == SearchResultCategory.ALBUMS)) {
                    item {
                        Text(
                            text = "Albums (${albumResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }

                    items(albumResults) { album ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAlbumClick(album.key) }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(artworkUri = album.artworkUri, size = 48.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(album.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("${album.artist} • Album", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // Artists section
                if (source != SearchScope.ONLINE && artistResults.isNotEmpty() && (categoryFilter == SearchResultCategory.ALL || categoryFilter == SearchResultCategory.ARTISTS)) {
                    item {
                        Text(
                            text = "Artists (${artistResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }

                    items(artistResults) { artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onArtistClick(artist.key) }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(artworkUri = artist.artworkUri, size = 48.dp, shape = RoundedCornerShape(24.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(artist.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Artist", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (source != SearchScope.ONLINE && categoryFilter in setOf(SearchResultCategory.ALL, SearchResultCategory.PLAYLISTS)) {
                    items(playlistResults, key = { "local-playlist:${it.id}" }) { playlist ->
                        TextButton(onClick = { onPlaylistClick(playlist.id) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text("${playlist.name} • Offline playlist")
                        }
                    }
                }
                if (source != SearchScope.OFFLINE && categoryFilter != SearchResultCategory.LYRICS) {
                    if (categoryFilter in setOf(SearchResultCategory.ALL, SearchResultCategory.SONGS)) {
                        items(onlineSongs.filterNot { it.stableSongKey in pairedOnline }, key = { it.stableSongKey }) { song ->
                            OnlineSearchTrack(song, onSongClick, viewModel)
                        }
                    }
                    items(visibleCollections, key = { "${it.kind.name}:${it.key}" }) { collection ->
                        Row(Modifier.fillMaxWidth().clickable {
                            selection = "${collection.kind.name}:${collection.key}"
                        }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(artworkUri = collection.artwork, size = 48.dp)
                            Text("${collection.title} • Online ${collection.kind.name.lowercase()}",
                                Modifier.padding(start = 12.dp))
                        }
                    }
                    if (categoryFilter in setOf(SearchResultCategory.ALL, SearchResultCategory.PLAYLISTS)) {
                        items(onlinePlaylists, key = { "online-playlist:${it.id}" }) { playlist ->
                            TextButton(onClick = { selection = "playlist:${playlist.id}" },
                                modifier = Modifier.padding(horizontal = 12.dp)) {
                                Text("${playlist.name} • Online playlist")
                            }
                        }
                    }
                    if (remote.query == query.trim()) item {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            when {
                                remote.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                remote.failed -> {
                                    Text(if (hasOnlineResults) "Some online results are unavailable" else "Online search is unavailable")
                                    TextButton(onClick = { viewModel.loadRemote() }) { Text("Retry") }
                                }
                                remote.nextPage != null -> TextButton(onClick = { viewModel.loadRemote() }) { Text("Load more online results") }
                                !hasOnlineResults -> Text("No online results")
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun OnlineSearchTrack(song: Song, onPlay: (Song) -> Unit, viewModel: SearchViewModel) {
    var expanded by remember(song.stableSongKey) { mutableStateOf(false) }
    Box {
        TrackRow(song, isCurrentSong = false, isPlaying = false, onClick = { onPlay(song) },
            onMoreClick = { expanded = true }, detail = "Online")
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = {
                viewModel.playNext(song)
                expanded = false
            })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = {
                viewModel.addToQueue(song)
                expanded = false
            })
        }
    }
}
