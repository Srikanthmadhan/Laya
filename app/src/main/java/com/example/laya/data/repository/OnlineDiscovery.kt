package com.example.laya.data.repository

import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.OnlineTrackTraits
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.RecordingIndex
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.isAlternateVersion
import com.example.laya.playback.player.recordingIdentity
import com.example.laya.playback.player.recentRecordingKeys
import com.example.laya.recommendation.ResonanceRepository
import com.example.laya.recommendation.RecommendationObjective
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun onlineArtistKeys(song: Song): Set<String> =
    if (song.artist.isBlank()) emptySet() else ArtistCreditParser.parse(song.artist, song.title)
        .mapTo(linkedSetOf()) { it.key }

private fun normalized(value: String) = value.trim().lowercase(Locale.ROOT)

internal fun relevanceToQuery(song: Song, query: String): Int {
    val term = normalized(query)
    if (term.isEmpty()) return 0
    val title = normalized(song.title)
    val artist = normalized(song.artist)
    val album = normalized(song.album)
    return when {
        title == term -> 100
        artist == term -> 90
        album == term -> 85
        title.startsWith(term) -> 75
        title.contains(term) -> 65
        artist.contains(term) -> 55
        album.contains(term) -> 45
        term.split(Regex("\\s+")).all { it in "$title $artist $album" } -> 30
        else -> 0
    }
}

