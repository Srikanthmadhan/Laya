package com.example.laya.playlistmigration

import java.io.InputStream
import com.example.laya.domain.parser.ArtistCreditParser
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
internal data class ImportTrack(
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val sourceTrackUri: String? = null,
    val sourceArtistIds: List<String> = emptyList(),
    val sourceAlbumUri: String? = null,
    val sourceAlbumArtistIds: List<String> = emptyList(),
    val albumArtists: List<String> = emptyList(),
    val albumReleaseDate: String? = null,
    val sourceArtworkUrl: String? = null,
    val discNumber: Int? = null,
    val albumTrackNumber: Int? = null,
    val durationMs: Long? = null,
    val explicit: Boolean? = null,
    val sourcePopularity: Int? = null,
    val isrc: String? = null,
    val sourceAddedAt: String? = null,
    val searchable: Boolean = true,
    val playlistPosition: Int
) {
    fun identity(): String = normalizeIsrc(isrc) ?: sourceTrackUri ?: listOf(
        title, artists.joinToString(), album, durationMs, explicit, playlistPosition.takeUnless { searchable }
    ).joinToString("\u0000")
}

@Serializable
internal data class ImportPlaylist(val name: String, val tracks: List<ImportTrack>)

internal fun normalizeIsrc(value: String?): String? = value?.replace(Regex("[\\s-]"), "")
    ?.uppercase(Locale.ROOT)?.takeIf { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }

internal object PlaylistFiles {
    private const val maxBytes = 16 * 1024 * 1024
    private const val maxEntries = 64
    private const val maxTracks = 5_000
    private const val maxDuration = Long.MAX_VALUE / maxTracks

    fun read(name: String, input: InputStream): List<ImportPlaylist> {
        val files = if (name.endsWith(".zip", true)) readZip(input.readLimited(maxBytes + 1))
            else parse(name, input.readLimited(maxBytes + 1))
        require(files.isNotEmpty() && files.sumOf { it.tracks.size } <= maxTracks) {
            "Choose an archive with supported playlists and at most 5,000 tracks."
        }
        return files
    }

