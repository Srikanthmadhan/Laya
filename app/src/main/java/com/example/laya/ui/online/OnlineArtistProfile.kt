package com.example.laya.ui.online

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.laya.data.remote.ArtistDiscographyKind
import com.example.laya.data.remote.ArtistSongSort
import com.example.laya.data.remote.LayaAlbum
import com.example.laya.data.remote.LayaArtist
import com.example.laya.data.remote.LayaArtistProfile
import com.example.laya.data.remote.LayaCataloguePlaylist
import com.example.laya.data.repository.OnlinePlaylist
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import com.example.laya.ui.common.ArtworkImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

private const val INITIAL_TOP_SONGS = 8

internal data class ArtistProfileState(
    val key: String? = null,
    val profile: LayaArtistProfile? = null,
    val sort: ArtistSongSort = ArtistSongSort.POPULARITY,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val failed: Boolean = false
)

internal class ArtistProfileController(
    val state: ArtistProfileState,
    val retry: () -> Unit,
    val changeSort: (ArtistSongSort) -> Unit,
    val loadMoreSongs: () -> Unit
)

@Composable
internal fun rememberArtistProfile(
    collection: OnlineCollection?,
    fetchProfile: suspend (OnlineCollection, ArtistSongSort) -> Result<LayaArtistProfile>,
    loadMore: suspend (LayaArtistProfile) -> Result<LayaArtistProfile>
): ArtistProfileController {
    val artist = collection?.takeIf { it.kind == CollectionKind.ARTIST }
    val scope = rememberCoroutineScope()
    var sort by remember(artist?.key) { mutableStateOf(ArtistSongSort.POPULARITY) }
    var attempt by remember(artist?.key) { mutableIntStateOf(0) }
    var state by remember(artist?.key) {
        mutableStateOf(ArtistProfileState(key = artist?.key, sort = sort, loading = artist != null))
    }
    var moreJob by remember(artist?.key) { mutableStateOf<Job?>(null) }

    LaunchedEffect(artist?.key, sort, attempt) {
        moreJob?.cancel()
        if (artist == null) {
            state = ArtistProfileState(key = null)
            return@LaunchedEffect
        }
        state = state.copy(key = artist.key, sort = sort, loading = true, loadingMore = false, failed = false)
        val result = fetchProfile(artist, sort)
        state = result.fold(
            onSuccess = { profile ->
                ArtistProfileState(key = artist.key, profile = profile, sort = sort, loading = false, failed = false)
            },
            onFailure = {
                ArtistProfileState(key = artist.key, profile = state.profile, sort = sort, loading = false, failed = true)
            }
        )
    }

    DisposableEffect(artist?.key) {
        onDispose { moreJob?.cancel() }
    }

    return ArtistProfileController(
        state = state,
        retry = { attempt++ },
        changeSort = { nextSort -> if (nextSort != sort) sort = nextSort },
        loadMoreSongs = {
            val activeProfile = state.profile
            if (activeProfile != null && activeProfile.hasMoreSongs && !state.loadingMore) {
                val targetKey = state.key
                val targetSort = state.sort
                moreJob?.cancel()
                moreJob = scope.launch {
                    state = state.copy(loadingMore = true)
                    val result = loadMore(activeProfile)
                    if (state.key == targetKey && state.sort == targetSort) {
                        state = result.fold(
                            onSuccess = { updated -> state.copy(profile = updated, loadingMore = false) },
                            onFailure = { state.copy(loadingMore = false) }
                        )
                    }
                }
            }
        }
    )
}

internal fun matchingPersonalPlaylistsForArtist(
    playlists: List<OnlinePlaylist>,
    songsByKey: (List<String>) -> List<Song>,
    artistId: String?,
    artistName: String
): List<OnlinePlaylist> {
    val targetName = catalogText(artistName)
    return playlists.filter { playlist ->
        songsByKey(playlist.keys).any { song ->
            (artistId != null && song.catalogueArtistId == artistId) ||
                (targetName.isNotEmpty() && ArtistCreditParser.parse(song.artist, song.title).any {
                    it.key == targetName || catalogText(it.name) == targetName
                })
        }
    }
}

