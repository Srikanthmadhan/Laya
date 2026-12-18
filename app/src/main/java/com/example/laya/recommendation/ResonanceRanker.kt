package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.playback.player.RecordingIndex
import com.example.laya.playback.player.RecordingIdentity
import com.example.laya.playback.player.isAlternateVersion
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Multi-signal Resonance ranker with automatic weight renormalization,
 * contextual bandit exploration, negative feedback suppression, and
 * diversity-aware greedy sequencing.
 */
object ResonanceRanker {

    private const val W_TASTE = 0.30f
    private const val W_SESSION = 0.25f
    private const val W_GRAPH = 0.15f
    private const val W_CONTEXT = 0.10f
    private const val W_DISCOVERY = 0.10f
    private const val W_TRANSITION = 0.10f

    fun buildContextVector(
        taste: Float,
        session: Float,
        graph: Float,
        context: Float,
        discovery: Float,
        transition: Float,
        candidate: ResonanceTrack,
        seed: ResonanceTrack?,
        completionRate: Float
    ): FloatArray {
        val sameArtist = if (seed != null && candidate.artistKeys.any(seed.artistKeys::contains)) 1f else 0f
        val sameAlbum = if (seed != null && seed.albumKey.isNotEmpty() && seed.albumKey == candidate.albumKey) 1f else 0f
        val sameGenre = if (seed != null && seed.genreKey.isNotEmpty() && seed.genreKey == candidate.genreKey) 1f else 0f
        val sameLang = if (seed != null && seed.languageKey.isNotEmpty() && seed.languageKey == candidate.languageKey) 1f else 0f
        val eraProx = if (seed != null && seed.year > 0 && candidate.year > 0) {
            (1f - abs(seed.year - candidate.year) / 10f).coerceIn(0f, 1f)
        } else 0f
        val logPlays = (ln(1f + candidate.playCount.coerceAtLeast(0).toFloat()) / ln(51f)).coerceIn(0f, 1f)
        return floatArrayOf(
            1f,
            taste.coerceIn(0f, 1f),
            session.coerceIn(0f, 1f),
            graph.coerceIn(0f, 1f),
            context.coerceIn(0f, 1f),
            discovery.coerceIn(0f, 1f),
            transition.coerceIn(0f, 1f),
            if (candidate.isLiked) 1f else 0f,
            if (candidate.inPlaylist) 1f else 0f,
            logPlays,
            completionRate.coerceIn(0f, 1f),
            sameArtist,
            sameAlbum,
            sameGenre,
            sameLang,
            eraProx
        )
    }

