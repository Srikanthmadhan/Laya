package com.example.laya.data.remote

import com.example.laya.domain.model.Song
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Identifies a distinct catalogue artist by stable provider ID. */
data class LayaArtist(
    val id: String,
    val name: String,
    val artwork: String?,
    val subtitle: String? = null,
    val followerCount: Int? = null,
    val isVerified: Boolean = false
)

data class ArtistCredit(val name: String, val id: String? = null, val artwork: String? = null, val role: String? = null)

internal fun artistCreditName(name: String): String = java.text.Normalizer.normalize(name.trim(), java.text.Normalizer.Form.NFKC)
    .lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")

internal fun uniqueArtistMatch(name: String, candidates: List<LayaArtist>): LayaArtist? =
    candidates.filter { artistCreditName(it.name) == artistCreditName(name) }.distinctBy { it.id }.singleOrNull()

internal fun parsedArtistCredits(song: Song): List<ArtistCredit> =
    com.example.laya.domain.parser.ArtistCreditParser.parse(song.artist, song.title).map { ArtistCredit(it.name) }

enum class ArtistDiscographyKind(val label: String) {
    ALBUMS("Albums"),
    SINGLES("Singles"),
    EPS("EPs"),
    SOUNDTRACKS("Soundtracks"),
    COLLABORATIONS("Collaborations")
}

enum class ArtistSongSort(val label: String, val categoryParam: String) {
    POPULARITY("Popularity", "popularity"),
    TITLE("Title", "alphabetical"),
    RELEASE_DATE("Release date", "latest")
}

data class LayaArtistRelease(
    val album: LayaAlbum,
    val releaseYear: Int?,
    val kind: ArtistDiscographyKind
)

data class LayaCataloguePlaylist(
    val id: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val songCount: Int?,
    val songs: List<Song> = emptyList()
)

data class LayaArtistProfile(
    val artist: LayaArtist,
    val topSongs: List<Song>,
    val songs: List<Song>,
    val hasMoreSongs: Boolean,
    val nextSongPage: Int,
    val discography: List<LayaArtistRelease>,
    val cataloguePlaylists: List<LayaCataloguePlaylist>,
    val relatedArtists: List<LayaArtist>,
    val sort: ArtistSongSort = ArtistSongSort.POPULARITY
)

/**
 * Pure-Kotlin artist profile parser, paginator, classifier, and bounded expiring cache.
 * Preserves stable provider artist IDs so artists sharing a name never collide,
 * and omits missing metadata rather than fabricating catalogue entries.
 */
