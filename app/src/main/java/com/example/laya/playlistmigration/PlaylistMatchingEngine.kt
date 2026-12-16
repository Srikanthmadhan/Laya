package com.example.laya.playlistmigration

import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.domain.model.Song
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal enum class MatchStatus { MATCHED, REVIEW, UNAVAILABLE, SKIPPED }

@Serializable
internal data class MatchCandidate(
    val track: LayaOnlineTrack,
    val score: Int,
    val durationDifferenceMs: Long?,
    val reasons: List<String>,
    val similarityScore: Double = score.toDouble()
)

@Serializable
internal data class ImportMatch(
    val status: MatchStatus,
    val candidates: List<MatchCandidate> = emptyList(),
    val selected: LayaOnlineTrack? = null
)

internal class PlaylistMatchingEngine(private val search: suspend (String) -> List<Song>) {
    suspend fun match(source: ImportTrack): ImportMatch {
        if (!source.searchable) return ImportMatch(MatchStatus.UNAVAILABLE)
        val candidates = linkedMapOf<String, Song>()
        for (query in queries(source)) {
            search(query).asSequence().filter { it.isOnline && it.isAvailable }.take(20)
                .forEach { candidates.putIfAbsent(it.stableSongKey, it) }
            val result = rank(source, candidates.values)
            if (result.selected != null) {
                val exactId = normalizeIsrc(source.isrc)?.let { it == catalogueIsrc(result.selected) } == true
                if (exactId) return result
            }
        }
        return rank(source, candidates.values)
    }

    private fun queries(source: ImportTrack): List<String> = listOfNotNull(
        source.artists.firstOrNull()?.let { "${source.title} $it" },
        source.album?.let { "${source.title} $it" },
        source.albumArtists.firstOrNull()?.let { "${source.title} $it" },
        source.artists.maxByOrNull(String::length)?.let { "${normalize(source.title)} ${normalize(it)}" },
        normalize(source.title).ifBlank { source.title }
    ).map { it.take(250) }.distinctBy(::normalize)