    fun rank(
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
        precomputedVectors: Map<String, FloatArray>? = null,
        precomputedGraph: Map<String, Float>? = null,
        precomputedTransitions: ResonanceTransitionModel? = null,
        excludedRecordings: List<RecordingIdentity> = emptyList()
    ): List<ResonanceRecommendation> {
        if (candidates.isEmpty() || count <= 0) return emptyList()

        val trackVectors = precomputedVectors ?: candidates.associate { it.songKey to ResonanceFeatureSpace.encodeTrack(it) }
            .let { map ->
                if (seed != null && seed.songKey !in map) {
                    map + (seed.songKey to ResonanceFeatureSpace.encodeTrack(seed))
                } else map
            }

        val tasteVec = ResonanceFeatureSpace.buildUserTasteVector(events, trackVectors, nowMs)
        val sessionVec = ResonanceFeatureSpace.buildSessionVector(
            if (sessionKeys.isNotEmpty()) sessionKeys else listOfNotNull(seed?.songKey),
            trackVectors
        )
        val graphScores = precomputedGraph ?: ResonanceGraph(
            tracks = if (seed != null && candidates.none { it.songKey == seed.songKey }) candidates + seed else candidates,
            playlistsByTrack = playlistsByTrack,
            events = events,
            nowMs = nowMs
        ).personalizedProximity(if (sessionKeys.isNotEmpty()) sessionKeys else listOfNotNull(seed?.songKey))

        val transitionModel = precomputedTransitions ?: ResonanceTransitionModel(events, nowMs)
        val seedKey = seed?.songKey
        val transitionAvailable = seedKey != null && transitionModel.hasTransitions(seedKey)

        // Pre-aggregate recent track stats in O(events.size)
        val trackSkips = HashMap<String, Int>()
        val trackCompletions = HashMap<String, Int>()
        val trackPlays = HashMap<String, Int>()
        val trackNotInterested = HashSet<String>()
        val lastPlayedAt = HashMap<String, Long>()
        for (ev in events) {
            if (ev.notInterested) trackNotInterested.add(ev.songKey)
            if (ev.outcome == PlaybackOutcome.EARLY_SKIP.name || ev.outcome == PlaybackOutcome.SKIP.name) {
                trackSkips[ev.songKey] = (trackSkips[ev.songKey] ?: 0) + 1
            } else if (ev.outcome == PlaybackOutcome.COMPLETED.name) {
                trackCompletions[ev.songKey] = (trackCompletions[ev.songKey] ?: 0) + 1
            }
            if (ev.activePlaybackMs >= 5_000L) {
                trackPlays[ev.songKey] = (trackPlays[ev.songKey] ?: 0) + 1
                val prev = lastPlayedAt[ev.songKey] ?: 0L
                if (ev.timestampMs > prev) lastPlayedAt[ev.songKey] = ev.timestampMs
            }
        }

        val tasteAvailable = tasteVec != null
        val sessionAvailable = sessionVec != null
        val graphAvailable = graphScores.isNotEmpty()
        val seedVec = seedKey?.let(trackVectors::get)

        val weightSum = (if (tasteAvailable) W_TASTE else 0f) +
            (if (sessionAvailable) W_SESSION else 0f) +
            (if (graphAvailable) W_GRAPH else 0f) +
            W_CONTEXT +
            W_DISCOVERY +
            (if (transitionAvailable) W_TRANSITION else 0f)

        val normFactor = if (weightSum > 1e-5f) 1f / weightSum else 1f
        val seedLang = seed?.languageKey.orEmpty()

        val seenRecordings = RecordingIndex(
            excludedRecordings + listOfNotNull(seed?.recordingIdentity) +
                candidates.asSequence().filter { it.songKey in excludedKeys || it.songKey in trackNotInterested }
                    .map { it.recordingIdentity }.toList()
        )

        val candidatesByKey = candidates.associateBy { it.songKey }
        val scored = ArrayList<ResonanceRecommendation>(candidates.size.coerceAtMost(2000))
        for (candidate in candidates) {
            val key = candidate.songKey
            if (!candidate.song.isAvailable) continue
            if (key == seedKey || key in excludedKeys || key in trackNotInterested) continue
            if (candidate.artistKeys.any(excludedArtists::contains)) continue
            if (seedLang.isNotEmpty() && candidate.languageKey.isNotEmpty() && seedLang != candidate.languageKey) continue

            val tv = trackVectors[key] ?: continue
            if (seed?.recordingIdentity?.isRemasterSibling(candidate.recordingIdentity) == true) continue
            if (seenRecordings.contains(candidate.recordingIdentity)) continue

            val tasteSim = if (tasteVec != null) ((ResonanceFeatureSpace.cosine(tasteVec, tv) + 1f) * 0.5f) else 0f
            val sessionSim = if (sessionVec != null) ((ResonanceFeatureSpace.cosine(sessionVec, tv) + 1f) * 0.5f) else 0f
            val graphSim = graphScores[key] ?: 0f

            val seedAnchorSim = if (seedVec != null) ((ResonanceFeatureSpace.cosine(seedVec, tv) + 1f) * 0.5f) else 0.5f
            val sameArtist = seed != null && candidate.artistKeys.any(seed.artistKeys::contains)
            val sameAlbum = seed != null && seed.albumKey.isNotEmpty() && seed.albumKey == candidate.albumKey
            val sameGenre = seed != null && seed.genreKey.isNotEmpty() && seed.genreKey == candidate.genreKey
            val closeYear = seed != null && seed.year > 0 && candidate.year > 0 && abs(seed.year - candidate.year) <= 6
            val contextScore = (
                seedAnchorSim * 0.45f +
                    (if (sameArtist) 0.25f else 0f) +
                    (if (sameAlbum) 0.15f else 0f) +
                    (if (sameGenre) 0.10f else 0f) +
                    (if (closeYear) 0.05f else 0f)
                ).coerceIn(0f, 1f)

            val totalPlays = (candidate.playCount + (trackPlays[key] ?: 0)).coerceAtLeast(0)
            val novelty = (1f / (1f + ln(1f + totalPlays.toFloat()))).coerceIn(0f, 1f)
            val discoveryScore = (novelty * (0.4f + 0.6f * discoveryIntensity.coerceIn(0f, 1f))).coerceIn(0f, 1f)
            val transitionProb = if (transitionAvailable && seedKey != null) transitionModel.probability(seedKey, key) else 0f

            val weightedScore = (
                (if (tasteAvailable) W_TASTE * tasteSim else 0f) +
                    (if (sessionAvailable) W_SESSION * sessionSim else 0f) +
                    (if (graphAvailable) W_GRAPH * graphSim else 0f) +
                    W_CONTEXT * contextScore +
                    W_DISCOVERY * discoveryScore +
                    (if (transitionAvailable) W_TRANSITION * transitionProb else 0f)
                ) * normFactor

            val skips = trackSkips[key] ?: 0
            val completions = trackCompletions[key] ?: 0
            val completionRate = if (totalPlays > 0) (completions.toFloat() / totalPlays.toFloat()).coerceIn(0f, 1f) else 0f
            val ctxVec = buildContextVector(
                tasteSim, sessionSim, graphSim, contextScore, discoveryScore, transitionProb,
                candidate, seed, completionRate
            )
            val banditBonus = bandit.explorationBonus(ctxVec, discoveryIntensity, weightedScore)

            val lastTs = lastPlayedAt[key]
            val recencyPenalty = if (lastTs != null) {
                val hoursAgo = ((nowMs - lastTs).coerceAtLeast(0L) / 3_600_000f)
                if (hoursAgo < 24f) 0.22f * exp(-hoursAgo / 6f) else 0f
            } else 0f
            val skipPenalty = (skips.coerceAtMost(4) * 0.12f)
            val altPenalty = if (isAlternateVersion(candidate.song)) 0.08f else 0f
            val totalPenalty = recencyPenalty + skipPenalty + altPenalty

            val finalScore = (weightedScore + banditBonus - totalPenalty).coerceAtLeast(0f)

            val reasons = buildList {
                if (sameArtist && seed != null) add("Same artist as ${seed.song.title}")
                if (sameAlbum && seed != null) add("From album ${candidate.song.album}")
                if (sameGenre && candidate.song.genre != "Unknown") add("Matches ${candidate.song.genre}")
                if (tasteAvailable && tasteSim >= 0.62f) add("Matches your long-term taste")
                if (sessionAvailable && sessionSim >= 0.62f) add("Fits your current session")
                if (graphSim >= 0.35f) add("Connected through your playlists & co-plays")
                if (transitionProb >= 0.25f) add("Frequently follows this track")
                if (candidate.isLiked) add("In your favourites")
                if (banditBonus >= 0.08f) add("Discovery pick for your taste")
                if (isEmpty()) add("Balanced match for your queue")
            }.distinct().take(3)

            scored += ResonanceRecommendation(
                song = candidate.song,
                score = finalScore,
                breakdown = ResonanceSignalBreakdown(
                    taste = tasteSim,
                    session = sessionSim,
                    graph = graphSim,
                    context = contextScore,
                    discovery = discoveryScore,
                    transition = transitionProb,
                    banditBonus = banditBonus,
                    penalties = totalPenalty,
                    finalScore = finalScore,
                    policyVersion = ResonanceRewardCalculator.POLICY_VERSION,
                    propensity = 0f,
                    reasons = reasons
                )
            )
        }

        if (scored.isEmpty()) return emptyList()
        scored.sortWith(compareByDescending<ResonanceRecommendation> { it.score }.thenBy { it.song.stableSongKey })

        // Compute softmax propensity across top candidates
        val topPool = scored.asSequence().filter { rec ->
            val meta = candidatesByKey.getValue(rec.song.stableSongKey)
            seenRecordings.add(meta.recordingIdentity)
        }.take((count * 5).coerceAtLeast(20)).toList()
        if (topPool.isEmpty()) return emptyList()
        val maxLogit = topPool.first().score
        var expSum = 0f
        for (item in topPool) {
            expSum += exp(((item.score - maxLogit) * 6f).coerceIn(-12f, 0f))
        }

        // Diversity-aware greedy reranking (relax artist/album limits for tiny catalogues)
        val result = ArrayList<ResonanceRecommendation>(count)
        val artistCap = if (topPool.size < 8) 3 else 2
        val albumCap = if (topPool.size < 8) 3 else 2
        val artistCounts = HashMap<String, Int>()
        val albumCounts = HashMap<String, Int>()
        val byKey = candidatesByKey

        var lastArtist: String? = null
        val deferred = ArrayList<ResonanceRecommendation>()

        fun trySelect(rec: ResonanceRecommendation, strict: Boolean): Boolean {
            val meta = byKey[rec.song.stableSongKey] ?: return false
            val primaryArtist = meta.artistKeys.firstOrNull()
            if (strict && primaryArtist != null) {
                if (primaryArtist == lastArtist && topPool.size >= 6) return false
                if ((artistCounts[primaryArtist] ?: 0) >= artistCap) return false
            }
            if (strict && meta.albumKey.isNotEmpty() && (albumCounts[meta.albumKey] ?: 0) >= albumCap) {
                return false
            }
            val prop = (exp(((rec.score - maxLogit) * 6f).coerceIn(-12f, 0f)) / expSum.coerceAtLeast(1e-6f))
                .coerceIn(0.01f, 1f)
            result += rec.copy(breakdown = rec.breakdown.copy(propensity = prop))
            lastArtist = primaryArtist
            if (primaryArtist != null) artistCounts[primaryArtist] = (artistCounts[primaryArtist] ?: 0) + 1
            if (meta.albumKey.isNotEmpty()) albumCounts[meta.albumKey] = (albumCounts[meta.albumKey] ?: 0) + 1
            return true
        }

        for (rec in topPool) {
            if (result.size >= count) break
            if (!trySelect(rec, strict = true)) deferred += rec
        }
        // Progressive relaxation if strict diversity left fewer than `count`
        if (result.size < count) {
            for (rec in deferred) {
                if (result.size >= count) break
                trySelect(rec, strict = false)
            }
        }
        return result
    }
}