    private fun InputStream.readLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readZip(bytes: ByteArray): List<ImportPlaylist> {
        require(bytes.size in 22..maxBytes && (bytes.size - 22 downTo (bytes.size - 65_557).coerceAtLeast(0)).any { end ->
            bytes[end] == 0x50.toByte() && bytes[end + 1] == 0x4b.toByte() &&
                bytes[end + 2] == 0x05.toByte() && bytes[end + 3] == 0x06.toByte() &&
                (bytes[end + 20].toInt() and 255) + ((bytes[end + 21].toInt() and 255) shl 8) == bytes.size - end - 22
        }) { "Malformed or oversized ZIP archive." }
        val files = mutableListOf<ImportPlaylist>()
        var remaining = maxBytes
        var count = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.replace('\\', '/')
                require(++count <= maxEntries && !path.startsWith('/') && ':' !in path &&
                    path.split('/').none { it == ".." } && path.count { it == '/' } <= 4 &&
                    !path.endsWith(".zip", true)) { "Unsafe archive entry." }
                val bytes = zip.readLimited(remaining + 1)
                require(bytes.size <= remaining) { "Archive exceeds the expansion limit." }
                remaining -= bytes.size
                if (!entry.isDirectory && path.substringAfterLast('.').lowercase(Locale.ROOT) in
                    setOf("csv", "json", "txt") && !path.startsWith("__MACOSX/")) {
                    files += parse(path.substringAfterLast('/'), bytes)
                }
            }
        }
        return files
    }

    private fun parse(name: String, bytes: ByteArray): List<ImportPlaylist> {
        require(bytes.size <= maxBytes) { "Playlist file is too large." }
        val content = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes))
            .toString().removePrefix("\uFEFF")
        val base = name.substringBeforeLast('.').ifBlank { "Imported playlist" }
        return when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
            "csv" -> csv(base, content)
            "json" -> json(base, Json.parseToJsonElement(content))
            "txt" -> listOf(ImportPlaylist(base, content.lineSequence().map(String::trim)
                .filter(String::isNotEmpty).mapIndexed { index, line ->
                    val parts = line.split(" - ", limit = 2)
                    ImportTrack(parts.last(), parts.dropLast(1), playlistPosition = index)
                }.toList()))
            else -> error("Choose a CSV, JSON, TXT or ZIP file.")
        }
    }

    private fun csv(name: String, content: String): List<ImportPlaylist> {
        val rows = csvRows(content)
        val headers = rows.firstOrNull().orEmpty().map { it.trim().lowercase(Locale.ROOT) }
        require(headers.any { it in listOf("track name", "title", "track", "name") }) {
            "The CSV needs a Track Name or Title column."
        }
        val groups = linkedMapOf<String, MutableList<ImportTrack>>()
        rows.drop(1).filter { row -> row.any(String::isNotBlank) }.forEach { row ->
            fun field(vararg aliases: String) = aliases.firstNotNullOfOrNull { alias ->
                row.getOrNull(headers.indexOf(alias))?.trim()?.takeIf(String::isNotEmpty)
            }
            val title = requireNotNull(field("track name", "title", "track", "name")) { "A CSV row has no title." }
            val tracks = groups.getOrPut(field("playlist name", "playlist") ?: name) { mutableListOf() }
            val ids = parts(field("artist uri(s)", "artist ids"))
            val albumIds = parts(field("album artist uri(s)", "album artist ids"))
            tracks += ImportTrack(
                title = title, artists = artists(field("artist name(s)", "artists", "artist"), ids),
                album = field("album name", "album"), sourceTrackUri = field("track uri", "source track uri", "laya track id"),
                sourceArtistIds = ids, sourceAlbumUri = field("album uri"), sourceAlbumArtistIds = albumIds,
                albumArtists = artists(field("album artist name(s)", "album artists", "album artist"), albumIds),
                albumReleaseDate = release(field("album release date", "release date", "year")),
                sourceArtworkUrl = field("album image url", "artwork url"),
                discNumber = field("disc number")?.toIntOrNull()?.takeIf { it > 0 },
                albumTrackNumber = field("track number")?.toIntOrNull()?.takeIf { it > 0 },
                durationMs = field("track duration (ms)", "duration_ms", "duration ms")?.toLongOrNull()?.takeIf { it in 1..maxDuration }
                    ?: seconds(field("duration (s)", "duration seconds", "duration_s")),
                explicit = bool(field("explicit")), sourcePopularity = popularity(field("popularity")),
                isrc = normalizeIsrc(field("isrc")), sourceAddedAt = field("added at"),
                playlistPosition = tracks.size
            )
        }
        return groups.map { ImportPlaylist(it.key, it.value) }.ifEmpty { listOf(ImportPlaylist(name, emptyList())) }
    }

    private fun json(name: String, root: JsonElement): List<ImportPlaylist> {
        val obj = root as? JsonObject
        (obj?.get("playlists") as? JsonArray)?.let { return it.flatMap { entry -> json(name, entry) } }
        val trackContainer = obj?.get("tracks")
        val items = (root as? JsonArray) ?: (trackContainer as? JsonArray)
            ?: ((trackContainer as? JsonObject)?.get("items") as? JsonArray)
            ?: (obj?.get("items") as? JsonArray) ?: return emptyList()
        val tracks = items.mapIndexedNotNull { index, entry ->
            val wrapper = entry as? JsonObject ?: return@mapIndexedNotNull null
            val track = when {
                "track" in wrapper -> wrapper["track"] as? JsonObject
                "item" in wrapper -> wrapper["item"] as? JsonObject
                else -> wrapper
            } ?: return@mapIndexedNotNull ImportTrack("Unavailable source entry",
                sourceAddedAt = wrapper.string("added_at", "addedAt", "addedDate", "sourceAddedAt"),
                searchable = false, playlistPosition = index)
            val title = track.string("name", "title", "trackName") ?: return@mapIndexedNotNull null
            val album = track["album"] as? JsonObject
            val artistValues = track["artists"] as? JsonArray
            val albumArtistValues = album?.get("artists") as? JsonArray
            ImportTrack(
                title = title, artists = names(artistValues).ifEmpty { parts(track.string("artistName", "artist")) },
                album = album?.string("name") ?: track.string("albumName", "album"),
                sourceTrackUri = track.string("uri", "trackUri", "sourceTrackUri", "spotifyTrackUri", "layaTrackId"),
                sourceArtistIds = ids(artistValues), sourceAlbumUri = album?.string("uri", "id"),
                sourceAlbumArtistIds = ids(albumArtistValues), albumArtists = names(albumArtistValues),
                albumReleaseDate = release(album?.string("release_date") ?: track.string("albumReleaseDate")),
                sourceArtworkUrl = ((album?.get("images") as? JsonArray)?.firstOrNull() as? JsonObject)?.string("url"),
                discNumber = track.string("disc_number", "discNumber")?.toIntOrNull(),
                albumTrackNumber = track.string("track_number", "trackNumber")?.toIntOrNull(),
                durationMs = track.string("duration_ms", "durationMs")?.toLongOrNull()?.takeIf { it in 1..maxDuration },
                explicit = bool(track.string("explicit")), sourcePopularity = popularity(track.string("popularity")),
                isrc = normalizeIsrc((track["external_ids"] as? JsonObject)?.string("isrc") ?: track.string("isrc")),
                sourceAddedAt = wrapper.string("added_at", "addedAt", "addedDate", "sourceAddedAt"),
                searchable = track.string("type") != "episode",
                playlistPosition = index
            )
        }
        return listOf(ImportPlaylist(obj?.string("name", "playlistName") ?: name, tracks))
    }

    private fun JsonObject.string(vararg keys: String) = keys.firstNotNullOfOrNull {
        (get(it) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    }

    private fun names(values: JsonArray?) = values.orEmpty().mapNotNull {
        (it as? JsonObject)?.string("name") ?: (it as? JsonPrimitive)?.contentOrNull
    }

    private fun ids(values: JsonArray?) = values.orEmpty().mapNotNull { (it as? JsonObject)?.string("uri", "id") }

    private fun parts(value: String?) = value.orEmpty().split(',', ';').map(String::trim).filter(String::isNotEmpty)

    private fun artists(value: String?, ids: List<String>): List<String> = when {
        value.isNullOrBlank() -> emptyList()
        ids.size == 1 -> listOf(value)
        else -> migrationArtistCredits(value)
    }

    private fun seconds(value: String?) = value?.toDoubleOrNull()?.takeIf { it > 0 && it < maxDuration / 1000.0 }
        ?.let { (it * 1000).toLong() }

    private fun bool(value: String?) = when (value?.lowercase(Locale.ROOT)) {
        "true", "yes", "1" -> true
        "false", "no", "0" -> false
        else -> null
    }

    private fun popularity(value: String?) = value?.toIntOrNull()?.takeIf { it in 0..100 }

    private fun release(value: String?): String? {
        if (value == null) return null
        return runCatching {
            when (value.length) {
                4 -> Year.parse(value)
                7 -> YearMonth.parse(value)
                10 -> LocalDate.parse(value)
                else -> error("Invalid date precision.")
            }
            value
        }.getOrNull()
    }

    // RFC 4180 field quoting with LF accepted alongside CRLF.
    private fun csvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var closed = false
        var index = 0
        fun endField() {
            require(field.length <= 32_768) { "A CSV field is too long." }
            row += field.toString()
            field.clear()
            closed = false
        }
        fun endRow() {
            endField()
            rows += row.toList()
            row.clear()
            require(rows.size <= maxTracks + 1) { "The CSV exceeds 5,000 tracks." }
        }
        while (index < input.length) {
            val char = input[index++]
            if (quoted) {
                if (char != '"') field.append(char)
                else if (input.getOrNull(index) == '"') {
                    field.append(char)
                    index++
                } else {
                    quoted = false
                    closed = true
                }
                continue
            }
            when (char) {
                ',' -> endField()
                '\r', '\n' -> {
                    if (char == '\r' && input.getOrNull(index) == '\n') index++
                    endRow()
                }
                '"' -> {
                    require(field.isEmpty() && !closed) { "Malformed CSV quotation." }
                    quoted = true
                }
                else -> {
                    require(!closed) { "Unexpected characters after a quoted CSV field." }
                    field.append(char)
                }
            }
        }
        require(!quoted) { "Unclosed quoted CSV field." }
        if (row.isNotEmpty() || field.isNotEmpty() || closed) endRow()
        return rows
    }

    private val spotifyUrlRegex = Regex("(?:https?://open\\.spotify\\.com/playlist/|spotify:playlist:)([A-Za-z0-9]{10,40})")
    private val nextDataRegex = Regex("<script[^>]*id=\"__NEXT_DATA__\"[^>]*>(\\{.*?\\})</script>", RegexOption.DOT_MATCHES_ALL)

    fun extractSpotifyPlaylistId(input: String): String? =
        spotifyUrlRegex.find(input.trim())?.groupValues?.getOrNull(1)

    fun parseSpotifyEmbedHtml(html: String): List<ImportPlaylist> {
        val rawJson = nextDataRegex.find(html)?.groupValues?.getOrNull(1)
            ?: error("Spotify did not return public track data for that link. Export a CSV via Exportify and import the file instead.")
        val root = Json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("Spotify embed payload was unreadable. Try exporting a CSV via Exportify.")
        val entity = (((((root["props"] as? JsonObject)
            ?.get("pageProps") as? JsonObject)
            ?.get("state") as? JsonObject)
            ?.get("data") as? JsonObject)
            ?.get("entity") as? JsonObject)
            ?: error("This Spotify playlist is private or empty. Export a CSV via Exportify instead.")
        val playlistName = (entity["name"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf(String::isNotBlank) ?: (entity["title"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: "Spotify playlist"
        val rawTracks = entity["trackList"] as? JsonArray ?: emptyList()
        val tracks = rawTracks.mapIndexedNotNull { index, el ->
            val obj = el as? JsonObject ?: return@mapIndexedNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
                ?: return@mapIndexedNotNull null
            val subtitle = (obj["subtitle"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val duration = (obj["duration"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.takeIf { it > 0 }
            val uri = (obj["uri"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
            ImportTrack(
                title = title,
                artists = migrationArtistCredits(subtitle),
                durationMs = duration,
                sourceTrackUri = uri,
                playlistPosition = index
            )
        }
        require(tracks.isNotEmpty()) {
            "No tracks were listed in this Spotify playlist preview. Export a CSV via Exportify instead."
        }
        return listOf(ImportPlaylist(playlistName, tracks))
    }
}



private val creditSeparator = Regex("\\s*(?:[;,]|\\s[&/]\\s|\\s+(?:feat\\.?|ft\\.?|featuring|with)\\s+)\\s*",
    RegexOption.IGNORE_CASE)

internal fun migrationArtistCredits(credits: String): List<String> {
    if (credits.isBlank() || credits.equals("Unknown Artist", true)) return emptyList()
    var masked = credits
    val protected = mutableMapOf<String, String>()
    ArtistCreditParser.EXCEPTIONS.forEachIndexed { index, artist ->
        val match = Regex(Regex.escape(artist), RegexOption.IGNORE_CASE).find(masked) ?: return@forEachIndexed
        val key = "\u0001$index\u0001"
        protected[key] = match.value
        masked = masked.replaceRange(match.range, key)
    }
    return masked.split(creditSeparator).map(String::trim).filter(String::isNotEmpty)
        .map { protected[it] ?: it }.distinctBy(PlaylistMatchingEngine::normalize)
}