internal fun LazyListScope.artistProfileContent(
    collection: OnlineCollection,
    controller: ArtistProfileController,
    personalPlaylists: List<OnlinePlaylist>,
    personalPlaylistArtwork: (OnlinePlaylist) -> List<Song>,
    favourite: Boolean,
    showAllTopSongs: Boolean,
    onToggleTopSongs: () -> Unit,
    songQuery: String,
    onSongQueryChange: (String) -> Unit,
    discographyFilter: ArtistDiscographyKind?,
    onDiscographyFilterChange: (ArtistDiscographyKind?) -> Unit,
    onFavourite: () -> Unit,
    onRadio: (List<Song>, String) -> Unit,
    onPlayAt: (List<Song>, Int, String, Boolean?) -> Unit,
    onOpenAlbum: (LayaAlbum) -> Unit,
    onOpenArtist: (LayaArtist) -> Unit,
    onOpenPersonalPlaylist: (String) -> Unit,
    onOpenCataloguePlaylist: (LayaCataloguePlaylist) -> Unit,
    trackRow: @Composable (Song, () -> Unit) -> Unit
) {
    val profile = controller.state.profile
    val artistName = profile?.artist?.name ?: collection.title
    val artwork = profile?.artist?.artwork ?: collection.artwork
    val artistId = profile?.artist?.id ?: collection.artistId
    val topSongs = profile?.topSongs ?: collection.songs
    val allSongsRaw = profile?.songs ?: collection.songs
    val playableAll = allSongsRaw.filter(Song::isAvailable)

    item(key = "artist-header-${collection.key}") {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            val heroSize = minOf(maxWidth * 0.62f, 220.dp)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ArtworkImage(artwork, size = heroSize, shape = CircleShape)
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        artistName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (profile?.artist?.isVerified == true) {
                        Icon(
                            Icons.Default.Verified,
                            contentDescription = "Verified artist",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                val platformLocale = LocalConfiguration.current.locales[0]
                val metaLine = buildList {
                    profile?.artist?.subtitle?.let { add(it) }
                    profile?.artist?.followerCount?.let {
                        add("${NumberFormat.getIntegerInstance(platformLocale).format(it)} followers")
                    }
                }.joinToString(" · ")
                if (metaLine.isNotBlank()) {
                    Text(
                        metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !controller.state.loading && playableAll.isNotEmpty(),
                        onClick = { onPlayAt(playableAll, 0, artistName, false) }
                    ) { Text("Play") }
                    TextButton(
                        enabled = !controller.state.loading && playableAll.isNotEmpty(),
                        onClick = { onPlayAt(playableAll, playableAll.indices.random(), artistName, true) }
                    ) { Text("Shuffle") }
                    TextButton(
                        enabled = !controller.state.loading && playableAll.isNotEmpty(),
                        onClick = { onRadio(playableAll, artistName) }
                    ) { Text("Radio") }
                    TextButton(onClick = onFavourite) {
                        Text(if (favourite) "Following" else "Follow")
                    }
                }
            }
        }
    }

    if (controller.state.loading && profile == null) {
        item(key = "artist-skeleton-progress") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading artist catalogue...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(5, key = { "artist-skeleton-$it" }) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(52.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            )
        }
        return
    }

    if (controller.state.failed && profile == null) {
        item(key = "artist-error") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    "Artist catalogue couldn't be loaded." +
                        if (collection.songs.isNotEmpty()) " Showing ${collection.songs.size} known tracks." else "",
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = controller.retry) { Text("Retry artist") }
            }
        }
    }

    if (topSongs.isNotEmpty()) {
        val visibleTop = if (showAllTopSongs) topSongs else topSongs.take(INITIAL_TOP_SONGS)
        val playableTop = topSongs.filter(Song::isAvailable)
        item(key = "artist-top-heading") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Top songs", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (topSongs.size > INITIAL_TOP_SONGS) {
                    TextButton(onClick = onToggleTopSongs) {
                        Text(if (showAllTopSongs) "Show fewer" else "See all (${topSongs.size})")
                    }
                }
            }
        }
        itemsIndexed(visibleTop, key = { _, song -> "top-${song.stableSongKey}" }) { _, song ->
            trackRow(song) {
                val startIdx = playableTop.indexOfFirst { it.stableSongKey == song.stableSongKey }
                if (startIdx >= 0) onPlayAt(playableTop, startIdx, artistName, null)
            }
        }
    }

    if (allSongsRaw.isNotEmpty()) {
        val queryTrimmed = songQuery.trim()
        val filteredAll = if (queryTrimmed.isEmpty()) allSongsRaw else {
            allSongsRaw.filter {
                it.title.contains(queryTrimmed, ignoreCase = true) ||
                    it.album.contains(queryTrimmed, ignoreCase = true) ||
                    it.artist.contains(queryTrimmed, ignoreCase = true)
            }
        }
        val playableFiltered = filteredAll.filter(Song::isAvailable)
        item(key = "artist-all-songs-header") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "All songs (${allSongsRaw.size}${if (profile?.hasMoreSongs == true) "+" else ""})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = songQuery,
                    onValueChange = onSongQueryChange,
                    placeholder = { Text("Search songs by $artistName") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ArtistSongSort.entries, key = { it.name }) { option ->
                        FilterChip(
                            selected = controller.state.sort == option,
                            onClick = { controller.changeSort(option) },
                            label = { Text(option.label) }
                        )
                    }
                }
                if (controller.state.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        if (filteredAll.isEmpty()) {
            item(key = "artist-all-empty") {
                Text(
                    "No matching songs in loaded catalogue",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            itemsIndexed(filteredAll, key = { _, song -> "all-${song.stableSongKey}" }) { _, song ->
                trackRow(song) {
                    val startIdx = playableFiltered.indexOfFirst { it.stableSongKey == song.stableSongKey }
                    if (startIdx >= 0) onPlayAt(playableFiltered, startIdx, artistName, null)
                }
            }
        }
        if (profile?.hasMoreSongs == true) {
            item(key = "artist-load-more") {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                    if (controller.state.loadingMore) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        TextButton(onClick = controller.loadMoreSongs) { Text("Load more songs") }
                    }
                }
            }
        }
    }

    val discography = profile?.discography.orEmpty()
    if (discography.isNotEmpty()) {
        val availableKinds = ArtistDiscographyKind.entries.filter { kind -> discography.any { it.kind == kind } }
        val activeFilter = discographyFilter?.takeIf { it in availableKinds }
        val visibleReleases = if (activeFilter == null) discography else discography.filter { it.kind == activeFilter }

        item(key = "artist-discography") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Discography", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (availableKinds.size > 1) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "disc-all") {
                            FilterChip(selected = activeFilter == null, onClick = { onDiscographyFilterChange(null) }, label = { Text("All (${discography.size})") })
                        }
                        items(availableKinds, key = { it.name }) { kind ->
                            FilterChip(selected = activeFilter == kind, onClick = { onDiscographyFilterChange(kind) }, label = { Text(kind.label) })
                        }
                    }
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(visibleReleases, key = { index, release -> "${release.album.id}-$index" }) { _, release ->
                        Surface(
                            onClick = { onOpenAlbum(release.album) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.width(140.dp)
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ArtworkImage(release.album.artwork, size = 120.dp, shape = RoundedCornerShape(10.dp))
                                Text(release.album.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val meta = listOfNotNull(
                                    release.releaseYear?.toString(),
                                    release.kind.label.removeSuffix("s").takeIf { release.kind != ArtistDiscographyKind.EPS } ?: "EP"
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val catPlaylists = profile?.cataloguePlaylists.orEmpty()
    if (catPlaylists.isNotEmpty() || personalPlaylists.isNotEmpty()) {
        item(key = "artist-playlists") {
            Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (catPlaylists.isNotEmpty()) {
                    Text("Catalogue playlists", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(catPlaylists, key = { "cat-pl-${it.id}" }) { entry ->
                            Surface(
                                onClick = { onOpenCataloguePlaylist(entry) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.width(144.dp)
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ArtworkImage(entry.artwork, size = 124.dp, shape = RoundedCornerShape(10.dp))
                                    Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val sub = listOfNotNull(
                                        entry.songCount?.let { "$it songs" },
                                        entry.subtitle.takeIf(String::isNotBlank)
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                if (personalPlaylists.isNotEmpty()) {
                    Text("Your playlists featuring $artistName", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(personalPlaylists, key = { "user-pl-${it.id}" }) { entry ->
                            Surface(
                                onClick = { onOpenPersonalPlaylist(entry.id) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.width(144.dp)
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PlaylistMosaic(entry.artwork, personalPlaylistArtwork(entry), 124.dp)
                                    Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${entry.keys.size} songs · Your playlist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val relatedArtists = profile?.relatedArtists.orEmpty()
    if (relatedArtists.isNotEmpty()) {
        item(key = "artist-related") {
            Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Related artists", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(relatedArtists, key = { "rel-${it.id}" }) { rel ->
                        Column(
                            Modifier.width(116.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpenArtist(rel) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ArtworkImage(rel.artwork, size = 112.dp, shape = CircleShape)
                            Text(
                                rel.name,
                                Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CataloguePlaylistDialog(
    playlist: LayaCataloguePlaylist,
    fetchDetails: suspend (String) -> Result<LayaCataloguePlaylist>,
    onDismiss: () -> Unit,
    onPlayAt: (List<Song>, Int, String, Boolean?) -> Unit,
    onSaveToPlaylists: ((String, List<Song>) -> Unit)? = null
) {
    var attempt by remember(playlist.id) { mutableIntStateOf(0) }
    val loadedState by produceState<Result<LayaCataloguePlaylist>?>(
        initialValue = if (playlist.songs.isNotEmpty()) Result.success(playlist) else null,
        playlist.id,
        attempt
    ) {
        if (playlist.songs.isEmpty() || attempt > 0) {
            value = null
            value = fetchDetails(playlist.id)
        }
    }
    val resolved = loadedState?.getOrNull() ?: playlist
    val playable = remember(resolved.songs) { resolved.songs.filter(Song::isAvailable) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtworkImage(resolved.artwork, size = 48.dp, shape = RoundedCornerShape(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(resolved.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val subtitle = listOfNotNull(
                        resolved.songCount?.let { "$it tracks" },
                        resolved.subtitle.takeIf(String::isNotBlank)
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        text = {
            when {
                loadedState == null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Loading playlist tracks...", style = MaterialTheme.typography.bodySmall)
                }
                loadedState?.isFailure == true -> Column {
                    Text("Could not load this catalogue playlist.")
                    TextButton(onClick = { attempt++ }) { Text("Retry") }
                }
                resolved.songs.isEmpty() -> Text("No playable songs available in this playlist.")
                else -> LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(resolved.songs, key = { _, s -> s.stableSongKey }) { _, song ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = song.isAvailable) {
                                val startIdx = playable.indexOfFirst { it.stableSongKey == song.stableSongKey }
                                if (startIdx >= 0) {
                                    onPlayAt(playable, startIdx, resolved.title, null)
                                    onDismiss()
                                }
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ArtworkImage(song.artworkUri, size = 40.dp, shape = RoundedCornerShape(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (song.isAvailable) song.artist else "${song.artist} · Unavailable",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onSaveToPlaylists != null && resolved.songs.isNotEmpty()) {
                    TextButton(onClick = {
                        onSaveToPlaylists(resolved.title, resolved.songs)
                        onDismiss()
                    }) { Text("Save") }
                }
                Button(
                    enabled = playable.isNotEmpty(),
                    onClick = {
                        onPlayAt(playable, 0, resolved.title, false)
                        onDismiss()
                    }
                ) { Text("Play") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