    internal companion object {
        private val versionTokens = mapOf(
            "live" to "live", "cover" to "cover", "remix" to "remix", "acoustic" to "acoustic",
            "karaoke" to "karaoke", "instrumental" to "instrumental", "remaster(?:ed)?" to "remaster",
            "re[ -]?record(?:ed|ing)" to "rerecording", "sped[ -]?up" to "sped up",
            "slowed" to "slowed", "clean" to "clean", "explicit" to "explicit"
        )
        private val soundtrack = Regex("\\b(?:original motion picture(?: sound ?track)?|original sound ?track|ost)\\b")

        fun rank(source: ImportTrack, songs: Collection<Song>): ImportMatch {
            val scored = songs.asSequence().filter { it.isOnline && it.isAvailable }
                .distinctBy(Song::stableSongKey).map { score(source, it) }
                .sortedByDescending { it.first.similarityScore }.toList()
            val winner = scored.firstOrNull { (candidate, valid) -> valid && candidate.similarityScore >= 90 }
            val options = scored.take(5).map { it.first }
            return when {
                winner != null -> ImportMatch(MatchStatus.MATCHED, options, winner.first.track)
                options.firstOrNull()?.similarityScore?.let { it >= 70 } == true -> ImportMatch(MatchStatus.REVIEW, options)
                else -> ImportMatch(MatchStatus.UNAVAILABLE, options)
            }
        }

        private fun catalogueIsrc(track: LayaOnlineTrack) =
            normalizeIsrc((track.traits?.get("isrc") as? JsonPrimitive)?.content)
        private fun score(source: ImportTrack, candidate: Song): Pair<MatchCandidate, Boolean> {
            val sourceId = normalizeIsrc(source.isrc)
            val candidateId = normalizeIsrc(candidate.recordingId)
            val conflictingId = sourceId != null && candidateId != null && sourceId != candidateId
            val title = similarity(trackTitle(source.title), trackTitle(candidate.title))
            val left = source.artists.map(::normalize).filter(String::isNotBlank).toSet()
            val right = migrationArtistCredits(candidate.artist).map(::normalize)
                .filter(String::isNotBlank).toSet()
            val artist = if (left.isEmpty() || right.isEmpty()) null else
                left.intersect(right).size.toDouble() / minOf(left.size, right.size)
            val album = source.album?.let(::albumTitle)?.takeIf(String::isNotBlank)?.let { initial ->
                albumTitle(candidate.album).takeIf(String::isNotBlank)?.let { similarity(initial, it) }
            }
            val difference = source.durationMs?.takeIf { candidate.durationMs > 0 }?.let { abs(it - candidate.durationMs) }
            val relative = difference?.toDouble()?.div(maxOf(source.durationMs ?: 1, candidate.durationMs))
            val duration = difference?.let {
                when {
                    it <= 2_000 && relative!! <= .12 -> 1.0
                    it <= 5_000 && relative!! <= .20 -> .82
                    it <= 10_000 && relative!! <= .28 -> .45
                    else -> 0.0
                }
            }
            val sourceVersions = versions(source.title, source.album.orEmpty()).toMutableSet()
            if (source.explicit == true) sourceVersions += "explicit"
            val targetVersions = versions(candidate.title, candidate.album)
            val editionConflict = (sourceVersions - "explicit" - "clean") != (targetVersions - "explicit" - "clean") ||
                ("clean" in targetVersions && "explicit" in sourceVersions) ||
                ("explicit" in targetVersions && (source.explicit == false || "clean" in sourceVersions)) ||
                ("clean" in sourceVersions && "clean" !in targetVersions)
            val sourceYear = source.albumReleaseDate?.take(4)?.toIntOrNull()
            val year = sourceYear?.takeIf { candidate.year > 0 }?.let { if (it == candidate.year) 1.0 else .5 }
            val evidence = listOf(35 to title, 25 to artist, 20 to duration, 10 to album,
                5 to if (editionConflict) 0.0 else 1.0, 5 to year).filter { it.second != null }
            val rawScore = (evidence.sumOf { it.first * (it.second ?: 0.0) } / evidence.sumOf { it.first } * 100)
            val exactId = sourceId != null && sourceId == candidateId
            val reasons = buildList {
                if (exactId) add("Matching ISRC")
                if (conflictingId) add("Conflicting ISRC")
                if (editionConflict) add("Recording version differs")
                add(if (title >= .94) "Title matches" else "Title differs")
                if (artist == null) add("Credited artists unavailable")
                else if (artist == 0.0) add("No shared credited artist") else add("Shared credited artists")
                if (duration == null) add("Duration unavailable")
                else if (duration < .8) add("Duration differs") else add("Compatible duration")
                if (album != null && album >= .9) add("Album matches")
            }
            val sufficient = !editionConflict && !conflictingId && title >= .83 &&
                artist != 0.0 && (duration == null || duration >= .8) &&
                (source.explicit != true || "explicit" in targetVersions || exactId) &&
                (exactId || (title >= .94 && artist != null && artist >= .75 && (duration != null || (album ?: 0.0) >= .94)))
            val score = when {
                editionConflict || conflictingId -> minOf(rawScore, 79.0)
                exactId && sufficient -> 100.0
                !sufficient -> minOf(rawScore, 89.0)
                else -> rawScore
            }
            return MatchCandidate(LayaOnlineTrack.fromSong(candidate), score.roundToInt(), difference, reasons, score) to sufficient
        }

        private fun versions(title: String, album: String): Set<String> {
            val value = "${normalize(title)} ${normalize(album)}"
            return versionTokens.filter { (pattern, _) -> Regex("\\b(?:$pattern)\\b").containsMatchIn(value) }
                .values.toSet()
        }

        private fun trackTitle(value: String) = normalize(value.replace(
            Regex("\\s*[\\[(](?:from|feat\\.?|ft\\.?|featuring)\\s+.+?[\\])]", RegexOption.IGNORE_CASE), " "
        ))

        private fun albumTitle(value: String) = normalize(value).replace(soundtrack, "").trim().removePrefix("from ")

        internal fun normalize(value: String): String {
            val entities = mapOf("&amp;" to "&", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&nbsp;" to " ")
            val decoded = entities.entries.fold(value) { text, (entity, replacement) ->
                text.replace(entity, replacement, ignoreCase = true)
            }
            return Normalizer.normalize(decoded, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
        }

        private fun similarity(left: String, right: String): Double {
            if (left.isBlank() || right.isBlank()) return 0.0
            if (left == right) return 1.0
            val a = left.take(250)
            val b = right.take(250)
            val tokensA = a.split(' ').toSet()
            val tokensB = b.split(' ').toSet()
            val tokens = tokensA.intersect(tokensB).size.toDouble() / tokensA.union(tokensB).size
            var previous = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) {
                    next[j + 1] = minOf(next[j] + 1, previous[j + 1] + 1,
                        previous[j] + if (a[i] == b[j]) 0 else 1)
                }
                previous = next
            }
            val edit = 1.0 - previous.last().toDouble() / maxOf(a.length, b.length)
            return .4 * jaroWinkler(a, b) + .35 * edit + .25 * tokens
        }

        private fun jaroWinkler(left: String, right: String): Double {
            val range = (maxOf(left.length, right.length) / 2 - 1).coerceAtLeast(0)
            val matchedLeft = BooleanArray(left.length)
            val matchedRight = BooleanArray(right.length)
            for (i in left.indices) {
                val j = ((i - range).coerceAtLeast(0)..minOf(i + range, right.lastIndex))
                    .firstOrNull { !matchedRight[it] && left[i] == right[it] } ?: continue
                matchedLeft[i] = true
                matchedRight[j] = true
            }
            val a = left.filterIndexed { index, _ -> matchedLeft[index] }
            val b = right.filterIndexed { index, _ -> matchedRight[index] }
            if (a.isEmpty()) return 0.0
            val matches = a.length.toDouble()
            val transpositions = a.zip(b).count { (x, y) -> x != y } / 2.0
            val jaro = (matches / left.length + matches / right.length + (matches - transpositions) / matches) / 3
            val prefix = left.zip(right).take(4).takeWhile { (x, y) -> x == y }.size
            return if (jaro > .7) jaro + prefix * .1 * (1 - jaro) else jaro
        }
    }
}