internal fun rankOnlineCandidates(
    seed: Song,
    candidates: List<Song>,
    library: OnlineLibrary,
    excluded: Set<String>,
    count: Int,
    seedTraits: OnlineTrackTraits = OnlineTrackTraits(),
    traits: (Song) -> OnlineTrackTraits = { OnlineTrackTraits() },
    relatedKeys: Set<String> = emptySet(),
    session: List<Song> = emptyList(),
    upcoming: List<Song> = emptyList(),
    excludedSongs: List<Song> = emptyList()
): List<Song> {
    if (count <= 0) return emptyList()
    val seedArtists = onlineArtistKeys(seed)
    val seedRecording = seed.recordingIdentity(seedTraits.recordingId)
    val seedAlbum = catalogText(seed.album)
    val history = library.listening.groupBy { it.key }
    val historySongs = library.songs(library.recentTracks).associateBy(Song::stableSongKey)
    val recent = recentRecordingKeys(library.recentTracks) { key ->
        historySongs[key]?.let { it.recordingIdentity(traits(it).recordingId) }
    }
    val discarded = RecordingIndex((excludedSongs + library.songs((recent + library.hidden).toList()) + seed)
        .map { it.recordingIdentity(traits(it).recordingId ?: it.recordingId) })
    val sessionArtists = session.takeLast(4).flatMap(::onlineArtistKeys).toSet()
    val sessionAlbums = session.takeLast(4).map { catalogText(it.album) }.filter(String::isNotEmpty).toSet()
    val favouriteKeys = library.favourites.toSet()
    val favouriteArtists = (library.songs(library.favourites).flatMap(::onlineArtistKeys) +
        library.favouriteArtists.flatMap { ArtistCreditParser.parse(it).map { artist -> artist.key } }).toSet()
    val hiddenTracks = library.songs(library.hidden.toList())
    val avoidedArtists = hiddenTracks.flatMap(::onlineArtistKeys).toSet()
    val avoidedAlbums = hiddenTracks.map { normalized(it.album) }.filter(String::isNotBlank).toSet()
    val ranked = candidates.asSequence()
        .filter { it.isAvailable && it.isOnline && it.stableSongKey.startsWith(LayaOnlineTrack.KEY_PREFIX) }
        .distinctBy(Song::stableSongKey)
        .filterNot { it.stableSongKey == seed.stableSongKey || it.stableSongKey in excluded ||
            it.stableSongKey in recent || it.stableSongKey in library.hidden }
        .mapNotNull { candidate ->
            val key = candidate.stableSongKey
            val artists = onlineArtistKeys(candidate)
            val metadata = traits(candidate)
            val identity = candidate.recordingIdentity(metadata.recordingId ?: candidate.recordingId)
            if (discarded.contains(identity) || seedRecording.isRemasterSibling(identity)) {
                return@mapNotNull null
            }
            val seedLanguage = seedTraits.language?.let(::catalogText).orEmpty()
            val language = metadata.language?.let(::catalogText).orEmpty()
            if (seedLanguage.isNotEmpty() && language.isNotEmpty() && seedLanguage != language) return@mapNotNull null

            fun matches(first: String?, second: String?): Boolean =
                !first.isNullOrBlank() && !second.isNullOrBlank() &&
                    catalogText(first).let { it.isNotEmpty() && it == catalogText(second) }

            val matchArtist = artists.any(seedArtists::contains)
            val matchAlbum = seedAlbum.isNotBlank() && seedAlbum == catalogText(candidate.album)
            val matchComposer = matches(seedTraits.composer, metadata.composer)
            val matchLanguage = matches(seedTraits.language, metadata.language)
            val matchGenre = matches(seedTraits.genre, metadata.genre)
            val matchSubgenre = matches(seedTraits.subgenre, metadata.subgenre)
            val matchMood = matches(seedTraits.mood, metadata.mood)
            val sameEra = seedTraits.year?.let { year -> metadata.year?.let { abs(year - it) <= 6 } } == true
            val similarTempo = seedTraits.tempo?.let { bpm -> metadata.tempo?.let { abs(bpm - it) <= 12 } } == true
            val similarEnergy = seedTraits.energy?.let { energy -> metadata.energy?.let { abs(energy - it) <= 0.15 } } == true
            val related = key in relatedKeys
            val affinity = artists.any(favouriteArtists::contains)
            // Session behaviour can refine the order after a candidate earns its place against the anchor.
            val strongLink = matchArtist || matchComposer || matchAlbum || matchSubgenre
            val relevant = strongLink || (matchGenre && (matchLanguage || matchMood || sameEra)) ||
                (related && matchLanguage)
            if (!relevant) return@mapNotNull null
            val relevance = (if (matchArtist) 37 else 0) + (if (matchAlbum) 40 else 0) +
                (if (matchComposer) 32 else 0) + (if (matchLanguage) 19 else 0) +
                (if (matchGenre) 16 else 0) + (if (matchSubgenre) 27 else 0) +
                (if (matchMood) 6 else 0) + (if (sameEra) 6 else 0) +
                (if (similarTempo) 4 else 0) + (if (similarEnergy) 4 else 0) + (if (related) 24 else 0) -
                (if (seedLanguage.isNotEmpty() && language.isEmpty() && !matchAlbum) 12 else 0)
            val sessionScore = (if (artists.any(sessionArtists::contains)) 6 else 0) +
                (if (catalogText(candidate.album) in sessionAlbums) 4 else 0)
            val stats = history[key].orEmpty()
            val played = stats.sumOf { it.plays }
            val skips = stats.sumOf { it.skips }
            val finished = stats.sumOf { it.completions }
            val sessions = stats.sumOf { it.sessions }
            val completion = if (sessions > 0) stats.sumOf { it.completionPercentTotal } / sessions else 0
            val negativeAffinity = (if (artists.any(avoidedArtists::contains)) 8 else 0) +
                (if (normalized(candidate.album) in avoidedAlbums) 10 else 0)
            val score = relevance + sessionScore + (if (affinity) 10 else 0) +
                (if (key in favouriteKeys) 12 else 0) +
                played.coerceAtMost(6) + finished.coerceAtMost(5) * 2 + (completion / 20).toInt() +
                ((stats.sumOf { it.listenedMs } / 60_000).coerceAtMost(8)).toInt() +
                (library.playlistAdds[key] ?: 0).coerceAtMost(5) * 3 +
                stats.sumOf { it.recommendedCompletions }.coerceAtMost(4) * 2 +
                stats.sumOf { it.recommendedFavourites }.coerceAtMost(2) * 4 -
                stats.sumOf { it.recommendedSkips }.coerceAtMost(4) * 3 -
                skips.coerceAtMost(10) * 8 - negativeAffinity - (if (isAlternateVersion(candidate)) 18 else 0)
            if (score < 22) null else Triple(candidate, artists.firstOrNull(), score)
        }.sortedWith(compareByDescending<Triple<Song, String?, Int>> { it.third }.thenBy { it.first.stableSongKey })
    val result = mutableListOf<Song>()
    val artists = mutableMapOf<String, Int>()
    val albums = mutableMapOf<String, Int>()
    upcoming.forEach {
        onlineArtistKeys(it).firstOrNull()?.let { artist -> artists.merge(artist, 1, Int::plus) }
        catalogText(it.album).takeIf(String::isNotEmpty)?.let { album -> albums.merge(album, 1, Int::plus) }
    }
    for ((song, artist) in ranked) {
        val album = catalogText(song.album)
        if (artist != null && (artists[artist] ?: 0) >= 4) continue
        if (album.isNotEmpty() && (albums[album] ?: 0) >= 2) continue
        if (!discarded.add(song.recordingIdentity(traits(song).recordingId ?: song.recordingId))) continue
        result += song
        if (artist != null) artists[artist] = (artists[artist] ?: 0) + 1
        if (album.isNotEmpty()) albums[album] = (albums[album] ?: 0) + 1
        if (result.size >= count) break
    }
    return result
}

