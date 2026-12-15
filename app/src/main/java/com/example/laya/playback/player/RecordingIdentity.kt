package com.example.laya.playback.player

import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import java.text.Normalizer
import java.util.Locale

private val releaseSuffix = Regex("""\s*[\[(][^\])]*(?:remaster(?:ed)?|album version|official audio|deluxe)[^\])]*[\])]""", RegexOption.IGNORE_CASE)
private val punctuation = Regex("""[^\p{L}\p{M}\p{N}]+""")
private val variant = Regex("""\b(remix|sped up|slowed|karaoke|tribute|cover version|lo fi|reverb|instrumental|live version)\b""")

internal fun catalogText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(punctuation, " ").trim()
        .takeUnless { it in setOf("unknown", "unknown artist", "unknown album", "various artists") }.orEmpty()

internal fun isAlternateVersion(song: Song): Boolean =
    variant.containsMatchIn(catalogText(song.title))

data class RecordingIdentity(
    val title: String,
    val artists: Set<String>,
    val durationMs: Long,
    val recordingId: String? = null
) {
    fun matches(other: RecordingIdentity): Boolean {
        if (recordingId != null && recordingId == other.recordingId) return true
        return title.isNotEmpty() && title == other.title && artists.any(other.artists::contains) &&
            durationMs > 0 && other.durationMs > 0 && kotlin.math.abs(durationMs - other.durationMs) <= 3_000
    }
}

internal fun Song.recordingIdentity(recordingId: String? = null) = RecordingIdentity(
    catalogText(title.replace(releaseSuffix, "")),
    ArtistCreditParser.parse(artist, title).mapNotNull { catalogText(it.name).takeIf(String::isNotEmpty) }.toSet(),
    durationMs,
    recordingId?.filter(Char::isLetterOrDigit)?.uppercase(Locale.ROOT)?.takeIf { it.length == 12 }
)

internal class RecordingIndex(initial: Collection<RecordingIdentity>) {
    private val byTitle = initial.groupByTo(mutableMapOf(), RecordingIdentity::title)
    private val ids = initial.mapNotNullTo(mutableSetOf(), RecordingIdentity::recordingId)

    fun contains(recording: RecordingIdentity): Boolean =
        recording.recordingId in ids || byTitle[recording.title].orEmpty().any(recording::matches)

    fun add(recording: RecordingIdentity): Boolean {
        if (contains(recording)) return false
        recording.recordingId?.let(ids::add)
        byTitle.getOrPut(recording.title, ::mutableListOf).add(recording)
        return true
    }
}
