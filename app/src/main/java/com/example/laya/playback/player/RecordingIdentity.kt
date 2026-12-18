package com.example.laya.playback.player

import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.domain.parser.jaroWinkler
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

private val punctuation = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val unknownCredits = setOf("unknown", "unknown artist", "unknown album", "various artists")
private val variant = Regex("""\b(remix|sped up|slowed|karaoke|tribute|cover(?: version)?|lo fi|reverb|instrumental|live|acoustic|remaster(?:ed)?)\b""")
private val releaseSuffix = Regex("""\s*[\[(]\s*(?:from\s+|original\s+motion\s+picture\s+soundtrack|official\s+audio|deluxe(?:\s+edition)?|compilation(?:\s+version)?)[^\])]*[\])]\s*$""", RegexOption.IGNORE_CASE)
private val isrc = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val remasterSuffix = Regex("""\s+(?:(?:19|20)\d{2}\s+)?remaster(?:ed)?(?:\s+(?:19|20)\d{2})?$""")

internal const val RECENT_RECORDING_LIMIT = 30

internal fun catalogText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(punctuation, " ").trim()
        .takeUnless(unknownCredits::contains).orEmpty()

internal fun isAlternateVersion(song: Song): Boolean =
    variant.containsMatchIn(catalogText(withoutReleaseSuffix(song.title)))

private fun withoutReleaseSuffix(title: String): String =
    title.replace(releaseSuffix) { match ->
        if (variant.containsMatchIn(catalogText(match.value))) match.value else ""
    }

data class RecordingIdentity(
    val title: String,
    val artists: Set<String>,
    val durationMs: Long,
    val recordingId: String? = null
) {
    private val versions = variant.findAll(title).map { it.value.removeSuffix("ed") }.toSet()
    private val tokens = title.split(' ').toSet()
    private val numbers = tokens.filter { part -> part.any(Char::isDigit) }.toSet()
    private val remasterBase = if ("remaster" in versions) title.replace(remasterSuffix, "") else title

    internal fun isRemasterSibling(other: RecordingIdentity): Boolean {
        return title != other.title && (remasterBase != title || other.remasterBase != other.title) &&
            remasterBase.isNotEmpty() && remasterBase == other.remasterBase &&
            artists.isNotEmpty() && artists == other.artists &&
            durationMs > 0 && other.durationMs > 0 && abs(durationMs - other.durationMs) <= 3_000
    }

    fun matches(other: RecordingIdentity): Boolean {
        if (versions != other.versions) return false
        val id = recordingId?.takeIf(isrc::matches)
        val otherId = other.recordingId?.takeIf(isrc::matches)
        if (id != null && otherId != null) return id == otherId &&
            (versions.isEmpty() || title == other.title)
        if (title.isBlank() || other.title.isBlank() || artists.isEmpty() || artists != other.artists ||
            durationMs <= 0 || other.durationMs <= 0 || abs(durationMs - other.durationMs) > 3_000
        ) return false
        if (title == other.title) return true
        if (versions.isNotEmpty() || numbers != other.numbers || tokens.size < 2 || other.tokens.size < 2) return false
        val shared = tokens.count(other.tokens::contains)
        return shared * 3 >= (tokens.size + other.tokens.size - shared) * 2 &&
            jaroWinkler(title.take(160), other.title.take(160)) >= 0.95
    }
}

internal object CanonicalRecordingResolver {
    fun resolve(song: Song, recordingId: String?): RecordingIdentity {
        fun validIsrc(value: String?): String? = value?.trim()
            ?.replace("-", "")?.replace(" ", "")?.uppercase(Locale.ROOT)?.takeIf(isrc::matches)

        return RecordingIdentity(
            catalogText(withoutReleaseSuffix(song.title)),
            ArtistCreditParser.parse(song.artist, song.title)
                .mapNotNull { catalogText(it.name).takeIf(String::isNotEmpty) }.toSet(),
            song.durationMs,
            validIsrc(recordingId) ?: validIsrc(song.recordingId)
        )
    }
}

internal fun Song.recordingIdentity(recordingId: String? = null) =
    CanonicalRecordingResolver.resolve(this, recordingId)

internal class RecordingIndex(initial: Collection<RecordingIdentity> = emptyList()) {
    private data class Bucket(val artists: Set<String>, val duration: Long)

    private val byBucket = HashMap<Bucket, MutableList<RecordingIdentity>>()
    private val byId = HashMap<String, MutableList<RecordingIdentity>>()

    init {
        initial.forEach(::add)
    }

    fun contains(recording: RecordingIdentity): Boolean {
        if (byId[recording.recordingId].orEmpty().any(recording::matches)) return true
        if (recording.artists.isEmpty() || recording.durationMs <= 0) return false
        val slot = recording.durationMs / 3_000L
        for (duration in slot - 1..slot + 1) {
            if (byBucket[Bucket(recording.artists, duration)].orEmpty().any(recording::matches)) return true
        }
        return false
    }

    fun add(recording: RecordingIdentity): Boolean {
        if (contains(recording)) return false
        recording.recordingId?.let { byId.getOrPut(it, ::mutableListOf).add(recording) }
        if (recording.artists.isNotEmpty() && recording.durationMs > 0) {
            byBucket.getOrPut(Bucket(recording.artists, recording.durationMs / 3_000L), ::mutableListOf).add(recording)
        }
        return true
    }
}

internal fun recentRecordingKeys(keys: List<String>, identity: (String) -> RecordingIdentity?): Set<String> {
    val recordings = RecordingIndex()
    return keys.asSequence().distinct().filter { key -> identity(key)?.let(recordings::add) != false }
        .take(RECENT_RECORDING_LIMIT).toSet()
}
