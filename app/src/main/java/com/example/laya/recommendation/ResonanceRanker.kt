package com.example.laya.recommendation

import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.playback.player.RecordingIndex
import com.example.laya.playback.player.RecordingIdentity
import com.example.laya.playback.player.isAlternateVersion
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Multi-signal Resonance ranker with automatic weight renormalization,
 * contextual bandit exploration, negative feedback suppression, and
 * diversity-aware greedy sequencing.
 */
object ResonanceRanker {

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
        excludedRecordings: List<RecordingIdentity> = emptyList(),
        objective: RecommendationObjective = RecommendationObjective.AUTOPLAY,
        weights: RecommendationWeights = RecommendationWeights.forObjective(objective),
        historicalWeights: Map<String, Float> = emptyMap(),
        exposures: Map<String, RecommendationExposure> = emptyMap(),
        recentPlayedKeys: Set<String> = emptySet(),
        upcomingKeys: List<String> = emptyList(),
        relatedKeys: Set<String> = emptySet(),
        random: Random = Random.Default
    ): List<ResonanceRecommendation> {
        if (candidates.isEmpty() || count <= 0) return emptyList()

        val trackVectors = precomputedVectors ?: candidates.associate { it.songKey to ResonanceFeatureSpace.encodeTrack(it) }
            .let { map ->
                if (seed != null && seed.songKey !in map) {
                    map + (seed.songKey to ResonanceFeatureSpace.encodeTrack(seed))
                } else map
            }

        val observedEvents = events.filter { it.timestampMs <= nowMs }
        val tasteVec = ResonanceFeatureSpace.buildUserTasteVector(observedEvents, trackVectors, nowMs, historicalWeights)
            ?: ResonanceFeatureSpace.buildSessionVector(
                candidates.asSequence().filter { it.isLiked || it.inPlaylist }.take(24).map { it.songKey }.toList(),
                trackVectors
            )
        val sessionVec = ResonanceFeatureSpace.buildSessionVector(
            if (sessionKeys.isNotEmpty()) sessionKeys else listOfNotNull(seed?.songKey),
            trackVectors
        )
        val graphScores = precomputedGraph ?: ResonanceGraph(
            tracks = if (seed != null && candidates.none { it.songKey == seed.songKey }) candidates + seed else candidates,
            playlistsByTrack = playlistsByTrack,
            events = observedEvents,
            nowMs = nowMs
        ).personalizedProximity((sessionKeys + listOfNotNull(seed?.songKey)).distinct(), nowMs)

        val transitionModel = precomputedTransitions ?: ResonanceTransitionModel(observedEvents, nowMs)
        val seedKey = seed?.songKey
        val transitionAvailable = seedKey != null && transitionModel.hasTransitions(seedKey)

        // Pre-aggregate recent track stats in O(events.size)
        val trackSkips = HashMap<String, Int>()
        val trackCompletions = HashMap<String, Int>()
        val trackPlays = HashMap<String, Int>()
        val trackNotInterested = HashSet<String>()
        val lastPlayedAt = HashMap<String, Long>()
        for (ev in observedEvents) {
            if (ev.outcome in setOf(PlaybackOutcome.FAILURE.name, PlaybackOutcome.INTERRUPTED.name, PlaybackOutcome.PAUSED.name)) continue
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
        val graphAvailable = graphScores.isNotEmpty() || relatedKeys.isNotEmpty()
        val seedVec = seedKey?.let(trackVectors::get)

        val contextAvailable = seed != null
        val weightSum = (if (tasteAvailable) weights.taste else 0f) +
            (if (sessionAvailable || transitionAvailable) weights.session else 0f) +
            (if (graphAvailable) weights.graph else 0f) +
            (if (contextAvailable) weights.context else 0f) + weights.discovery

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
            if (objective in setOf(RecommendationObjective.AUTOPLAY, RecommendationObjective.RADIO) &&
                seedLang.isNotEmpty() && candidate.languageKey.isNotEmpty() && seedLang != candidate.languageKey) continue

            val tv = trackVectors[key] ?: continue
            if (seed?.recordingIdentity?.isRemasterSibling(candidate.recordingIdentity) == true) continue
            if (seenRecordings.contains(candidate.recordingIdentity)) continue

            val tasteSim = if (tasteVec != null) ((ResonanceFeatureSpace.cosine(tasteVec, tv) + 1f) * 0.5f) else 0f
            val sessionSim = if (sessionVec != null) ((ResonanceFeatureSpace.cosine(sessionVec, tv) + 1f) * 0.5f) else 0f
            val graphSim = maxOf(graphScores[key] ?: 0f, if (key in relatedKeys) .35f else 0f)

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

            val totalPlays = maxOf(candidate.playCount, trackPlays[key] ?: 0).coerceAtLeast(0)
            if (objective == RecommendationObjective.REDISCOVER && totalPlays == 0 && !candidate.isLiked && key !in historicalWeights) continue
            val novelty = (1f / (1f + ln(1f + totalPlays.toFloat()))).coerceIn(0f, 1f)
            val relevance = maxOf(graphSim, contextScore, if (tasteAvailable) tasteSim else 0f,
                if (sessionAvailable) (sessionSim - .5f).coerceAtLeast(0f) * 2f else 0f)
            val discoveryScore = if (objective == RecommendationObjective.REDISCOVER) {
                val ageDays = lastPlayedAt[key]?.let { (nowMs - it).coerceAtLeast(0L) / 86_400_000f } ?: 90f
                (ageDays / 30f).coerceIn(0f, 1f)
            } else novelty * (if (contextAvailable || tasteAvailable || graphAvailable) .35f + .65f * relevance else 1f)
            val transitionProb = if (transitionAvailable) transitionModel.probability(requireNotNull(seedKey), key) else 0f
            val sessionSignal = if (transitionAvailable) .75f * sessionSim + .25f * transitionProb else sessionSim
            val weightedScore = (
                (if (tasteAvailable) weights.taste * tasteSim else 0f) +
                    (if (sessionAvailable || transitionAvailable) weights.session * sessionSignal else 0f) +
                    (if (graphAvailable) weights.graph * graphSim else 0f) +
                    (if (contextAvailable) weights.context * contextScore else 0f) +
                    weights.discovery * discoveryScore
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
            val exposurePenalty = exposures[key]?.let { exposure ->
                val hours = (nowMs - exposure.lastAtMs).coerceAtLeast(0L) / 3_600_000f
                (.16f + .04f * exposure.count.coerceAtMost(4)) * exp(-hours / 6f)
            } ?: 0f
            val repeatedPenalty = if (key in recentPlayedKeys) .20f else 0f
            val totalPenalty = recencyPenalty + skipPenalty + altPenalty + exposurePenalty + repeatedPenalty

            val finalScore = (weightedScore + banditBonus - totalPenalty).coerceAtLeast(0f)

            val reasons = buildList {
                if (sameArtist) add("Same artist as ${requireNotNull(seed).song.title}")
                if (sameAlbum) add("From album ${candidate.song.album}")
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

        // Keep a bounded high-relevance pool, deduplicated by canonical recording.
        val topPool = scored.asSequence().filter { rec ->
            seenRecordings.add(candidatesByKey.getValue(rec.song.stableSongKey).recordingIdentity)
        }.take((count * 8).coerceIn(24, 240)).toMutableList()
        if (topPool.isEmpty()) return emptyList()

        val result = ArrayList<ResonanceRecommendation>(count)
        val artistCounts = HashMap<String, Int>()
        val albumCounts = HashMap<String, Int>()
        for (key in upcomingKeys) {
            val track = candidatesByKey[key] ?: continue
            track.artistKeys.firstOrNull()?.let { artistCounts.merge(it, 1, Int::plus) }
            if (track.albumKey.isNotEmpty()) albumCounts.merge(track.albumKey, 1, Int::plus)
        }
        var lastArtist: String? = null
        val highConfidence = topPool.take((count * 2).coerceAtLeast(6)).mapTo(hashSetOf()) { it.song.stableSongKey }
        val unheard = topPool.filter { rec ->
            val key = rec.song.stableSongKey
            candidatesByKey.getValue(key).playCount == 0 && (trackPlays[key] ?: 0) == 0 && key !in historicalWeights
        }.mapTo(hashSetOf()) { it.song.stableSongKey }
        val noveltySlots = when (objective) {
            RecommendationObjective.DISCOVER -> 5
            RecommendationObjective.REDISCOVER -> 0
            else -> (3 + (discoveryIntensity - .20f) * 4).toInt().coerceIn(2, 5)
        }

        while (result.size < count && topPool.isNotEmpty()) {
            val diverse = topPool.filter { rec ->
                val meta = candidatesByKey.getValue(rec.song.stableSongKey)
                val artist = meta.artistKeys.firstOrNull()
                (artist == null || ((artistCounts[artist] ?: 0) < 2 && artist != lastArtist)) &&
                    (meta.albumKey.isEmpty() || (albumCounts[meta.albumKey] ?: 0) < 2)
            }
            val eligible = diverse.ifEmpty { topPool }
            val slot = result.size % 10
            val objectivePool = when {
                slot == 9 && objective != RecommendationObjective.REDISCOVER ->
                    eligible.filter { it.breakdown.graph > .08f && it.song.stableSongKey !in highConfidence }
                slot in (9 - noveltySlots)..8 && noveltySlots > 0 ->
                    eligible.filter { it.song.stableSongKey in unheard && (it.breakdown.graph > 0f || it.breakdown.context > .18f || !contextAvailable) }
                else -> eligible.filter { it.song.stableSongKey in highConfidence }
            }.ifEmpty { eligible }
            val target = objectivePool.filter { rec ->
                exposures[rec.song.stableSongKey]?.let { nowMs - it.lastAtMs >= 10 * 60_000L } ?: true
            }.ifEmpty { objectivePool }
            val maxScore = target.maxOf { it.score }
            val probabilities = target.map { exp(((it.score - maxScore) * 10f).coerceIn(-14f, 0f)) }
            val sum = probabilities.sum()
            var draw = random.nextFloat() * sum
            var selectedIndex = target.lastIndex
            for (index in probabilities.indices) {
                draw -= probabilities[index]
                if (draw <= 0f) {
                    selectedIndex = index
                    break
                }
            }
            val selected = target[selectedIndex]
            val probability = (probabilities[selectedIndex] / sum.coerceAtLeast(1e-6f)).coerceIn(0.0001f, 1f)
            result += selected.copy(breakdown = selected.breakdown.copy(propensity = probability))
            topPool.remove(selected)
            val meta = candidatesByKey.getValue(selected.song.stableSongKey)
            lastArtist = meta.artistKeys.firstOrNull()
            lastArtist?.let { artistCounts.merge(it, 1, Int::plus) }
            if (meta.albumKey.isNotEmpty()) albumCounts.merge(meta.albumKey, 1, Int::plus)
        }
        return result
    }
}
