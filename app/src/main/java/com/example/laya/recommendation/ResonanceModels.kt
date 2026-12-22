package com.example.laya.recommendation

import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.RecordingIdentity
import com.example.laya.playback.player.catalogText
import com.example.laya.playback.player.recordingIdentity

enum class PlaybackOutcome {
    COMPLETED,
    PARTIAL_75,
    PARTIAL_50,
    EARLY_SKIP,
    SKIP,
    INTERRUPTED,
    FAILURE,
    PAUSED,
    EXPLICIT_FEEDBACK
}

data class ResonanceTrack(
    val song: Song,
    val songKey: String = song.stableSongKey,
    val artistKeys: List<String>,
    val albumKey: String,
    val genreKey: String,
    val languageKey: String,
    val year: Int,
    val durationMs: Long,
    val isOnline: Boolean,
    val isLiked: Boolean,
    val inPlaylist: Boolean,
    val playCount: Int,
    val recordingIdentity: RecordingIdentity
) {
    companion object {
        fun fromSong(
            song: Song,
            inPlaylist: Boolean = false,
            languageOverride: String? = null,
            genreOverride: String? = null,
            yearOverride: Int? = null,
            recordingOverride: String? = null
        ): ResonanceTrack {
            val artists = ArtistCreditParser.parse(song.artist, song.title)
                .map { catalogText(it.name) }
                .filter(String::isNotEmpty)
            val resolvedGenre = genreOverride?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }
                ?: song.genre.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }
                ?: ""
            val resolvedLanguage = languageOverride?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }
                ?: song.catalogueLanguage.orEmpty()
            val resolvedYear = yearOverride?.takeIf { it > 0 } ?: song.year
            return ResonanceTrack(
                song = song,
                songKey = song.stableSongKey,
                artistKeys = artists,
                albumKey = catalogText(song.album),
                genreKey = catalogText(resolvedGenre),
                languageKey = catalogText(resolvedLanguage),
                year = resolvedYear,
                durationMs = song.durationMs,
                isOnline = song.isOnline,
                isLiked = song.isLiked,
                inPlaylist = inPlaylist,
                playCount = song.playCount,
                recordingIdentity = song.recordingIdentity(recordingOverride ?: song.recordingId)
            )
        }
    }
}

enum class RecommendationObjective {
    AUTOPLAY, FOR_YOU, DAILY_MIX, DISCOVER, RADIO, REDISCOVER
}

data class RecommendationWeights(
    val graph: Float = .30f,
    val session: Float = .25f,
    val taste: Float = .15f,
    val discovery: Float = .20f,
    val context: Float = .10f
) {
    companion object {
        fun forObjective(objective: RecommendationObjective): RecommendationWeights = when (objective) {
            RecommendationObjective.AUTOPLAY, RecommendationObjective.RADIO -> RecommendationWeights()
            RecommendationObjective.FOR_YOU, RecommendationObjective.DAILY_MIX -> RecommendationWeights(.30f, .15f, .30f, .15f, .10f)
            RecommendationObjective.DISCOVER -> RecommendationWeights(.30f, .15f, .15f, .30f, .10f)
            RecommendationObjective.REDISCOVER -> RecommendationWeights(.25f, .10f, .40f, .10f, .15f)
        }
    }
}

data class RecommendationExposure(val count: Int, val lastAtMs: Long)

data class ResonanceSignalBreakdown(
    val taste: Float,
    val session: Float,
    val graph: Float,
    val context: Float,
    val discovery: Float,
    val transition: Float,
    val banditBonus: Float,
    val penalties: Float,
    val finalScore: Float,
    val policyVersion: String,
    val propensity: Float,
    val reasons: List<String>
)

data class ResonanceRecommendation(
    val song: Song,
    val score: Float,
    val breakdown: ResonanceSignalBreakdown
)

data class ResonanceShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val songs: List<Song>,
    val explanations: Map<String, ResonanceSignalBreakdown> = emptyMap()
)

object ResonanceRewardCalculator {
    const val POLICY_VERSION = "resonance-graph-v2"

    fun computeReward(
        activePlaybackMs: Long,
        totalDurationMs: Long,
        outcome: PlaybackOutcome,
        favourite: Boolean = false,
        playlistAdd: Boolean = false,
        voluntaryReplay: Boolean = false,
        notInterested: Boolean = false,
        priorRecentSkips: Int = 0
    ): Float {
        if (outcome == PlaybackOutcome.INTERRUPTED || outcome == PlaybackOutcome.FAILURE || outcome == PlaybackOutcome.PAUSED) {
            return 0f
        }
        var reward = 0f
        if (favourite) reward += 5f
        if (playlistAdd) reward += 4f
        if (voluntaryReplay) reward += 3f

        val ratio = if (totalDurationMs > 0L) (activePlaybackMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1.5f) else 0f
        when {
            outcome == PlaybackOutcome.COMPLETED || ratio >= 0.80f -> reward += 3f
            outcome == PlaybackOutcome.PARTIAL_75 || ratio >= 0.75f -> reward += 2f
            outcome == PlaybackOutcome.PARTIAL_50 || ratio >= 0.50f -> reward += 1f
        }

        if (outcome == PlaybackOutcome.EARLY_SKIP && activePlaybackMs < 10_000L) {
            reward += if (priorRecentSkips >= 1) -4f else -3f
        } else if (outcome == PlaybackOutcome.SKIP && priorRecentSkips >= 1) {
            reward -= 4f
        }

        if (notInterested) reward -= 6f
        return reward.coerceIn(-6f, 8f)
    }

    fun classifyOutcome(
        activePlaybackMs: Long,
        totalDurationMs: Long,
        completed: Boolean,
        skipped: Boolean,
        interrupted: Boolean,
        failed: Boolean
    ): PlaybackOutcome = when {
        failed -> PlaybackOutcome.FAILURE
        interrupted -> PlaybackOutcome.INTERRUPTED
        completed -> PlaybackOutcome.COMPLETED
        skipped && activePlaybackMs < 10_000L -> PlaybackOutcome.EARLY_SKIP
        skipped -> PlaybackOutcome.SKIP
        totalDurationMs > 0L && activePlaybackMs >= totalDurationMs * 0.75 -> PlaybackOutcome.PARTIAL_75
        totalDurationMs > 0L && activePlaybackMs >= totalDurationMs * 0.50 -> PlaybackOutcome.PARTIAL_50
        else -> PlaybackOutcome.PAUSED
    }
}