internal data class DiscoveryShelf(val title: String, val songs: List<Song>)

@Singleton
class OnlineDiscovery @Inject constructor(
    private val api: LayaMusicRepository,
    private val repository: OnlineLibraryRepository,
    resonance: ResonanceRepository?
) {
    private val resonance: ResonanceRepository? = resonance

    constructor(
        api: LayaMusicRepository,
        repository: OnlineLibraryRepository
    ) : this(api, repository, null)
    internal fun recording(song: Song) = song.recordingIdentity(song.recordingId ?: api.knownTraits(song).recordingId)

    internal suspend fun recommend(
        seed: Song,
        excluded: Set<String>,
        count: Int = 8,
        session: List<Song> = emptyList(),
        upcoming: List<Song> = emptyList(),
        excludedSongs: List<Song> = emptyList(),
        objective: RecommendationObjective = RecommendationObjective.AUTOPLAY
    ): List<Song> = coroutineScope {
        if (!seed.isOnline || count <= 0) return@coroutineScope emptyList()
        val library = try {
            repository.snapshot()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@coroutineScope emptyList()
        }
        val relatedRequest = async { withTimeoutOrNull(3_500) { api.relatedSongs(seed) }.orEmpty() }
        val metadata = withTimeoutOrNull(2_500) { api.trackTraits(seed) } ?: api.knownTraits(seed)
        val queries = buildList {
            ArtistCreditParser.parse(seed.artist, seed.title).filter { catalogText(it.name).isNotEmpty() }
                .take(2).forEach { add(it.name) }
            if (catalogText(seed.album).isNotEmpty() && !seed.album.equals(seed.title, true)) add(seed.album)
            metadata.composer?.let(::add)
            if (!metadata.language.isNullOrBlank() && !metadata.genre.isNullOrBlank()) {
                add("${metadata.language} ${metadata.genre}")
            }
        }.distinctBy(::normalized).take(5)
        suspend fun search(page: Int, terms: List<String>) = terms.map { query ->
            async { withTimeoutOrNull(2_600) { api.searchSongs(query, page).getOrNull()?.songs }.orEmpty() }
        }.awaitAll().flatten()
        val firstPage = search(1, queries)
        val related = relatedRequest.await()
        val relatedKeys = related.mapTo(mutableSetOf(), Song::stableSongKey)
        val pulled = (related + firstPage).toMutableList()
        val familiar = library.songs(library.tracks.keys.take(1_200))
        val historySongs = library.songs(library.recentTracks).associateBy(Song::stableSongKey)
        val recent = recentRecordingKeys(library.recentTracks) { key -> historySongs[key]?.let(::recording) }
        val settings = resonance?.recommendationSettings()
        val hardExcluded = excluded + library.hidden + settings?.excludedTracks.orEmpty() + excludedSongs.map(Song::stableSongKey)
        val blockedArtists = settings?.excludedArtists.orEmpty().map(::catalogText).toSet()
        val blockedSongs = library.songs(settings?.excludedTracks.orEmpty().toList())
        val excludedRecordings = (excludedSongs + blockedSongs + library.songs(library.hidden.toList())).map(::recording)
        suspend fun rank(relaxRecent: Boolean = false): List<Song> {
            val effectiveExcluded = if (relaxRecent) hardExcluded else hardExcluded + recent
            val effectiveRecordings = if (relaxRecent) excludedRecordings else excludedRecordings + library.songs(recent.toList()).map(::recording)
            val resonanceRanked = if (resonance != null) {
                try {
                    resonance.rankOnline(
                        seed = seed,
                        candidates = pulled + familiar,
                        library = library,
                        excludedKeys = effectiveExcluded,
                        sessionKeys = session.map(Song::stableSongKey),
                        count = count,
                        traitsFor = api::knownTraits,
                        excludedRecordings = effectiveRecordings,
                        recentPlayedKeys = recent,
                        upcomingKeys = upcoming.map(Song::stableSongKey),
                        objective = objective,
                        relatedKeys = relatedKeys
                    ).map { it.song }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            } else emptyList()
            if (resonanceRanked.isNotEmpty()) return resonanceRanked
            return withContext(Dispatchers.Default) {
                val eligible = (pulled + familiar).filter { song -> onlineArtistKeys(song).none(blockedArtists::contains) }
                val rankingLibrary = if (settings?.personalizationEnabled == false) library.copy(
                    favourites = emptyList(), listening = emptyList(), favouriteArtists = emptySet(), playlistAdds = emptyMap()
                ) else library
                rankOnlineCandidates(seed, eligible, rankingLibrary, effectiveExcluded, count, metadata, api::knownTraits,
                    relatedKeys, session, upcoming, excludedSongs + blockedSongs)
            }
        }
        var ranked = rank()
        if (ranked.size < count && queries.isNotEmpty()) {
            pulled += search(2, queries)
            ranked = rank()
        }
        if (ranked.size < count / 2 && queries.isNotEmpty()) {
            pulled += search(3, queries.take(3))
            ranked = rank()
        }
        if (ranked.size < count) {
            val relaxed = rank(relaxRecent = true)
            val unique = RecordingIndex(ranked.map(::recording))
            val keys = ranked.mapTo(hashSetOf(), Song::stableSongKey)
            ranked = (ranked + relaxed.filter { keys.add(it.stableSongKey) && unique.add(recording(it)) }).take(count)
        }
        ranked
    }

    internal suspend fun shelves(library: OnlineLibrary): List<DiscoveryShelf> {
        if (resonance?.recommendationSettings()?.personalizationEnabled == false) return emptyList()
        val recent = library.songs(library.recentTracks.filterNot(library.hidden::contains))
        val favourites = library.songs(library.favourites.filterNot(library.hidden::contains))
        val favourite = favourites.firstOrNull()
        val seed = recent.firstOrNull() ?: favourite
            ?: library.songs(library.tracks.keys.take(20)).firstOrNull { it.isAvailable }
        val excluded = mutableSetOf<String>()
        val mixed = mutableListOf<Song>()
        val sections = mutableListOf<DiscoveryShelf>()
        suspend fun add(label: String, track: Song) {
            val songs = recommend(track, excluded, 8, objective = RecommendationObjective.FOR_YOU)
            if (songs.isEmpty()) return
            excluded += songs.map(Song::stableSongKey)
            mixed += songs
            sections += DiscoveryShelf(label, songs)
        }
        if (seed != null) add("Because You Listened To ${seed.title}", seed)
        if (favourite != null && favourite.stableSongKey != seed?.stableSongKey) add("Similar to Your Favourites", favourite)
        if (mixed.isNotEmpty()) {
            sections.add(0, DiscoveryShelf("Made for You", mixed.take(6)))
            if (mixed.size > 6) sections += DiscoveryShelf("Recommended Tracks", mixed.drop(6))
        }
        val resonanceShelves = resonance?.let { res ->
            try {
                res.generateOnlineShelves(library, mixed, api::knownTraits)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }.orEmpty()
        resonanceShelves.forEach { shelf ->
            if (sections.none { it.title == shelf.title }) {
                sections += DiscoveryShelf(shelf.title, shelf.songs)
            }
        }
        return sections
    }

}
