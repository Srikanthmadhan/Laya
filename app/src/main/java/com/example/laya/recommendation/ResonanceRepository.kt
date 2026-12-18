package com.example.laya.recommendation

import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.ResonanceDao
import com.example.laya.data.local.db.entity.ResonanceBanditEntity
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.data.local.preferences.RecommendationPreferences
import com.example.laya.data.remote.OnlineTrackTraits
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.OnlineLibrary
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.RecordingIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class ResonanceRepository @Inject constructor(
    private val resonanceDao: ResonanceDao,
    private val playlistDao: PlaylistDao,
    private val musicRepository: MusicRepository,
    private val preferences: RecommendationPreferences
) {
    private val sessionId = UUID.randomUUID().toString()
    private val banditMutex = Mutex()
    @Volatile private var cachedBandit: ResonanceBandit? = null

    private val explanations = ConcurrentHashMap<String, ResonanceSignalBreakdown>()
    private val impressionContexts = ConcurrentHashMap<String, FloatArray>()
    private val impressionPropensities = ConcurrentHashMap<String, Float>()
    private val impressionOrigins = ConcurrentHashMap<String, String>()

    private val _resetVersion = MutableStateFlow(0)
    val resetVersion = _resetVersion.asStateFlow()

    val personalizationEnabled: Flow<Boolean> = preferences.personalizationEnabled
    val discoveryIntensity: Flow<Float> = preferences.discoveryIntensity

    private suspend fun bandit(): ResonanceBandit = banditMutex.withLock {
        cachedBandit ?: run {
            val saved = resonanceDao.getBanditState()
            ResonanceBandit.fromSerialized(saved?.invAMatrixJson, saved?.bVectorJson, saved?.updatesCount ?: 0)
                .also { cachedBandit = it }
        }
    }

    private suspend fun persistBandit(bandit: ResonanceBandit, nowMs: Long) {
        resonanceDao.saveBanditState(
            ResonanceBanditEntity(
                id = 1,
                policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                dimension = ResonanceBandit.DIM,
                invAMatrixJson = bandit.serializeInvA(),
                bVectorJson = bandit.serializeB(),
                updatesCount = bandit.updatesCount,
                updatedAtMs = nowMs
            )
        )
    }

    fun explainTrack(songKey: String): ResonanceSignalBreakdown? = explanations[songKey]

    fun markImpression(songKey: String, origin: String, breakdown: ResonanceSignalBreakdown, contextVector: FloatArray? = null) {
        explanations[songKey] = breakdown
        impressionPropensities[songKey] = breakdown.propensity
        impressionOrigins[songKey] = origin
        if (contextVector != null) {
            impressionContexts[songKey] = contextVector
        }
    }

    suspend fun recordPlaybackOutcome(
        song: Song,
        activePlaybackMs: Long,
        totalDurationMs: Long,
        completed: Boolean,
        skipped: Boolean,
        interrupted: Boolean,
        failed: Boolean,
        recommended: Boolean,
        transport: String,
        dedupeToken: String,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled) return@withContext
        if (activePlaybackMs < 1_000L || failed || interrupted) return@withContext

        val outcome = ResonanceRewardCalculator.classifyOutcome(
            activePlaybackMs = activePlaybackMs,
            totalDurationMs = totalDurationMs,
            completed = completed,
            skipped = skipped,
            interrupted = interrupted,
            failed = failed
        )
        val priorSkips = resonanceDao.countRecentSkips(song.stableSongKey, nowMs - 14L * 86_400_000L)
        val reward = ResonanceRewardCalculator.computeReward(
            activePlaybackMs = activePlaybackMs,
            totalDurationMs = totalDurationMs,
            outcome = outcome,
            priorRecentSkips = priorSkips
        )
        val origin = when {
            recommended -> impressionOrigins[song.stableSongKey] ?: "AUTOPLAY"
            else -> "MANUAL"
        }
        val ratio = if (totalDurationMs > 0L) (activePlaybackMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
        val inserted = resonanceDao.insertEvent(
            ResonanceEventEntity(
                songKey = song.stableSongKey,
                source = if (song.isOnline) "ONLINE" else "OFFLINE",
                transport = transport,
                sessionId = sessionId,
                timestampMs = nowMs,
                activePlaybackMs = activePlaybackMs,
                totalDurationMs = totalDurationMs,
                completionRatio = ratio,
                outcome = outcome.name,
                impression = recommended,
                recommendedOrigin = origin,
                favourite = false,
                playlistAdd = false,
                voluntaryReplay = false,
                notInterested = false,
                reward = reward,
                policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                propensity = impressionPropensities[song.stableSongKey] ?: 1f,
                dedupeKey = dedupeToken
            )
        )
        // Update contextual bandit strictly on observed recommendation impressions (never manual picks)
        if (inserted > 0L && recommended && outcome != PlaybackOutcome.INTERRUPTED && outcome != PlaybackOutcome.FAILURE) {
            val ctx = impressionContexts[song.stableSongKey] ?: return@withContext
            val b = bandit()
            b.update(ctx, reward)
            persistBandit(b, nowMs)
        }
    }

    suspend fun recordExplicitFeedback(
        song: Song,
        favourite: Boolean = false,
        playlistAdd: Boolean = false,
        notInterested: Boolean = false,
        voluntaryReplay: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        moreLikeThis: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (notInterested) {
            preferences.excludeTrack(song.stableSongKey)
        }
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled) return@withContext
        val reward = ResonanceRewardCalculator.computeReward(
            activePlaybackMs = 0L,
            totalDurationMs = song.durationMs,
            outcome = PlaybackOutcome.EXPLICIT_FEEDBACK,
            favourite = favourite,
            playlistAdd = playlistAdd,
            voluntaryReplay = voluntaryReplay,
            notInterested = notInterested
        ) + if (moreLikeThis && !notInterested) 3f else 0f
        val kind = when {
            notInterested -> "not_interested"
            moreLikeThis -> "more_like_this"
            favourite -> "favourite"
            playlistAdd -> "playlist_add"
            voluntaryReplay -> "replay"
            else -> "feedback"
        }
        val inserted = resonanceDao.insertEvent(
            ResonanceEventEntity(
                songKey = song.stableSongKey,
                source = if (song.isOnline) "ONLINE" else "OFFLINE",
                transport = if (song.isOnline) "STREAMED" else "LOCAL",
                sessionId = sessionId,
                timestampMs = nowMs,
                activePlaybackMs = 0L,
                totalDurationMs = song.durationMs,
                completionRatio = 0f,
                outcome = PlaybackOutcome.EXPLICIT_FEEDBACK.name,
                impression = impressionOrigins.containsKey(song.stableSongKey),
                recommendedOrigin = impressionOrigins[song.stableSongKey] ?: "MANUAL",
                favourite = favourite,
                playlistAdd = playlistAdd,
                voluntaryReplay = voluntaryReplay,
                notInterested = notInterested,
                reward = reward,
                policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                propensity = impressionPropensities[song.stableSongKey] ?: 1f,
                dedupeKey = "fb:$kind:${song.stableSongKey}:${nowMs / 5_000L}"
            )
        )
        if (inserted > 0L && impressionContexts.containsKey(song.stableSongKey)) {
            val ctx = impressionContexts[song.stableSongKey] ?: return@withContext
            val b = bandit()
            b.update(ctx, reward)
            persistBandit(b, nowMs)
        }
    }

    suspend fun recommendOffline(
        anchor: Song,
        excludedKeys: Set<String>,
        sessionKeys: List<String>,
        count: Int,
        nowMs: Long = System.currentTimeMillis(),
        excludedRecordings: List<RecordingIdentity> = emptyList()
    ): List<ResonanceRecommendation> = withContext(Dispatchers.Default) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled || count <= 0) return@withContext emptyList()
        val available = musicRepository.getAllSongs().first().filter { it.isAvailable && !it.isOnline }
        if (available.isEmpty()) return@withContext emptyList()

        val playlistsByTrack = playlistDao.getPlaylistMemberships().groupBy { it.songKey }
            .mapValues { (_, memberships) -> memberships.map { it.playlistId.toString() }.toSet() }
        val playlistKeys = playlistsByTrack.keys
        val events = resonanceDao.getRecentEvents(500).filter { it.source == "OFFLINE" }
        val seedMeta = ResonanceTrack.fromSong(anchor, inPlaylist = anchor.stableSongKey in playlistKeys)
        val candidateMetas = available.map { song ->
            ResonanceTrack.fromSong(song, inPlaylist = song.stableSongKey in playlistKeys)
        }
        val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
        val ranked = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = candidateMetas,
            events = events,
            sessionKeys = sessionKeys,
            excludedKeys = excludedKeys + prefs.excludedTracks,
            excludedArtists = excludedArtists,
            playlistsByTrack = playlistsByTrack,
            bandit = bandit(),
            discoveryIntensity = prefs.discoveryIntensity,
            count = count,
            nowMs = nowMs,
            excludedRecordings = excludedRecordings
        )
        ranked.forEach { rec ->
            val ctx = buildContextForSong(rec.breakdown, candidateMetas.first { it.songKey == rec.song.stableSongKey }, seedMeta)
            markImpression(rec.song.stableSongKey, "AUTOPLAY", rec.breakdown, ctx)
        }
        ranked
    }

    internal suspend fun rankOnline(
        seed: Song,
        candidates: List<Song>,
        library: OnlineLibrary,
        excludedKeys: Set<String>,
        sessionKeys: List<String>,
        count: Int,
        traitsFor: (Song) -> OnlineTrackTraits,
        nowMs: Long = System.currentTimeMillis(),
        excludedRecordings: List<RecordingIdentity> = emptyList()
    ): List<ResonanceRecommendation> = withContext(Dispatchers.Default) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled || candidates.isEmpty() || count <= 0) return@withContext emptyList()

        val playlistLookup = HashMap<String, MutableSet<String>>()
        for (pl in library.playlists) {
            for (k in pl.keys) {
                playlistLookup.getOrPut(k) { HashSet() }.add(pl.id)
            }
        }
        val events = resonanceDao.getRecentEvents(500).filter { it.source == "ONLINE" }
        val seedTraits = traitsFor(seed)
        val seedMeta = ResonanceTrack.fromSong(
            seed.copy(isLiked = seed.stableSongKey in library.favourites),
            inPlaylist = seed.stableSongKey in playlistLookup,
            languageOverride = seedTraits.language,
            genreOverride = seedTraits.genre,
            yearOverride = seedTraits.year,
            recordingOverride = seedTraits.recordingId
        )
        val favSet = library.favourites.toSet()
        val candidateMetas = candidates.distinctBy(Song::stableSongKey).map { song ->
            val t = traitsFor(song)
            ResonanceTrack.fromSong(
                song.copy(isLiked = song.stableSongKey in favSet),
                inPlaylist = song.stableSongKey in playlistLookup,
                languageOverride = t.language,
                genreOverride = t.genre,
                yearOverride = t.year,
                recordingOverride = t.recordingId
            )
        }
        val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
        val ranked = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = candidateMetas,
            events = events,
            sessionKeys = sessionKeys,
            excludedKeys = excludedKeys + prefs.excludedTracks + library.hidden,
            excludedArtists = excludedArtists,
            playlistsByTrack = playlistLookup,
            bandit = bandit(),
            discoveryIntensity = prefs.discoveryIntensity,
            count = count,
            nowMs = nowMs,
            excludedRecordings = excludedRecordings
        )
        ranked.forEach { rec ->
            val meta = candidateMetas.firstOrNull { it.songKey == rec.song.stableSongKey } ?: return@forEach
            val ctx = buildContextForSong(rec.breakdown, meta, seedMeta)
            markImpression(rec.song.stableSongKey, "AUTOPLAY", rec.breakdown, ctx)
        }
        ranked
    }

    suspend fun generateOfflineShelves(nowMs: Long = System.currentTimeMillis()): List<ResonanceShelf> =
        withContext(Dispatchers.Default) {
            val prefs = preferences.read()
            val available = musicRepository.getAllSongs().first().filter { it.isAvailable && !it.isOnline }
            if (available.isEmpty()) return@withContext emptyList()

            val playlistsByTrack = playlistDao.getPlaylistMemberships().groupBy { it.songKey }
                .mapValues { (_, memberships) -> memberships.map { it.playlistId.toString() }.toSet() }
            val playlistKeys = playlistsByTrack.keys
            val events = resonanceDao.getRecentEvents(500).filter { it.source == "OFFLINE" }
            val metas = available.map { ResonanceTrack.fromSong(it, it.stableSongKey in playlistKeys) }
            val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
            val lastPlayedMap = events.groupBy { it.songKey }.mapValues { (_, list) -> list.maxOf { it.timestampMs } }
            val seed = available.sortedWith(
                compareByDescending<Song> { lastPlayedMap[it.stableSongKey] ?: 0L }.thenByDescending { it.isLiked }.thenByDescending { it.playCount }
            ).firstOrNull()?.let { s -> metas.firstOrNull { it.songKey == s.stableSongKey } }

            val daySeed = LocalDate.now().toEpochDay()
            val b = bandit()
            val shelfList = ArrayList<ResonanceShelf>()

            val dailyRecs = ResonanceRanker.rank(
                seed = seed,
                candidates = metas,
                events = events,
                sessionKeys = events.take(6).map { it.songKey },
                excludedKeys = prefs.excludedTracks,
                excludedArtists = excludedArtists,
                playlistsByTrack = playlistsByTrack,
                bandit = b,
                discoveryIntensity = prefs.discoveryIntensity,
                count = 12,
                nowMs = nowMs
            ).shuffled(Random(daySeed))
            if (dailyRecs.isNotEmpty()) {
                dailyRecs.forEach { markImpression(it.song.stableSongKey, "DAILY_MIX", it.breakdown) }
                shelfList += ResonanceShelf(
                    id = "offline_daily_mix",
                    title = "Daily Mix",
                    subtitle = "Tailored from your local library & habits",
                    songs = dailyRecs.map { it.song },
                    explanations = dailyRecs.associate { it.song.stableSongKey to it.breakdown }
                )
            }

            val discoveryRecs = ResonanceRanker.rank(
                seed = seed,
                candidates = metas,
                events = events,
                sessionKeys = emptyList(),
                excludedKeys = prefs.excludedTracks,
                excludedArtists = excludedArtists,
                playlistsByTrack = playlistsByTrack,
                bandit = b,
                discoveryIntensity = (prefs.discoveryIntensity + 0.35f).coerceAtMost(1f),
                count = 10,
                nowMs = nowMs
            ).sortedBy { it.song.playCount }
            if (discoveryRecs.isNotEmpty()) {
                discoveryRecs.forEach { markImpression(it.song.stableSongKey, "DISCOVERY", it.breakdown) }
                shelfList += ResonanceShelf(
                    id = "offline_discovery",
                    title = "Discovery",
                    subtitle = "Fresh & lesser-played local tracks",
                    songs = discoveryRecs.map { it.song },
                    explanations = discoveryRecs.associate { it.song.stableSongKey to it.breakdown }
                )
            }

            val onRepeat = available.filter { it.playCount >= 2 || it.isLiked }
                .filterNot { it.stableSongKey in prefs.excludedTracks }
                .sortedByDescending { it.playCount * 2 + if (it.isLiked) 3 else 0 }
                .take(10)
            if (onRepeat.isNotEmpty()) {
                shelfList += ResonanceShelf(
                    id = "offline_on_repeat",
                    title = "On Repeat",
                    subtitle = "Your most replayed local favourites",
                    songs = onRepeat
                )
            }

            val recentKeys = events.take(8).mapTo(hashSetOf()) { it.songKey }
            val rediscover = available.filter {
                it.stableSongKey !in recentKeys && it.stableSongKey !in prefs.excludedTracks &&
                    (it.playCount > 0 || it.isLiked)
            }.sortedBy { lastPlayedMap[it.stableSongKey] ?: 0L }.take(10)
            if (rediscover.isNotEmpty()) {
                shelfList += ResonanceShelf(
                    id = "offline_rediscover",
                    title = "Rediscover",
                    subtitle = "Tracks you haven't played recently",
                    songs = rediscover
                )
            }

            // Artist mix from top credited artist if at least 2 tracks exist
            val topArtist = metas.flatMap { m -> m.artistKeys.map { it to m.song } }
                .groupBy({ it.first }, { it.second })
                .entries.filter { it.value.size >= 2 }
                .maxByOrNull { (_, songs) -> songs.sumOf { it.playCount + if (it.isLiked) 2 else 0 } }
            if (topArtist != null) {
                val artistLabel = ArtistCreditParser.parse(topArtist.value.first().artist).firstOrNull()?.name
                    ?: topArtist.key
                shelfList += ResonanceShelf(
                    id = "offline_artist_mix",
                    title = "$artistLabel Mix",
                    subtitle = "From your library",
                    songs = topArtist.value.distinctBy(Song::stableSongKey).take(12)
                )
            }

            shelfList
        }

    internal suspend fun generateOnlineShelves(
        library: OnlineLibrary,
        candidates: List<Song>,
        traitsFor: (Song) -> OnlineTrackTraits,
        nowMs: Long = System.currentTimeMillis()
    ): List<ResonanceShelf> = withContext(Dispatchers.Default) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled) return@withContext emptyList()
        val favSet = library.favourites.toSet()
        val hiddenSet = library.hidden + prefs.excludedTracks
        val pool = (library.songs(library.tracks.keys.toList()) + candidates)
            .distinctBy(Song::stableSongKey)
            .filter { it.isOnline && it.isAvailable && it.stableSongKey !in hiddenSet }
        if (pool.isEmpty()) return@withContext emptyList()

        val events = resonanceDao.getRecentEvents(500).filter { it.source == "ONLINE" }
        val playlistLookup = HashMap<String, MutableSet<String>>()
        for (pl in library.playlists) {
            for (k in pl.keys) playlistLookup.getOrPut(k) { HashSet() }.add(pl.id)
        }
        val metas = pool.map { s ->
            val t = traitsFor(s)
            ResonanceTrack.fromSong(
                s.copy(isLiked = s.stableSongKey in favSet),
                inPlaylist = s.stableSongKey in playlistLookup,
                languageOverride = t.language,
                genreOverride = t.genre,
                yearOverride = t.year,
                recordingOverride = t.recordingId
            )
        }
        val seedSong = library.songs(library.recentTracks).firstOrNull() ?: library.songs(library.favourites).firstOrNull()
        val seedMeta = seedSong?.let { s -> metas.firstOrNull { it.songKey == s.stableSongKey } }
        val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
        val b = bandit()
        val shelves = ArrayList<ResonanceShelf>()

        val daily = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = metas,
            events = events,
            sessionKeys = library.recentTracks.take(6),
            excludedKeys = hiddenSet,
            excludedArtists = excludedArtists,
            playlistsByTrack = playlistLookup,
            bandit = b,
            discoveryIntensity = prefs.discoveryIntensity,
            count = 12,
            nowMs = nowMs
        )
        if (daily.isNotEmpty()) {
            daily.forEach { markImpression(it.song.stableSongKey, "DAILY_MIX", it.breakdown) }
            shelves += ResonanceShelf(
                id = "online_daily_mix",
                title = "Daily Mix",
                subtitle = "Personalized online mix",
                songs = daily.map { it.song },
                explanations = daily.associate { it.song.stableSongKey to it.breakdown }
            )
        }

        val discovery = ResonanceRanker.rank(
            seed = seedMeta,
            candidates = metas,
            events = events,
            sessionKeys = emptyList(),
            excludedKeys = hiddenSet + library.recentTracks.take(5).toSet(),
            excludedArtists = excludedArtists,
            playlistsByTrack = playlistLookup,
            bandit = b,
            discoveryIntensity = (prefs.discoveryIntensity + 0.35f).coerceAtMost(1f),
            count = 10,
            nowMs = nowMs
        )
        if (discovery.isNotEmpty()) {
            discovery.forEach { markImpression(it.song.stableSongKey, "DISCOVERY", it.breakdown) }
            shelves += ResonanceShelf(
                id = "online_discovery",
                title = "Discovery",
                subtitle = "Explore nearby artists & genres",
                songs = discovery.map { it.song },
                explanations = discovery.associate { it.song.stableSongKey to it.breakdown }
            )
        }

        val listeningByTrack = library.listening.groupBy { it.key }
        val onRepeat = library.songs(
            listeningByTrack.entries
                .filter { it.key !in hiddenSet && it.value.sumOf { e -> e.plays } >= 1 }
                .sortedByDescending { it.value.sumOf { e -> e.plays * 3 + e.completions * 2 } }
                .map { it.key }.take(10)
        )
        if (onRepeat.isNotEmpty()) {
            shelves += ResonanceShelf("online_on_repeat", "On Repeat", "Your frequent online streams", onRepeat)
        }

        val recentTop = library.recentTracks.take(5).toSet()
        val rediscover = library.songs(
            listeningByTrack.entries
                .filter { it.key !in recentTop && it.key !in hiddenSet }
                .sortedByDescending { it.value.sumOf { e -> e.listenedMs } }
                .map { it.key }.take(10)
        )
        if (rediscover.isNotEmpty()) {
            shelves += ResonanceShelf("online_rediscover", "Rediscover", "Past favourites worth revisiting", rediscover)
        }

        val byLang = metas.filter { it.languageKey.isNotEmpty() }.groupBy { it.languageKey }
            .maxByOrNull { it.value.size }
        if (byLang != null && byLang.value.size >= 3) {
            val langLabel = byLang.key.replaceFirstChar { it.uppercase() }
            shelves += ResonanceShelf(
                id = "online_language_mix",
                title = "$langLabel Mix",
                subtitle = "Curated from your $langLabel listening",
                songs = byLang.value.map { it.song }.take(12)
            )
        }

        shelves
    }

    internal suspend fun recommendationSettings() = preferences.read()

    suspend fun setPersonalizationEnabled(enabled: Boolean) = preferences.setPersonalizationEnabled(enabled)
    suspend fun setDiscoveryIntensity(intensity: Float) = preferences.setDiscoveryIntensity(intensity)

    suspend fun resetPersonalization() = withContext(Dispatchers.IO) {
        banditMutex.withLock {
            cachedBandit = ResonanceBandit()
            resonanceDao.clearEvents()
            resonanceDao.clearBanditState()
            preferences.clearExclusions()
            explanations.clear()
            impressionContexts.clear()
            impressionPropensities.clear()
            impressionOrigins.clear()
            _resetVersion.value++
        }
    }

    private fun buildContextForSong(
        breakdown: ResonanceSignalBreakdown,
        candidate: ResonanceTrack,
        seed: ResonanceTrack?
    ): FloatArray = ResonanceRanker.buildContextVector(
        breakdown.taste, breakdown.session, breakdown.graph, breakdown.context,
        breakdown.discovery, breakdown.transition, candidate, seed, 0f
    )
}
