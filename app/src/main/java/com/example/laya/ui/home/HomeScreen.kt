package com.example.laya.ui.home

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.laya.domain.model.Album
import com.example.laya.ui.common.ArtworkImage
import com.example.laya.ui.common.EmptyStateView
import com.example.laya.ui.theme.LocalAccentColor
import java.util.Calendar

@Composable
fun HomeScreen(
    onNavigateSettings: () -> Unit,
    onAlbumClick: (String) -> Unit,
    onResumeOffline: (() -> Unit)? = null,
    viewModel: HomeViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val recentlyPlayed by viewModel.recentlyPlayedAlbums.collectAsState()
    val recentlyAdded by viewModel.recentlyAddedAlbums.collectAsState()
    val mostPlayed by viewModel.mostPlayedAlbums.collectAsState()
    val favorites by viewModel.favoriteAlbums.collectAsState()
    val madeForYou by viewModel.madeForYouAlbums.collectAsState()

    val accent = LocalAccentColor.current
    val view = LocalView.current


    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (hour) {
            in 4..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 140.dp)
    ) {
        // Greeting & Settings Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 26.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = onNavigateSettings) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (onResumeOffline != null) item {
            androidx.compose.material3.TextButton(onClick = onResumeOffline, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Continue offline queue")
            }
        }

        // 2-column shortcut tiles for recently played / favorite albums (Spotify-style)
        val shortcutAlbums = if (recentlyPlayed.isNotEmpty()) recentlyPlayed.take(6) else favorites.take(6)
        if (shortcutAlbums.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    val chunked = shortcutAlbums.chunked(2)
                    chunked.forEach { rowAlbums ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowAlbums.forEach { album ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(56.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            onAlbumClick(album.key)
                                        },
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ArtworkImage(
                                            artworkUri = album.artworkUri,
                                            size = 56.dp,
                                            shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                        ) {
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
                            if (rowAlbums.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Shelf 1: Recently Played Albums
        if (recentlyPlayed.isNotEmpty()) {
            item {
                AlbumShelf(
                    title = "Recently Played Albums",
                    albums = recentlyPlayed,
                    onAlbumClick = { onAlbumClick(it.key) }
                )
            }
        }

        // Shelf 2: Favorites (Album Cards)
        if (favorites.isNotEmpty()) {
            item {
                AlbumShelf(
                    title = "Favorites",
                    albums = favorites,
                    onAlbumClick = { onAlbumClick(it.key) }
                )
            }
        }

        // Shelf 3: Made For You (Albums generated from history)
        if (madeForYou.isNotEmpty()) {
            item {
                AlbumShelf(
                    title = "Made For You",
                    albums = madeForYou,
                    onAlbumClick = { onAlbumClick(it.key) }
                )
            }
        }

        // Shelf 4: Most Played Albums
        if (mostPlayed.isNotEmpty()) {
            item {
                AlbumShelf(
                    title = "Most Played Albums",
                    albums = mostPlayed,
                    onAlbumClick = { onAlbumClick(it.key) }
                )
            }
        }

        // Shelf 5: Recently Added
        if (recentlyAdded.isNotEmpty()) {
            item {
                AlbumShelf(
                    title = "Recently Added",
                    albums = recentlyAdded,
                    onAlbumClick = { onAlbumClick(it.key) }
                )
            }
        }

        // Empty state if library is empty
        if (recentlyPlayed.isEmpty() && recentlyAdded.isEmpty() && favorites.isEmpty()) {
            item {
                EmptyStateView(
                    title = "Welcome to LAYA",
                    subtitle = "Scan your local library to start listening to your favorite albums.",
                    buttonText = "Scan Library",
                    onButtonClick = { viewModel.rescan() },
                    modifier = Modifier.padding(top = 40.dp)
                )
            }
        }
    }
}

@Composable
fun AlbumShelf(
    title: String,
    albums: List<Album>,
    onAlbumClick: (Album) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current

    Column(modifier = modifier.padding(vertical = 12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(albums.take(15)) { album ->
                Column(
                    modifier = Modifier
                        .width(136.dp)
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onAlbumClick(album)
                        }
                ) {
                    ArtworkImage(
                        artworkUri = album.artworkUri,
                        size = 136.dp,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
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
