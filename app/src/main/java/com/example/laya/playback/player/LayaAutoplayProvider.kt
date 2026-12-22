package com.example.laya.playback.player

import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.preferences.RecommendationPreferences
import com.example.laya.data.repository.MusicRepository
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.recommendation.ResonanceRepository
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LayaAutoplayProvider @Inject constructor(
    private val musicRepository: MusicRepository,
    private val insightsDao: InsightsDao,
    private val playlistDao: PlaylistDao,
    private val preferences: RecommendationPreferences,
    private val resonance: ResonanceRepository
) : SessionAutoplayProvider {
    @Volatile private var recordings = emptyMap<String, RecordingIdentity>()
    fun recording(key: String): RecordingIdentity? = recordings[key]

    override suspend fun provideSuggestions(request: AutoplayRequest): List<String> {
        val history = preferences.read()
        val events = insightsDao.getRecommendationStats(System.currentTimeMillis() - 90L * 86_400_000)
        val playlistKeys = playlistDao.getPlaylistTrackKeys().toSet()
        val recentKeys = insightsDao.getRecentSessionSongKeys()
        val available = musicRepository.getAllSongs().first().filter { it.isAvailable && !it.isOnline }
        val missingKeys = request.excludedKeys + recentKeys + history.excludedTracks + request.anchorKey + request.currentKey
        val availableKeys = available.mapTo(mutableSetOf(), Song::stableSongKey)
        val missing = musicRepository.getSongsByKeys((missingKeys - availableKeys).toList())
        val library = available.associateBy(Song::stableSongKey) + missing
        val anchor = library[request.anchorKey] ?: return emptyList()
        val identities = withContext(Dispatchers.Default) { library.mapValues { it.value.recordingIdentity() } }
        recordings = identities
        val recent = recentRecordingKeys(recentKeys, identities::get)
        val hardExcluded = request.excludedKeys + history.excludedTracks + request.currentKey
        val excluded = hardExcluded + recent

        if (history.personalizationEnabled) {
            try {
                val resonant = resonance.recommendOffline(
                    anchor, excluded, request.sessionKeys, request.count,
                    excludedRecordings = excluded.mapNotNull(identities::get),
                    recentPlayedKeys = recent,
                    upcomingKeys = request.upcomingKeys
                )
                if (resonant.size >= request.count) return resonant.map { it.song.stableSongKey }
                val selected = resonant.map { it.song.stableSongKey }
                val relaxedExcluded = hardExcluded + selected
                val replenished = resonance.recommendOffline(
                    anchor, relaxedExcluded, request.sessionKeys, request.count - selected.size,
                    excludedRecordings = relaxedExcluded.mapNotNull(identities::get),
                    recentPlayedKeys = recent,
                    upcomingKeys = request.upcomingKeys + selected
                )
                if (selected.isNotEmpty() || replenished.isNotEmpty()) return selected + replenished.map { it.song.stableSongKey }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Safe fallback to deterministic baseline ranking below
            }
        }

        return withContext(Dispatchers.Default) {
            val stats = if (history.personalizationEnabled) events.associateBy { it.songKey } else emptyMap()
            val seen = RecordingIndex(excluded.mapNotNull(identities::get))
            val artists = library.mapValues { (_, song) ->
                ArtistCreditParser.parse(song.artist, song.title).map { catalogText(it.name) }.filter(String::isNotBlank)
            }
            val anchorArtists = artists[request.anchorKey].orEmpty()
            val favouriteArtists = available.filter(Song::isLiked)
                .flatMap { artists[it.stableSongKey].orEmpty() }.toSet()
            val session = request.sessionKeys.takeLast(4).mapNotNull(library::get)
            val albums = mutableMapOf<String, Int>()
            val artistCounts = mutableMapOf<String, Int>()
            for (key in request.upcomingKeys) {
                library[key]?.let { albums.merge(catalogText(it.album), 1, Int::plus) }
                artists[key]?.firstOrNull()?.let { artistCounts.merge(it, 1, Int::plus) }
            }
            val blockedArtists = history.excludedArtists.map(::catalogText).toSet()
            val ranked = available.asSequence().mapNotNull { song ->
                val key = song.stableSongKey
                val artistKeys = artists[key].orEmpty()
                if (key in excluded || catalogText(song.artist) in blockedArtists ||
                    artistKeys.any(blockedArtists::contains)
                ) return@mapNotNull null
                val sameArtist = artistKeys.any(anchorArtists::contains)
                val sameAlbum = sameMetadata(song.album, anchor.album)
                val sameGenre = sameMetadata(song.genre, anchor.genre)
                val closeYear = song.year > 0 && anchor.year > 0 && abs(song.year - anchor.year) <= 6
                if (!sameArtist && !sameAlbum && !sameGenre) return@mapNotNull null
                val score = (if (sameArtist) 34 else 0) + (if (sameAlbum) 40 else 0) +
                    (if (sameGenre) 24 else 0) + (if (closeYear) 6 else 0) +
                    session.count { sameMetadata(it.genre, song.genre) || sameMetadata(it.artist, song.artist) } * 2 +
                    (if (history.personalizationEnabled && song.isLiked) 10 else 0) + (if (history.personalizationEnabled && key in playlistKeys) 8 else 0) +
                    (if (history.personalizationEnabled && artistKeys.any(favouriteArtists::contains)) 5 else 0) +
                    (if (history.personalizationEnabled) song.playCount.coerceAtMost(5) else 0) + (stats[key]?.completions ?: 0).coerceAtMost(6) * 3 -
                    (stats[key]?.skips ?: 0).coerceAtMost(8) * 8 - (if (isAlternateVersion(song)) 15 else 0)
                if (score < 19) null else song to score
            }.sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenBy { it.first.stableSongKey })
            buildList {
                for ((song, _) in ranked) {
                    val key = song.stableSongKey
                    val artist = artists[key]?.firstOrNull()
                    val album = catalogText(song.album)
                    if (artist != null && (artistCounts[artist] ?: 0) >= 4) continue
                    if (album.isNotEmpty() && (albums[album] ?: 0) >= 3) continue
                    if (!seen.add(identities.getValue(key))) continue
                    add(key)
                    artist?.let { artistCounts.merge(it, 1, Int::plus) }
                    if (album.isNotEmpty()) albums.merge(album, 1, Int::plus)
                    if (size >= request.count) break
                }
            }
        }
    }

    private fun sameMetadata(first: String, second: String): Boolean =
        catalogText(first).let { it.isNotEmpty() && it == catalogText(second) }
}