internal class OnlineArtistCatalogue(
    maxSize: Int = 64,
    ttlMs: Long = 600_000L,
    nowMs: () -> Long = System::currentTimeMillis
) {
    private val cache = StreamingCache<Pair<String, ArtistSongSort>, LayaArtistProfile>(maxSize, ttlMs, nowMs)

    fun cachedArtist(artistId: String): LayaArtist? =
        ArtistSongSort.entries.firstNotNullOfOrNull { sort -> cache.get(artistId to sort)?.artist }

    suspend fun getOrFetch(
        artistId: String,
        sort: ArtistSongSort = ArtistSongSort.POPULARITY,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        fetchDetails: suspend (artistId: String, page: Int, songCount: Int, albumCount: Int, sort: ArtistSongSort) -> JsonObject
    ): LayaArtistProfile {
        if (!isValidProviderId(artistId)) throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        cache.get(artistId to sort)?.let { return it }

        val data = fetchDetails(artistId, 0, pageSize, DEFAULT_ALBUM_COUNT, sort)
        val artist = parseArtistHeader(data, artistId)
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)

        val topSongs = parseSongs((data["topSongs"] as? JsonArray) ?: (data["songs"] as? JsonArray))
        val discography = parseDiscography(data, artist)
        val cataloguePlaylists = parsePlaylists(data)
        val relatedArtists = parseRelatedArtists(data, artist.id)

        val lastPageFlag = data.str("last_page")
        val hasMore = when {
            lastPageFlag != null -> lastPageFlag !in setOf("true", "1")
            else -> topSongs.size >= pageSize
        }

        val sortedAll = applyClientSortIfNeeded(topSongs, sort, topSongs.indices.associate { topSongs[it].stableSongKey to it })
        return LayaArtistProfile(
            artist = artist,
            topSongs = topSongs,
            songs = sortedAll,
            hasMoreSongs = hasMore,
            nextSongPage = 1,
            discography = discography,
            cataloguePlaylists = cataloguePlaylists,
            relatedArtists = relatedArtists,
            sort = sort
        ).also { cache.put(artistId to sort, it) }
    }

    suspend fun loadMoreSongs(
        current: LayaArtistProfile,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        fetchMoreSongs: suspend (artistId: String, page: Int, sort: ArtistSongSort) -> JsonObject
    ): LayaArtistProfile {
        if (!current.hasMoreSongs) return current
        val data = fetchMoreSongs(current.artist.id, current.nextSongPage, current.sort)
        val songsNode = (data["topSongs"] as? JsonObject)?.get("songs") as? JsonArray
            ?: (data["topSongs"] as? JsonArray)
            ?: (data["songs"] as? JsonArray)
            ?: (data["results"] as? JsonArray)
            ?: emptyList()
        val parsed = parseSongs(songsNode)
        val existing = current.songs.associateBy(Song::stableSongKey)
        val merged = (current.songs + parsed.filterNot { it.stableSongKey in existing }).distinctBy(Song::stableSongKey)
        val addedCount = merged.size - current.songs.size
        val lastPageFlag = (data["topSongs"] as? JsonObject)?.str("last_page") ?: data.str("last_page")
        val stillHasMore = addedCount > 0 && when {
            lastPageFlag != null -> lastPageFlag !in setOf("true", "1")
            else -> parsed.size >= pageSize
        }
        val updated = current.copy(
            songs = merged,
            hasMoreSongs = stillHasMore,
            nextSongPage = current.nextSongPage + 1
        )
        cache.put(current.artist.id to current.sort, updated)
        return updated
    }

    internal fun invalidate(artistId: String? = null) {
        if (artistId == null) cache.removeMatching { true }
        else cache.removeMatching { it.first == artistId }
    }

    private fun applyClientSortIfNeeded(
        songs: List<Song>,
        sort: ArtistSongSort,
        originalOrder: Map<String, Int>
    ): List<Song> = when (sort) {
        ArtistSongSort.POPULARITY -> songs.sortedBy { originalOrder[it.stableSongKey] ?: Int.MAX_VALUE }
        ArtistSongSort.TITLE -> songs.sortedBy { it.title.lowercase() }
        ArtistSongSort.RELEASE_DATE -> songs.sortedWith(
            compareByDescending<Song> { it.year }.thenBy { originalOrder[it.stableSongKey] ?: Int.MAX_VALUE }
        )
    }

    private fun parseArtistHeader(data: JsonObject, requestedId: String): LayaArtist? {
        val rawArtist = (data["artist"] as? JsonObject) ?: data
        val id = rawArtist.str("artistId") ?: rawArtist.str("id") ?: requestedId
        if (id != requestedId) return null
        val name = decodeHtml(rawArtist.str("name") ?: rawArtist.str("title")).trim()
            .takeIf(String::isNotBlank) ?: return null
        val artwork = safeHttpsUrl(decodeHtml(rawArtist.str("image")))?.replace("150x150", "500x500")
        val subtitle = decodeHtml(rawArtist.str("subtitle") ?: rawArtist.str("dominantType"))
            .trim().takeIf(String::isNotBlank)
        val followers = rawArtist.str("follower_count")?.toIntOrNull()?.takeIf { it >= 0 }
        val verified = rawArtist.str("isVerified") in setOf("true", "1")
        return LayaArtist(id, name, artwork, subtitle, followers, verified)
    }

    private fun parseSongs(entries: List<kotlinx.serialization.json.JsonElement>?): List<Song> =
        entries.orEmpty().mapNotNull { entry ->
            val raw = entry as? JsonObject ?: return@mapNotNull null
            if (raw.str("type")?.let { it != "song" } == true) return@mapNotNull null
            OnlineAlbumCatalogue.normalizeTrack(raw).toSong()
        }.distinctBy(Song::stableSongKey)

    private fun parseDiscography(data: JsonObject, artist: LayaArtist): List<LayaArtistRelease> {
        val out = linkedMapOf<String, LayaArtistRelease>()
        fun addEntries(array: JsonArray?, defaultCollaboration: Boolean) {
            for (el in array.orEmpty()) {
                val raw = el as? JsonObject ?: continue
                val id = raw.str("id")?.takeIf(::isValidProviderId) ?: continue
                val rawType = raw.str("type")
                if (rawType != null && rawType != "album" && rawType != "single" && rawType != "ep") continue
                val title = decodeHtml(raw.str("title")).takeIf(String::isNotBlank) ?: continue
                val more = raw["more_info"] as? JsonObject
                val trackCount = (more?.str("song_count") ?: raw.str("list_count"))?.toIntOrNull()?.takeIf { it > 0 }
                val year = extractReleaseYear(raw, more)
                val releaseType = (more?.str("release_type") ?: raw.str("album_type") ?: rawType).orEmpty().lowercase()
                val subtitle = decodeHtml(raw.str("subtitle") ?: more?.str("music")).trim()
                val primaryArtistIds = extractArtistIds(more)
                val isCollab = defaultCollaboration ||
                    (primaryArtistIds.isNotEmpty() && artist.id !in primaryArtistIds &&
                        !subtitle.contains(artist.name, ignoreCase = true))
                val kind = classifyRelease(
                    releaseType = releaseType,
                    rawType = rawType.orEmpty().lowercase(),
                    title = title,
                    subtitle = subtitle,
                    trackCount = trackCount,
                    isSingle = (more?.str("is_single") ?: raw.str("is_single")) in setOf("true", "1"),
                    isCollaboration = isCollab
                )
                val album = LayaAlbum(
                    id = id,
                    title = title,
                    artist = subtitle.ifBlank { artist.name },
                    artwork = safeHttpsUrl(decodeHtml(raw.str("image")))?.replace("150x150", "500x500"),
                    trackCount = trackCount
                )
                out.putIfAbsent(id, LayaArtistRelease(album, year, kind))
            }
        }

        addEntries(data["topAlbums"] as? JsonArray, defaultCollaboration = false)
        addEntries(data["latest_release"] as? JsonArray, defaultCollaboration = false)
        addEntries(data["singles"] as? JsonArray, defaultCollaboration = false)
        addEntries(data["dedicated_artist_album"] as? JsonArray, defaultCollaboration = false)
        addEntries(data["featured_artist_album"] as? JsonArray, defaultCollaboration = true)
        addEntries(data["collaborations"] as? JsonArray, defaultCollaboration = true)
        return out.values.toList()
    }

    private fun parsePlaylists(data: JsonObject): List<LayaCataloguePlaylist> {
        val out = linkedMapOf<String, LayaCataloguePlaylist>()
        for (field in listOf("dedicated_artist_playlist", "featured_artist_playlist", "topPlaylists")) {
            val array = data[field] as? JsonArray ?: continue
            for (el in array) {
                val raw = el as? JsonObject ?: continue
                val id = (raw.str("id") ?: raw.str("listid"))?.takeIf(::isValidProviderId) ?: continue
                val title = decodeHtml(raw.str("title") ?: raw.str("listname")).takeIf(String::isNotBlank) ?: continue
                val more = raw["more_info"] as? JsonObject
                val subtitle = decodeHtml(raw.str("subtitle") ?: more?.str("firstname")).trim()
                val artwork = safeHttpsUrl(decodeHtml(raw.str("image")))?.replace("150x150", "500x500")
                val count = (more?.str("song_count") ?: raw.str("list_count"))?.toIntOrNull()?.takeIf { it >= 0 }
                out.putIfAbsent(id, LayaCataloguePlaylist(id, title, subtitle, artwork, count))
            }
        }
        return out.values.toList()
    }

    private fun parseRelatedArtists(data: JsonObject, selfId: String): List<LayaArtist> {
        val array = (data["similarArtists"] as? JsonArray) ?: (data["related_artists"] as? JsonArray) ?: return emptyList()
        return array.mapNotNull { el ->
            val raw = el as? JsonObject ?: return@mapNotNull null
            normalizeArtistSummary(raw)?.takeIf { it.id != selfId }
        }.distinctBy(LayaArtist::id)
    }

    private fun extractArtistIds(more: JsonObject?): Set<String> {
        val artistMap = more?.get("artistMap") as? JsonObject ?: return emptySet()
        val primary = artistMap["primary_artists"] as? JsonArray ?: return emptySet()
        return primary.mapNotNull { (it as? JsonObject)?.str("id") }.toSet()
    }

    private fun extractReleaseYear(raw: JsonObject, more: JsonObject?): Int? {
        val explicit = (raw.str("year") ?: more?.str("year"))?.toIntOrNull()?.takeIf { it in 1900..2100 }
        if (explicit != null) return explicit
        val dateText = more?.str("release_date") ?: raw.str("release_date") ?: return null
        return YEAR_REGEX.find(dateText)?.value?.toIntOrNull()?.takeIf { it in 1900..2100 }
    }

    private fun classifyRelease(
        releaseType: String,
        rawType: String,
        title: String,
        subtitle: String,
        trackCount: Int?,
        isSingle: Boolean,
        isCollaboration: Boolean
    ): ArtistDiscographyKind = when {
        isCollaboration -> ArtistDiscographyKind.COLLABORATIONS
        "soundtrack" in releaseType || "ost" in releaseType ||
            subtitle.contains("Original Motion Picture", ignoreCase = true) ||
            title.contains("Original Soundtrack", ignoreCase = true) -> ArtistDiscographyKind.SOUNDTRACKS
        isSingle || "single" in releaseType || rawType == "single" || trackCount == 1 -> ArtistDiscographyKind.SINGLES
        releaseType == "ep" || rawType == "ep" || (trackCount != null && trackCount in 2..6) -> ArtistDiscographyKind.EPS
        else -> ArtistDiscographyKind.ALBUMS
    }

    internal companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val DEFAULT_ALBUM_COUNT = 50
        private val YEAR_REGEX = Regex("\\b(19|20)\\d{2}\\b")

        fun isValidProviderId(id: String): Boolean = id.matches(Regex("[0-9]+"))

        fun normalizeArtistSummary(raw: JsonObject): LayaArtist? {
            val id = (raw.str("id") ?: raw.str("artistId"))?.takeIf(::isValidProviderId) ?: return null
            val name = decodeHtml(raw.str("name") ?: raw.str("title")).trim().takeIf(String::isNotBlank) ?: return null
            val artwork = safeHttpsUrl(decodeHtml(raw.str("image")))?.replace("150x150", "500x500")
            val subtitle = decodeHtml(raw.str("subtitle") ?: raw.str("role")).trim().takeIf(String::isNotBlank)
            val followers = raw.str("follower_count")?.toIntOrNull()?.takeIf { it >= 0 }
            val verified = raw.str("isVerified") in setOf("true", "1")
            return LayaArtist(id, name, artwork, subtitle, followers, verified)
        }

        fun normalizeCataloguePlaylistDetails(
            id: String,
            data: JsonObject
        ): LayaCataloguePlaylist? {
            if (!isValidProviderId(id)) return null
            val title = decodeHtml(data.str("title") ?: data.str("listname")).trim().takeIf(String::isNotBlank) ?: return null
            val more = data["more_info"] as? JsonObject
            val subtitle = decodeHtml(data.str("subtitle") ?: more?.str("firstname")).trim()
            val artwork = safeHttpsUrl(decodeHtml(data.str("image")))?.replace("150x150", "500x500")
            val list = (data["list"] as? JsonArray) ?: (data["songs"] as? JsonArray) ?: emptyList()
            val songs = list.mapNotNull { entry ->
                val raw = entry as? JsonObject ?: return@mapNotNull null
                if (raw.str("type")?.let { it != "song" } == true) return@mapNotNull null
                OnlineAlbumCatalogue.normalizeTrack(raw).toSong()
            }.distinctBy(Song::stableSongKey)
            val count = (more?.str("song_count") ?: data.str("list_count"))?.toIntOrNull()?.takeIf { it >= 0 } ?: songs.size
            return LayaCataloguePlaylist(id, title, subtitle, artwork, count, songs)
        }

        fun extractArtistCredits(raw: JsonObject): List<ArtistCredit> {
            val map = (raw["more_info"] as? JsonObject)?.get("artistMap") as? JsonObject ?: return emptyList()
            val credits = linkedMapOf<String, ArtistCredit>()
            for (group in listOf("primary_artists", "featured_artists", "artists")) {
                for (entry in (map[group] as? JsonArray).orEmpty()) {
                    val obj = entry as? JsonObject ?: continue
                    val name = decodeHtml(obj.str("name")).trim().takeIf(String::isNotBlank) ?: continue
                    val id = obj.str("id")?.takeIf(::isValidProviderId)
                    val key = id ?: "name:${artistCreditName(name)}"
                    val role = decodeHtml(obj.str("role")).trim().takeIf(String::isNotBlank)
                        ?: when (group) { "primary_artists" -> "Primary artist"; "featured_artists" -> "Featured artist"; else -> null }
                    val artwork = safeHttpsUrl(decodeHtml(obj.str("image")))
                    val prior = credits[key]
                    credits[key] = ArtistCredit(name, id, prior?.artwork ?: artwork, prior?.role ?: role)
                }
            }
            val identifiedNames = credits.values.filter { it.id != null }.map { artistCreditName(it.name) }.toSet()
            return credits.values.filter { it.id != null || artistCreditName(it.name) !in identifiedNames }
        }

        fun extractPrimaryArtistRef(raw: JsonObject): Pair<String, String>? {
            val more = raw["more_info"] as? JsonObject
            val artistMap = more?.get("artistMap") as? JsonObject ?: return null
            val arrays = listOfNotNull(
                artistMap["primary_artists"] as? JsonArray,
                artistMap["artists"] as? JsonArray
            )
            for (array in arrays) {
                for (el in array) {
                    val obj = el as? JsonObject ?: continue
                    val id = obj.str("id")?.takeIf(::isValidProviderId) ?: continue
                    val name = decodeHtml(obj.str("name")).trim().takeIf(String::isNotBlank) ?: continue
                    return id to name
                }
            }
            return null
        }

        private fun JsonObject.str(key: String): String? =
            (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

        private fun safeHttpsUrl(value: String): String? = value
            .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            .toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?.toString()

        private fun decodeHtml(value: String?): String = value.orEmpty()
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
