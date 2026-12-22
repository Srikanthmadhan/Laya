package com.example.laya.ui.lyrics

import com.example.laya.data.remote.LrcLibRecord
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.playback.player.catalogText
import kotlin.math.abs

object LyricsMatcher {

    private val VERSION_QUALIFIERS = setOf(
        "live", "remix", "cover", "mashup", "slowed", "reverb", "lofi", "lo-fi",
        "acoustic", "karaoke", "unplugged", "instrumental", "sped", "8d", "radio", "edit"
    )

    fun extractQualifiers(text: String): Set<String> {
        val normalized = catalogText(text)
        if (normalized.isEmpty()) return emptySet()
        return normalized.split(' ').filterTo(HashSet()) { it in VERSION_QUALIFIERS }
    }

    fun scoreCandidate(song: Song, candidate: LrcLibRecord): Int? {
        val candTitle = candidate.trackName ?: candidate.name ?: return null
        val candArtist = candidate.artistName.orEmpty()
        if (candTitle.isBlank()) return null

        val songTitleNorm = catalogText(song.title)
        val candTitleNorm = catalogText(candTitle)
        if (songTitleNorm.isEmpty() || candTitleNorm.isEmpty()) return null

        // Reject mismatched recording version qualifiers (e.g., original vs mashup/remix/live/cover)
        val songQuals = extractQualifiers(song.title)
        val candQuals = extractQualifiers(candTitle)
        if (songQuals != candQuals) return null

        // Check title alignment
        val titleScore = when {
            songTitleNorm == candTitleNorm -> 50
            candTitleNorm.startsWith(songTitleNorm) || songTitleNorm.startsWith(candTitleNorm) -> 35
            candTitleNorm.contains(songTitleNorm) || songTitleNorm.contains(candTitleNorm) -> 22
            else -> return null
        }

        // Check credited artist alignment
        val songArtists = ArtistCreditParser.parse(song.artist, song.title).map { catalogText(it.name) }.filter(String::isNotEmpty)
        val candArtists = ArtistCreditParser.parse(candArtist, candTitle).map { catalogText(it.name) }.filter(String::isNotEmpty)
        val artistMatches = songArtists.any { sa ->
            candArtists.any { ca -> ca == sa || ca.contains(sa) || sa.contains(ca) }
        }
        if (songArtists.isNotEmpty() && !artistMatches) return null

        // Duration validation: prefer within +/- 2s, reject > 5s when song duration is known
        val songDurationSec = (song.durationMs / 1000.0)
        val candDurationSec = candidate.duration ?: 0.0
        val durationScore = if (songDurationSec > 1.0 && candDurationSec > 1.0) {
            val diff = abs(songDurationSec - candDurationSec)
            when {
                diff <= 2.0 -> 30
                diff <= 5.0 -> 15
                else -> return null
            }
        } else 5

        val albumScore = if (song.album.isNotBlank() && !candidate.albumName.isNullOrBlank() &&
            catalogText(song.album) == catalogText(candidate.albumName)
        ) 10 else 0

        val syncBonus = when {
            !candidate.syncedLyrics.isNullOrBlank() -> 12
            !candidate.plainLyrics.isNullOrBlank() -> 4
            candidate.instrumental -> 2
            else -> return null
        }

        return titleScore + 25 + durationScore + albumScore + syncBonus
    }

    fun hasValidSync(record: LrcLibRecord): Boolean = record.syncedLyrics?.let { raw ->
        LyricsParser.parse("candidate", raw, true).let { it.isSynced && it.lines.any { line -> line.text.isNotBlank() } }
    } == true

    fun selectBest(song: Song, candidates: List<LrcLibRecord>): LrcLibRecord? =
        candidates.mapNotNull { cand -> scoreCandidate(song, cand)?.let { cand to it } }
            .maxWithOrNull(compareBy<Pair<LrcLibRecord, Int>> { hasValidSync(it.first) }.thenBy { it.second })
            ?.first

    fun rankForManualChoice(song: Song, candidates: List<LrcLibRecord>): List<LrcLibRecord> =
        candidates.filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() || it.instrumental }
            .sortedByDescending { scoreCandidate(song, it) ?: 0 }
}
