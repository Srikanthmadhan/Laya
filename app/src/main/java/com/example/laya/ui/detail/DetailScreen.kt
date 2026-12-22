package com.example.laya.ui.detail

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.DetailHeader
import com.example.laya.ui.common.TrackRow
import com.example.laya.ui.common.PlaylistExportMenu
import com.example.laya.playlistmigration.InsightTrack
import com.example.laya.playlistmigration.insightTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DetailScreen(
    type: DetailType,
    onBackClick: () -> Unit,
    onSongClick: (Song) -> Unit,
    onPlayAll: (List<Song>, String) -> Unit,
    onShuffleAll: (List<Song>, String) -> Unit,
    onTrackMoreClick: (Song) -> Unit,
    onAlbumClick: (String) -> Unit = {},
    viewModel: DetailViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
    onCollectionPlayAt: ((List<Song>, Int, String, Boolean?) -> Unit)? = null,
    onQueuePlaylist: ((List<Song>) -> Unit)? = null,
    onFindSongs: (() -> Unit)? = null,
    highlightedTrackKey: String? = null
) {
    LaunchedEffect(type) {
        viewModel.load(type)
    }

    val title by viewModel.detailTitle.collectAsState()
    val subtitle by viewModel.detailSubtitle.collectAsState()
    val artworkUri by viewModel.artworkUri.collectAsState()
    val tracks by viewModel.tracks.collectAsState()
    val isSaved by viewModel.isSaved.collectAsState()
    val year by viewModel.year.collectAsState()
    val similarAlbums by viewModel.similarAlbums.collectAsState()
    val moreByArtist by viewModel.moreByArtist.collectAsState()
    val popularTracks by viewModel.popularTracks.collectAsState()
    val artistAlbums by viewModel.artistAlbums.collectAsState()
    val appearsOnTracks by viewModel.appearsOnTracks.collectAsState()

    if (type is DetailType.PlaylistDetail) {
        OfflinePlaylistDetails(title, artworkUri, tracks, onBackClick, onSongClick, onPlayAll,
            onShuffleAll, onCollectionPlayAt, onTrackMoreClick, onQueuePlaylist, onFindSongs,
            viewModel::renamePlaylist, viewModel::removeSongFromPlaylist, modifier)
        return
    }

    val totalDurationMs = tracks.sumOf { it.durationMs }
    val totalMinutes = totalDurationMs / 60000L

    val view = LocalView.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 140.dp)
    ) {
        // Collapsible Header with Solid Opaque Theme Background
        item {
            DetailHeader(
                title = title,
                subtitle = subtitle,
                artworkUri = artworkUri,
                year = year,
                songCount = tracks.size,
                isSaved = isSaved,
                onBackClick = onBackClick,
                onPlayClick = {
                    if (tracks.isNotEmpty()) {
                        onPlayAll(tracks, title)
                    }
                },
                onShuffleClick = {
                    if (tracks.isNotEmpty()) {
                        val startIdx = tracks.indices.random()
                        if (onCollectionPlayAt != null) {
                            onCollectionPlayAt(tracks, startIdx, title, true)
                        } else {
                            onShuffleAll(tracks.shuffled(), title)
                        }
                    }
                },
                onToggleSave = { viewModel.toggleSave() }
            )
        }

        if (type is DetailType.PlaylistDetail) {
            item {
                val exportTracks by produceState<List<InsightTrack>?>(null, tracks) {
                    value = withContext(Dispatchers.Default) { tracks.mapIndexed { index, song -> song.insightTrack(index) } }
                }
                exportTracks?.let { PlaylistExportMenu(title, it) }
            }
        }

        // Artist Detail Custom Shelves: Popular, Albums, Appears On
        if (type is DetailType.ArtistDetail) {
            // 1. Popular Shelf
            if (popularTracks.isNotEmpty()) {
                item {
                    Text(
                        text = "Popular",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }

                itemsIndexed(popularTracks, key = { _, s -> "popular:${s.stableSongKey}" }) { index, song ->
                    TrackRow(
                        song = song,
                        isCurrentSong = false,
                        isPlaying = false,
                        index = index + 1,
                        onClick = {
                            if (onCollectionPlayAt != null) onCollectionPlayAt(popularTracks, index, title, null)
                            else onSongClick(song)
                        },
                        onMoreClick = { onTrackMoreClick(song) }
                    )
                }
            }

            // 2. Albums Shelf
            if (artistAlbums.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(vertical = 12.dp)) {
                        Text(
                            text = "Albums",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(artistAlbums, key = { it.key }) { album ->
                                Column(
                                    modifier = Modifier
                                        .width(130.dp)
                                        .clickable {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            onAlbumClick(album.key)
                                        }
                                ) {
                                    ArtworkImage(
                                        artworkUri = album.artworkUri,
                                        size = 130.dp,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = album.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (album.year > 0) "${album.year} • ${album.songCount} songs" else "${album.songCount} songs",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Appears On Shelf
            if (appearsOnTracks.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(vertical = 12.dp)) {
                        Text(
                            text = "Appears On",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(appearsOnTracks, key = { "appears:${it.stableSongKey}" }) { song ->
                                Column(
                                    modifier = Modifier
                                        .width(130.dp)
                                        .clickable {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            onSongClick(song)
                                        }
                                ) {
                                    ArtworkImage(
                                        artworkUri = song.artworkUri,
                                        size = 130.dp,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Section header for All Songs
            if (tracks.isNotEmpty()) {
                item {
                    Text(
                        text = "All Songs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            }
        }

        // Tracks List
        itemsIndexed(tracks, key = { index, song -> "track:$index:${song.stableSongKey}" }) { index, song ->
            TrackRow(
                song = song,
                isCurrentSong = false,
                isPlaying = false,
                index = index + 1,
                highlighted = song.stableSongKey == highlightedTrackKey,
                onClick = {
                    if (onCollectionPlayAt != null) onCollectionPlayAt(tracks, index, title, null)
                    else onSongClick(song)
                },
                onMoreClick = { onTrackMoreClick(song) }
            )
        }

        // Track list footer "N songs • X min"
        if (tracks.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = "${tracks.size} songs • $totalMinutes min",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // "You might also like" horizontal shelf of other albums
        if (similarAlbums.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = "You might also like",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(similarAlbums, key = { "similar:${it.key}" }) { album ->
                            Column(
                                modifier = Modifier
                                    .width(130.dp)
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        onAlbumClick(album.key)
                                    }
                            ) {
                                ArtworkImage(
                                    artworkUri = album.artworkUri,
                                    size = 130.dp,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = album.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = album.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // "More by <artist>" when available
        if (moreByArtist.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = "More by $subtitle",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(moreByArtist, key = { "more:${it.key}" }) { album ->
                            Column(
                                modifier = Modifier
                                    .width(130.dp)
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        onAlbumClick(album.key)
                                    }
                            ) {
                                ArtworkImage(
                                    artworkUri = album.artworkUri,
                                    size = 130.dp,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = album.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${album.year}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
