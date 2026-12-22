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
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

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

    private data class Impression(
        val breakdown: ResonanceSignalBreakdown,
        val origin: String,
        val context: FloatArray?,
        val exposure: RecommendationExposure
    )
    private val impressions = LinkedHashMap<String, Impression>(512, .75f, true)
    private val profileMutex = Mutex()
    private data class Profile(val day: Long, val weights: MutableMap<String, Float>)
    private val profiles = HashMap<String, Profile>()
    private val graphMutex = Mutex()
    private data class GraphTrack(
        val songKey: String, val artists: List<String>, val album: String,
        val genre: String, val language: String, val liked: Boolean, val inPlaylist: Boolean
    )
    private data class GraphCache(
        val topology: List<GraphTrack>,
        val playlists: Map<String, Set<String>>,
        val graph: ResonanceGraph,
        val features: Map<String, Pair<ResonanceTrack, FloatArray>>
    )
    private val graphs = LinkedHashMap<String, GraphCache>(4, .75f, true)

    private suspend fun profileWeights(source: String, nowMs: Long): Map<String, Float> = profileMutex.withLock {
        val day = nowMs / 86_400_000L
        val cached = profiles[source]?.takeIf { it.day == day } ?: Profile(
            day, resonanceDao.getProfileWeights(source, nowMs - 7 * 86_400_000L,
                nowMs - 90 * 86_400_000L, nowMs).associate { it.songKey to it.weight }.toMutableMap()
        ).also { profiles[source] = it }
        cached.weights.toMap()
    }

    private suspend fun insertEvent(event: ResonanceEventEntity): Long = profileMutex.withLock {
        val inserted = resonanceDao.insertEvent(event)
        if (inserted > 0 && event.outcome !in setOf("FAILURE", "INTERRUPTED", "PAUSED")) {
            profiles[event.source]?.weights?.merge(event.songKey,
                event.reward + (event.activePlaybackMs / 60_000f).coerceAtMost(3f) * .4f, Float::plus)
        }
        inserted
    }

    private fun impression(songKey: String): Impression? = synchronized(impressions) { impressions[songKey] }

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

    fun explainTrack(songKey: String): ResonanceSignalBreakdown? = impression(songKey)?.breakdown

    fun markImpression(songKey: String, origin: String, breakdown: ResonanceSignalBreakdown, contextVector: FloatArray? = null) {
        synchronized(impressions) {
            val past = impressions[songKey]?.exposure
            val now = System.currentTimeMillis()
            val count = if (past != null && now - past.lastAtMs < 86_400_000L) past.count + 1 else 1
            impressions[songKey] = Impression(breakdown, origin, contextVector, RecommendationExposure(count, now))
            while (impressions.size > 512) impressions.remove(impressions.keys.first())
        }
    }

    private suspend fun rankShared(
        seed: ResonanceTrack?,
        candidates: List<ResonanceTrack>,
        events: List<ResonanceEventEntity>,
        sessionKeys: List<String>,
        excludedKeys: Set<String>,
        excludedArtists: Set<String>,
        playlistsByTrack: Map<String, Set<String>>,
        bandit: ResonanceBandit,
        discoveryIntensity: Float,
        count: Int,
        nowMs: Long,
        excludedRecordings: List<RecordingIdentity> = emptyList(),
        objective: RecommendationObjective = RecommendationObjective.AUTOPLAY,
        recentPlayedKeys: Set<String> = emptySet(),
        upcomingKeys: List<String> = emptyList(),
        relatedKeys: Set<String> = emptySet()
    ): List<ResonanceRecommendation> {
        if (candidates.isEmpty()) return emptyList()
        val source = if (seed?.isOnline ?: candidates.first().isOnline) "ONLINE" else "OFFLINE"
        val tracks = if (seed != null && candidates.none { it.songKey == seed.songKey }) candidates + seed else candidates
        val topology = tracks.map { GraphTrack(it.songKey, it.artistKeys, it.albumKey, it.genreKey, it.languageKey, it.isLiked, it.inPlaylist) }.sortedBy { it.songKey }
        val cache = graphMutex.withLock {
            val prior = graphs[source]
            val graph = prior?.takeIf { it.topology == topology && it.playlists == playlistsByTrack }?.graph
                ?: ResonanceGraph(tracks, playlistsByTrack, events, nowMs)
            val features = tracks.associate { track ->
                track.songKey to (prior?.features?.get(track.songKey)?.takeIf { it.first == track }
                    ?: (track to ResonanceFeatureSpace.encodeTrack(track)))
            }
            GraphCache(topology, playlistsByTrack, graph, features).also { graphs[source] = it }
        }
        val proximity = synchronized(cache.graph) {
            cache.graph.updateBehavior(events, nowMs)
            cache.graph.personalizedProximity((sessionKeys + listOfNotNull(seed?.songKey)).distinct(), nowMs)
        }
        val exposures = synchronized(impressions) { impressions.mapValues { it.value.exposure } }
        return ResonanceRanker.rank(
            seed, candidates, events, sessionKeys, excludedKeys, excludedArtists, playlistsByTrack,
            bandit, discoveryIntensity, count, nowMs, cache.features.mapValues { it.value.second }, proximity,
            excludedRecordings = excludedRecordings,
            objective = objective, historicalWeights = profileWeights(source, nowMs),
            exposures = exposures, recentPlayedKeys = recentPlayedKeys, upcomingKeys = upcomingKeys,
            relatedKeys = relatedKeys
        )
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
            recommended -> impression(song.stableSongKey)?.origin ?: "AUTOPLAY"
            else -> "MANUAL"
        }
        val ratio = if (totalDurationMs > 0L) (activePlaybackMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
        val inserted = insertEvent(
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
                propensity = impression(song.stableSongKey)?.breakdown?.propensity ?: 1f,
                dedupeKey = dedupeToken
            )
        )
        // Update contextual bandit strictly on observed recommendation impressions (never manual picks)
        if (inserted > 0L && recommended && reward != 0f && outcome !in setOf(PlaybackOutcome.PAUSED, PlaybackOutcome.INTERRUPTED, PlaybackOutcome.FAILURE)) {
            val ctx = impression(song.stableSongKey)?.context ?: return@withContext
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
        moreLikeThis: Boolean = false,
        manualSelection: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (notInterested) {
            preferences.excludeTrack(song.stableSongKey)
        }
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled) return@withContext
        val reward = (ResonanceRewardCalculator.computeReward(
            activePlaybackMs = 0L,
            totalDurationMs = song.durationMs,
            outcome = PlaybackOutcome.EXPLICIT_FEEDBACK,
            favourite = favourite,
            playlistAdd = playlistAdd,
            voluntaryReplay = voluntaryReplay,
            notInterested = notInterested
        ) + (if (moreLikeThis && !notInterested) 3f else 0f) +
            (if (manualSelection && !notInterested) .6f else 0f)).coerceIn(-6f, 8f)
        val kind = when {
            notInterested -> "not_interested"
            moreLikeThis -> "more_like_this"
            favourite -> "favourite"
            playlistAdd -> "playlist_add"
            voluntaryReplay -> "replay"
            manualSelection -> "manual_selection"
            else -> "feedback"
        }
        val inserted = insertEvent(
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
                impression = !manualSelection && impression(song.stableSongKey) != null,
                recommendedOrigin = if (manualSelection) "MANUAL" else impression(song.stableSongKey)?.origin ?: "MANUAL",
                favourite = favourite,
                playlistAdd = playlistAdd,
                voluntaryReplay = voluntaryReplay,
                notInterested = notInterested,
                reward = reward,
                policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                propensity = impression(song.stableSongKey)?.breakdown?.propensity ?: 1f,
                dedupeKey = "fb:$kind:${song.stableSongKey}:${nowMs / 5_000L}"
            )
        )
        if (inserted > 0L && !manualSelection && impression(song.stableSongKey)?.context != null) {
            val ctx = impression(song.stableSongKey)?.context ?: return@withContext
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
        excludedRecordings: List<RecordingIdentity> = emptyList(),
        recentPlayedKeys: Set<String> = emptySet(),
        upcomingKeys: List<String> = emptyList()
    ): List<ResonanceRecommendation> = withContext(Dispatchers.Default) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled || count <= 0) return@withContext emptyList()
        val available = musicRepository.getAllSongs().first().filter { it.isAvailable && !it.isOnline }
        if (available.isEmpty()) return@withContext emptyList()

        val playlistsByTrack = playlistDao.getPlaylistMemberships().groupBy { it.songKey }
            .mapValues { (_, memberships) -> memberships.map { it.playlistId.toString() }.toSet() }
        val playlistKeys = playlistsByTrack.keys
        val events = resonanceDao.getRecentEventsForSource("OFFLINE", 500)
        val seedMeta = ResonanceTrack.fromSong(anchor, inPlaylist = anchor.stableSongKey in playlistKeys)
        val candidateMetas = available.map { song ->
            ResonanceTrack.fromSong(song, inPlaylist = song.stableSongKey in playlistKeys)
        }
        val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
        val ranked = rankShared(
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
            excludedRecordings = excludedRecordings,
            recentPlayedKeys = recentPlayedKeys,
            upcomingKeys = upcomingKeys
        )
        val byKey = candidateMetas.associateBy { it.songKey }
        ranked.forEach { rec ->
            val ctx = buildContextForSong(rec.breakdown, byKey.getValue(rec.song.stableSongKey), seedMeta)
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
        excludedRecordings: List<RecordingIdentity> = emptyList(),
        recentPlayedKeys: Set<String> = emptySet(),
        upcomingKeys: List<String> = emptyList(),
        objective: RecommendationObjective = RecommendationObjective.AUTOPLAY,
        relatedKeys: Set<String> = emptySet()
    ): List<ResonanceRecommendation> = withContext(Dispatchers.Default) {
        val prefs = preferences.read()
        if (!prefs.personalizationEnabled || candidates.isEmpty() || count <= 0) return@withContext emptyList()

        val playlistLookup = HashMap<String, MutableSet<String>>()
        for (pl in library.playlists) {
            for (k in pl.keys) {
                playlistLookup.getOrPut(k) { HashSet() }.add(pl.id)
            }
        }
        val events = resonanceDao.getRecentEventsForSource("ONLINE", 500)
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
        val historicalPlays = library.listening.groupBy { it.key }.mapValues { (_, entries) -> entries.sumOf { it.plays } }
        val candidateMetas = candidates.distinctBy(Song::stableSongKey).map { song ->
            val t = traitsFor(song)
            ResonanceTrack.fromSong(
                song.copy(isLiked = song.stableSongKey in favSet, playCount = historicalPlays[song.stableSongKey] ?: song.playCount),
                inPlaylist = song.stableSongKey in playlistLookup,
                languageOverride = t.language,
                genreOverride = t.genre,
                yearOverride = t.year,
                recordingOverride = t.recordingId
            )
        }
        val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
        val ranked = rankShared(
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
            excludedRecordings = excludedRecordings,
            recentPlayedKeys = recentPlayedKeys,
            upcomingKeys = upcomingKeys, objective = objective, relatedKeys = relatedKeys
        )
        ranked.forEach { rec ->
            val meta = candidateMetas.firstOrNull { it.songKey == rec.song.stableSongKey } ?: return@forEach
            val ctx = buildContextForSong(rec.breakdown, meta, seedMeta)
            markImpression(rec.song.stableSongKey, objective.name, rec.breakdown, ctx)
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
            val events = resonanceDao.getRecentEventsForSource("OFFLINE", 500)
            val metas = available.map { ResonanceTrack.fromSong(it, it.stableSongKey in playlistKeys) }
            val excludedArtists = prefs.excludedArtists.map(::catalogText).toSet()
            val lastPlayedMap = events.groupBy { it.songKey }.mapValues { (_, list) -> list.maxOf { it.timestampMs } }
            val seed = available.sortedWith(
                compareByDescending<Song> { lastPlayedMap[it.stableSongKey] ?: 0L }.thenByDescending { it.isLiked }.thenByDescending { it.playCount }
            ).firstOrNull()?.let { s -> metas.firstOrNull { it.songKey == s.stableSongKey } }

            val b = bandit()
            val shelfList = ArrayList<ResonanceShelf>()

            val forYou = rankShared(seed, metas, events, events.take(6).asReversed().map { it.songKey },
                prefs.excludedTracks, excludedArtists, playlistsByTrack, b, prefs.discoveryIntensity, 10, nowMs,
                objective = RecommendationObjective.FOR_YOU)
            if (forYou.isNotEmpty()) {
                forYou.forEach { markImpression(it.song.stableSongKey, "FOR_YOU", it.breakdown) }
                shelfList += ResonanceShelf("offline_for_you", "For You", "Your tastes and new discoveries",
                    forYou.map { it.song }, forYou.associate { it.song.stableSongKey to it.breakdown })
            }

            val dailyRecs = rankShared(
                seed = seed,
                candidates = metas,
                events = events,
                sessionKeys = events.take(6).asReversed().map { it.songKey },
                excludedKeys = prefs.excludedTracks + forYou.map { it.song.stableSongKey },
                excludedArtists = excludedArtists,
                playlistsByTrack = playlistsByTrack,
                bandit = b,
                discoveryIntensity = prefs.discoveryIntensity,
                count = 12,
                nowMs = nowMs, objective = RecommendationObjective.DAILY_MIX
            )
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

            val discoveryRecs = rankShared(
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
                nowMs = nowMs, objective = RecommendationObjective.DISCOVER
            )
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

            val rediscover = rankShared(
                seed, metas, events, emptyList(), prefs.excludedTracks + events.take(8).map { it.songKey },
                excludedArtists, playlistsByTrack, b, prefs.discoveryIntensity, 10, nowMs,
                objective = RecommendationObjective.REDISCOVER
            )
            if (rediscover.isNotEmpty()) {
                rediscover.forEach { markImpression(it.song.stableSongKey, "REDISCOVER", it.breakdown) }
                shelfList += ResonanceShelf("offline_rediscover", "Rediscover", "Tracks you haven't played recently",
                    rediscover.map { it.song }, rediscover.associate { it.song.stableSongKey to it.breakdown })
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
                    songs = rankShared(null, metas.filter { topArtist.key in it.artistKeys }, events, emptyList(),
                        prefs.excludedTracks, excludedArtists, playlistsByTrack, b, prefs.discoveryIntensity,
                        12, nowMs, objective = RecommendationObjective.DAILY_MIX).map { it.song }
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

        val events = resonanceDao.getRecentEventsForSource("ONLINE", 500)
        val playlistLookup = HashMap<String, MutableSet<String>>()
        for (pl in library.playlists) {
            for (k in pl.keys) playlistLookup.getOrPut(k) { HashSet() }.add(pl.id)
        }
        val historicalPlays = library.listening.groupBy { it.key }.mapValues { (_, entries) -> entries.sumOf { it.plays } }
        val metas = pool.map { s ->
            val t = traitsFor(s)
            ResonanceTrack.fromSong(
                s.copy(isLiked = s.stableSongKey in favSet, playCount = historicalPlays[s.stableSongKey] ?: s.playCount),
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

        val daily = rankShared(
            seed = seedMeta,
            candidates = metas,
            events = events,
            sessionKeys = library.recentTracks.take(6).asReversed(),
            excludedKeys = hiddenSet,
            excludedArtists = excludedArtists,
            playlistsByTrack = playlistLookup,
            bandit = b,
            discoveryIntensity = prefs.discoveryIntensity,
            count = 12,
            nowMs = nowMs, objective = RecommendationObjective.DAILY_MIX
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

        val discovery = rankShared(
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
            nowMs = nowMs, objective = RecommendationObjective.DISCOVER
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

        val rediscover = rankShared(
            seedMeta, metas, events, emptyList(), hiddenSet + library.recentTracks.take(5),
            excludedArtists, playlistLookup, b, prefs.discoveryIntensity, 10, nowMs,
            objective = RecommendationObjective.REDISCOVER
        )
        if (rediscover.isNotEmpty()) {
            rediscover.forEach { markImpression(it.song.stableSongKey, "REDISCOVER", it.breakdown) }
            shelves += ResonanceShelf("online_rediscover", "Rediscover", "Past favourites worth revisiting",
                rediscover.map { it.song }, rediscover.associate { it.song.stableSongKey to it.breakdown })
        }

        val byLang = metas.filter { it.languageKey.isNotEmpty() }.groupBy { it.languageKey }
            .maxByOrNull { it.value.size }
        if (byLang != null && byLang.value.size >= 3) {
            val langLabel = byLang.key.replaceFirstChar { it.uppercase() }
            shelves += ResonanceShelf(
                id = "online_language_mix",
                title = "$langLabel Mix",
                subtitle = "Curated from your $langLabel listening",
                songs = rankShared(null, byLang.value, events, emptyList(), hiddenSet, excludedArtists,
                    playlistLookup, b, prefs.discoveryIntensity, 12, nowMs,
                    objective = RecommendationObjective.DAILY_MIX).map { it.song }
            )
        }

        shelves
    }

    internal suspend fun recommendationSettings() = preferences.read()

    suspend fun setPersonalizationEnabled(enabled: Boolean) = preferences.setPersonalizationEnabled(enabled)
    suspend fun setDiscoveryIntensity(intensity: Float) = preferences.setDiscoveryIntensity(intensity)

    suspend fun clearListeningHistory() = withContext(Dispatchers.IO) {
        banditMutex.withLock {
            profileMutex.withLock {
                resonanceDao.clearEvents()
                profiles.clear()
            }
            resonanceDao.clearBanditState()
            cachedBandit = ResonanceBandit()
            synchronized(impressions) { impressions.clear() }
            graphMutex.withLock { graphs.clear() }
            _resetVersion.value++
        }
    }

    suspend fun resetPersonalization() = withContext(Dispatchers.IO) {
        banditMutex.withLock {
            cachedBandit = ResonanceBandit()
            profileMutex.withLock {
                resonanceDao.clearEvents()
                profiles.clear()
            }
            resonanceDao.clearBanditState()
            preferences.clearExclusions()
            synchronized(impressions) { impressions.clear() }
            graphMutex.withLock { graphs.clear() }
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
