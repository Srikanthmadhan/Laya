package com.example.laya.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.text.Html
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.LayaDiagnostics
import com.example.laya.playback.player.LayaDiagnostics.Event
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Serializable
internal data class LayaOnlineTrack(
    val id: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val image: String? = null,
    val duration: JsonElement? = null,
    val source: String? = null,
    val available: Boolean = true,
    val traits: JsonObject? = null,
    val catalogueAlbumId: String? = null,
    val catalogueArtistId: String? = null,
    val downloadAllowed: Boolean = true
) {
    fun toSong(): Song? {
        val trackId = id?.takeIf { it.isNotBlank() } ?: return null
        if (source != null && source != "jiosaavn") return null
        val metadata = traits?.trackTraits()
        return Song(
            title = title?.takeIf(String::isNotBlank) ?: "Unknown track",
            artist = artist.orEmpty(),
            album = album.orEmpty(),
            durationMs = (duration as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
                ?.let { (it * 1000).toLong() } ?: 0,
            contentUri = "$SCHEME://jiosaavn/${java.net.URLEncoder.encode(trackId, "UTF-8").replace("+", "%20")}",
            artworkUri = image?.takeIf { it.startsWith("https://") },
            isOnline = true,
            storedKey = "$KEY_PREFIX$trackId",
            year = metadata?.year ?: 0,
            genre = metadata?.genre ?: "Unknown",
            isAvailable = available,
            recordingId = metadata?.recordingId,
            catalogueLanguage = metadata?.language,
            catalogueAlbumId = catalogueAlbumId,
            catalogueArtistId = catalogueArtistId,
            downloadAllowed = available && downloadAllowed
        )
    }

    companion object {
        const val SCHEME = "laya-online"
        const val KEY_PREFIX = "jiosaavn:"

        fun fromSong(song: Song) = LayaOnlineTrack(
            id = song.stableSongKey.removePrefix(KEY_PREFIX),
            title = song.title,
            artist = song.artist,
            album = song.album,
            image = song.artworkUri,
            duration = JsonPrimitive((song.durationMs / 1000.0).toString()),
            source = "jiosaavn",
            available = song.isAvailable,
            catalogueAlbumId = song.catalogueAlbumId,
            catalogueArtistId = song.catalogueArtistId,
            downloadAllowed = song.downloadAllowed,
            traits = JsonObject(buildMap {
                song.recordingId?.let { put("isrc", JsonPrimitive(it)) }
                song.catalogueLanguage?.let { put("language", JsonPrimitive(it)) }
                song.year.takeIf { it > 0 }?.let { put("year", JsonPrimitive(it)) }
                song.genre.takeUnless { it == "Unknown" }?.let { put("genre", JsonPrimitive(it)) }
            })
        )
    }
}

internal data class OnlineTrackTraits(
    val composer: String? = null,
    val language: String? = null,
    val genre: String? = null,
    val mood: String? = null,
    val year: Int? = null,
    val subgenre: String? = null,
    val tempo: Double? = null,
    val energy: Double? = null,
    val recordingId: String? = null
)

private fun JsonObject.trackTraits(): OnlineTrackTraits {
    val more = this["more_info"] as? JsonObject
    fun field(name: String): String? =
        ((this[name] ?: more?.get(name)) as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeUnless { it.isEmpty() || it.equals("unknown", true) }
    return OnlineTrackTraits(
        composer = field("composer") ?: field("music"),
        language = field("language"),
        genre = field("genre"),
        mood = field("mood"),
        year = field("year")?.toIntOrNull()?.takeIf { it in 1900..2100 },
        subgenre = field("subgenre"),
        tempo = field("tempo")?.toDoubleOrNull()?.takeIf { it in 25.0..300.0 },
        energy = field("energy")?.toDoubleOrNull()?.takeIf { it in 0.0..1.0 },
        recordingId = field("isrc")
    )
}

data class LayaAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val artwork: String?,
    val trackCount: Int?
)

data class LayaAlbumDetails(val album: LayaAlbum, val songs: List<Song>) {
    val complete: Boolean get() = album.trackCount?.let { songs.size == it } ?: songs.isNotEmpty()
}

data class LayaSearchPage(
    val songs: List<Song>,
    val hasMore: Boolean,
    val albums: List<LayaAlbum> = emptyList(),
    val albumSearchFailed: Boolean = false,
    val artists: List<LayaArtist> = emptyList()
)
internal class LayaStream(val signedUrl: String, val bitrate: Int)
internal class StreamUnavailable(
    val retryable: Boolean,
    val issue: ConnectionIssue? = null,
    val retryAfterMs: Long? = null
) : IOException("Unable to stream this track")

@Singleton
class LayaMusicRepository @Inject constructor(
    private val preferences: PreferenceManager,
    @ApplicationContext context: Context
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _confirmedBitrates = MutableStateFlow<Map<String, Int>>(emptyMap())
    internal val confirmedBitrates = _confirmedBitrates.asStateFlow()
    private val albumCatalogue = OnlineAlbumCatalogue()
    private val artistCatalogue = OnlineArtistCatalogue()
    private val albumSearches = StreamingCache<Pair<String, Int>, Pair<List<LayaAlbum>, Boolean>>(256, 600_000)
    private val artistSearches = StreamingCache<Pair<String, Int>, Pair<List<LayaArtist>, Boolean>>(256, 600_000)
    private val cataloguePlaylists = StreamingCache<String, LayaCataloguePlaylist>(64, 600_000)
    private val searches = StreamingCache<Pair<String, Int>, LayaSearchPage>(1000, 600_000)
    private val references = StreamingCache<String, String>(5000, 3_600_000)
    private val details = StreamingCache<String, JsonObject>(256, 600_000)
    private val traits = StreamingCache<String, OnlineTrackTraits>(5000, 3_600_000)
    private val streams = StreamingCache<Pair<String, Int>, LayaStream>(500, 300_000)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(80, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    suspend fun searchSongs(query: String, page: Int): Result<LayaSearchPage> = capture(Event.SEARCH) {
        val key = query.trim() to page
        searches.get(key)?.let {
            LayaDiagnostics.record(Event.SEARCH_CACHE_HIT)
            return@capture it
        }
        val response = upstream("search.getResults", mapOf("q" to key.first, "p" to page.toString(), "n" to "20"))
        val entries = (response as? JsonObject)?.get("results") as? JsonArray
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        LayaSearchPage(tracks(entries), entries.size == 20).also {
            searches.put(key, it)
            LayaDiagnostics.record(Event.SEARCH, code = 200)
        }
    }

    /** Screen search combines the provider's dedicated song, album, and artist catalogues. */
    suspend fun searchCatalogue(query: String, page: Int): Result<LayaSearchPage> = coroutineScope {
        val songRequest = async { searchSongs(query, page) }
        val albumRequest = async { searchAlbums(query, page) }
        val artistRequest = async { if (page == 1) searchArtists(query, 1) else Result.success(emptyList<LayaArtist>() to false) }
        val songs = songRequest.await()
        val albumResults = albumRequest.await()
        val artistResults = artistRequest.await()
        if (songs.isFailure && albumResults.isFailure && artistResults.isFailure) {
            return@coroutineScope Result.failure(songs.exceptionOrNull() ?: error("Search failed"))
        }
        val songPage = songs.getOrNull()
        val albumPage = albumResults.getOrNull()
        val artistPage = artistResults.getOrNull()
        Result.success(LayaSearchPage(
            songPage?.songs.orEmpty(),
            songPage?.hasMore == true || albumPage?.second == true,
            albumPage?.first.orEmpty(),
            albumResults.isFailure || songs.isFailure,
            artistPage?.first.orEmpty()
        ))
    }

    internal suspend fun searchArtists(query: String, page: Int): Result<Pair<List<LayaArtist>, Boolean>> = capture(Event.SEARCH) {
        val key = query.trim() to page
        artistSearches.get(key)?.let { return@capture it }
        val response = upstream("search.getArtistResults", mapOf("q" to key.first, "p" to page.toString(), "n" to "20"))
            as? JsonObject ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        val records = response["results"] as? JsonArray ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        val results = records.mapNotNull { (it as? JsonObject)?.let(OnlineArtistCatalogue::normalizeArtistSummary) }
        val total = response.text("total")?.toIntOrNull()
        (results to (records.size == 20 && (total == null || page * 20 < total))).also { artistSearches.put(key, it) }
    }

    internal fun cachedArtist(artistId: String): LayaArtist? = artistCatalogue.cachedArtist(artistId)

    internal suspend fun artistCredits(song: Song): List<ArtistCredit> {
        val fallback = parsedArtistCredits(song)
        if (!song.isOnline) return fallback
        val id = song.stableSongKey.takeIf { it.startsWith(LayaOnlineTrack.KEY_PREFIX) }
            ?.removePrefix(LayaOnlineTrack.KEY_PREFIX) ?: return fallback
        val credits = capture(Event.SEARCH) { OnlineArtistCatalogue.extractArtistCredits(detailSong(details(id), id)) }
            .getOrNull().orEmpty()
        return credits.ifEmpty {
            if (fallback.size == 1 && song.catalogueArtistId?.let(OnlineArtistCatalogue::isValidProviderId) == true) {
                fallback.map { it.copy(id = song.catalogueArtistId) }
            } else fallback
        }
    }

    internal suspend fun resolveArtistId(name: String, seedTrackKey: String?): String? {
        if (name.isBlank()) return null
        val trackId = seedTrackKey?.takeIf { it.startsWith(LayaOnlineTrack.KEY_PREFIX) }?.removePrefix(LayaOnlineTrack.KEY_PREFIX)
        val credits = trackId?.let { id ->
            capture(Event.SEARCH) { OnlineArtistCatalogue.extractArtistCredits(detailSong(details(id), id)) }.getOrNull()
        }.orEmpty()
        val ids = credits.filter { artistCreditName(it.name) == artistCreditName(name) }.mapNotNull { it.id }.distinct()
        if (ids.size == 1) return ids.single()
        if (ids.size > 1) return null
        val candidates = mutableListOf<LayaArtist>()
        for (page in 1..3) {
            val (hits, more) = searchArtists(name, page).getOrNull() ?: return null
            candidates += hits
            if (!more) return uniqueArtistMatch(name, candidates)?.id
            if (candidates.filter { artistCreditName(it.name) == artistCreditName(name) }.distinctBy { it.id }.size > 1) return null
        }
        return null
    }

    internal suspend fun artistProfile(
        artistId: String?,
        artistName: String? = null,
        seedTrackKey: String? = null,
        sort: ArtistSongSort = ArtistSongSort.POPULARITY
    ): Result<LayaArtistProfile> = capture(Event.SEARCH) {
        val resolvedId = artistId?.takeIf(OnlineArtistCatalogue::isValidProviderId)
            ?: resolveArtistId(artistName.orEmpty(), seedTrackKey)
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        artistCatalogue.getOrFetch(resolvedId, sort) { id, page, songCount, albumCount, order ->
            upstream(
                "artist.getArtistPageDetails",
                mapOf(
                    "artistId" to id,
                    "n_song" to songCount.toString(),
                    "n_album" to albumCount.toString(),
                    "page" to page.toString(),
                    "sort_order" to if (order == ArtistSongSort.TITLE) "asc" else "desc",
                    "category" to order.categoryParam
                )
            ) as? JsonObject ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        }
    }

    internal suspend fun loadMoreArtistSongs(current: LayaArtistProfile): Result<LayaArtistProfile> = capture(Event.SEARCH) {
        artistCatalogue.loadMoreSongs(current) { artistId, page, sort ->
            upstream(
                "artist.getArtistMoreSong",
                mapOf(
                    "artistId" to artistId,
                    "page" to page.toString(),
                    "sort_order" to if (sort == ArtistSongSort.TITLE) "asc" else "desc",
                    "category" to sort.categoryParam
                )
            ) as? JsonObject ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        }
    }

    internal suspend fun cataloguePlaylistDetails(playlistId: String): Result<LayaCataloguePlaylist> = capture(Event.SEARCH) {
        if (!OnlineArtistCatalogue.isValidProviderId(playlistId)) {
            throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        }
        cataloguePlaylists.get(playlistId)?.let { return@capture it }
        val response = upstream("playlist.getDetails", mapOf("listid" to playlistId)) as? JsonObject
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        OnlineArtistCatalogue.normalizeCataloguePlaylistDetails(playlistId, response)
            ?.also { cataloguePlaylists.put(playlistId, it) }
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
    }

    private suspend fun searchAlbums(query: String, page: Int): Result<Pair<List<LayaAlbum>, Boolean>> = capture(Event.SEARCH) {
        val key = query.trim() to page
        albumSearches.get(key)?.let { return@capture it }
        val response = upstream("search.getAlbumResults", mapOf("q" to key.first, "p" to page.toString(), "n" to "20"))
            as? JsonObject ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        val records = response["results"] as? JsonArray ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        val results = records.mapNotNull { (it as? JsonObject)?.let(::normalizeAlbum) }
        val total = response.text("total")?.toIntOrNull()
        (results to (records.size == 20 && (total == null || page * 20 < total))).also { albumSearches.put(key, it) }
    }

    suspend fun albumDetails(albumId: String?, seed: Song?, seedTrackKey: String? = null): Result<LayaAlbumDetails> = capture(Event.SEARCH) {
        val id = albumId?.takeIf(String::isNotBlank) ?: seed?.catalogueAlbumId
            ?: (seed?.takeIf { it.isOnline }?.stableSongKey ?: seedTrackKey)
                ?.takeIf { it.startsWith(LayaOnlineTrack.KEY_PREFIX) }?.removePrefix(LayaOnlineTrack.KEY_PREFIX)?.let { trackId ->
                detailSong(details(trackId), trackId).obj("more_info")?.text("album_id")
            } ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        albumCatalogue.getOrFetch(id) { page, pageSize ->
            val params = buildMap {
                put("albumid", id)
                if (page > 1) {
                    put("p", page.toString())
                    if (pageSize != null) put("n", pageSize.toString())
                }
            }
            upstream("content.getAlbumDetails", params) as? JsonObject
                ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        }
    }

    private fun normalizeAlbum(raw: JsonObject): LayaAlbum? = OnlineAlbumCatalogue.normalizeAlbum(raw, ::html)

    internal suspend fun relatedSongs(song: Song): List<Song> {
        val id = song.stableSongKey.removePrefix(LayaOnlineTrack.KEY_PREFIX)
        val data = capture(Event.SEARCH) { details(id) }.getOrNull() ?: return emptyList()
        val modules = data.obj("modules") ?: return emptyList()
        return coroutineScope {
            val recommended = async { relatedPool(modules.obj("reco"), id, "reco.getreco", setOf("pid", "language")) }
            val sameArtist = async {
                relatedPool(modules.obj("songsBysameArtists"), id, "search.artistOtherTopSongs",
                    setOf("artist_ids", "song_id", "language"))
            }
            (recommended.await() + sameArtist.await()).distinctBy(Song::stableSongKey)
        }
    }

    private suspend fun relatedPool(module: JsonObject?, id: String, method: String, allowed: Set<String>): List<Song> {
        val params = module?.obj("source_params") ?: return emptyList()
        if (module.text("source") != method || (params.text("pid") ?: params.text("song_id")) != id) return emptyList()
        val query = allowed.mapNotNull { name -> params.text(name)?.let { name to it } }.toMap()
        val data = capture(Event.SEARCH) { upstream(method, query) }.getOrNull()
        val entries = when (data) {
            is JsonArray -> data
            is JsonObject -> sequenceOf("songs", "list", "results").mapNotNull { data[it] as? JsonArray }.firstOrNull()
            else -> null
        }
        return tracks(entries.orEmpty().take(30))
    }

    internal fun knownTraits(song: Song): OnlineTrackTraits =
        traits.get(song.stableSongKey.removePrefix(LayaOnlineTrack.KEY_PREFIX))
            ?: OnlineTrackTraits(language = song.catalogueLanguage, genre = song.genre.takeUnless { it == "Unknown" },
                year = song.year.takeIf { it > 0 }, recordingId = song.recordingId)

    internal suspend fun trackTraits(song: Song): OnlineTrackTraits {
        val id = song.stableSongKey.removePrefix(LayaOnlineTrack.KEY_PREFIX)
        return traits.get(id) ?: capture(Event.SEARCH) {
            normalize(detailSong(details(id), id)).traits?.trackTraits()
        }.getOrNull() ?: knownTraits(song)
    }

    internal fun hasStreamingNetwork(): Boolean =
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    internal fun requestedBitrate(prefs: AppPreferences): Int {
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return if (network?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) {
            prefs.mobileStreamingQuality.kbps ?: 128
        } else prefs.wifiStreamingQuality.kbps ?: 320
    }

    internal fun resolveDownloadBitrate(prefs: AppPreferences): Int = requestedBitrate(prefs)

    internal suspend fun resolveDownloadStream(id: String, bitrateKbps: Int, refresh: Boolean): LayaStream =
        withTimeoutOrNull(45_000) {
            resolve(id, bitrateKbps, 0L, refresh, pinned = false)
        } ?: throw StreamingConnectionException(ConnectionIssue.TIMEOUT)

    internal fun resolveStream(id: String, position: Long, refresh: Boolean, pinned: Int?): LayaStream {
        return try {
            runBlocking {
                withTimeoutOrNull(85_000) {
                    val requested = pinned ?: requestedBitrate(preferences.preferencesFlow.first())
                    resolve(id, requested, position, refresh, pinned != null)
                } ?: throw StreamingConnectionException(ConnectionIssue.TIMEOUT)
            }.also { stream ->
                _confirmedBitrates.update { previous ->
                    (previous - id + (id to stream.bitrate)).entries.toList().takeLast(40).associate { it.toPair() }
                }
                LayaDiagnostics.record(Event.STREAM_RESOLUTION, code = stream.bitrate)
            }
        } catch (error: IOException) {
            val failure = typed(error)
            LayaDiagnostics.record(Event.STREAM_RESOLUTION, failure.issue, failure.status)
            throw StreamUnavailable(failure.canRetry, failure.issue, failure.retryAfterMs)
        }
    }

    internal suspend fun prewarmStream(trackKey: String) {
        if (!trackKey.startsWith(LayaOnlineTrack.KEY_PREFIX)) return
        val id = trackKey.removePrefix(LayaOnlineTrack.KEY_PREFIX)
        if (references.get(id) == null) capture(Event.MEDIA_REFERENCE) { detailSong(details(id), id) }
    }

    internal fun invalidateStream(id: String) {
        streams.removeMatching { key -> key.first == id }
        LayaDiagnostics.record(Event.STREAM_REFRESH)
    }

    private suspend fun resolve(id: String, requested: Int, position: Long, refresh: Boolean, pinned: Boolean): LayaStream {
        val key = id to requested
        if (refresh) invalidateStream(id)
        val cached = streams.get(key)
        if (cached != null && (!pinned || cached.bitrate == requested)) {
            LayaDiagnostics.record(Event.STREAM_CACHE_HIT)
            return cached
        }
        val reference = references.get(id) ?: run {
            val song = detailSong(details(id), id)
            if (!playable(song)) throw StreamingConnectionException(ConnectionIssue.AUTHORIZATION)
            mediaRef(song)?.also { references.put(id, it) }
        } ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        LayaDiagnostics.record(Event.MEDIA_REFERENCE)
        LayaDiagnostics.record(Event.REQUESTED_BITRATE, code = requested)

        for (bitrate in authorizationBitrates(requested, pinned)) {
            val form = FormBody.Builder().add("__call", "song.generateAuthToken")
                .add("_format", "json").add("bitrate", bitrate.toString()).add("url", reference).build()
            val result = requestJson(providerRequest(PROVIDER).header("Origin", ORIGIN).post(form).build(), Event.AUTHORIZATION)
            val token = (result as? JsonObject)?.text("auth_url") ?: continue
            val url = secureUrl(token) ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
            val expiry = signedExpiryMs(url)
            val remaining = expiry?.minus(System.currentTimeMillis())
            if (remaining != null && remaining <= 0L) throw StreamingConnectionException(ConnectionIssue.AUTHORIZATION)
            probe(url, position)
            return LayaStream(url.toString(), bitrate).also {
                streams.put(key, it, remaining?.minus(5_000))
            }
        }
        throw StreamingConnectionException(ConnectionIssue.AUTHORIZATION)
    }

    private suspend fun probe(url: HttpUrl, position: Long) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .header("Referer", REFERER)
            .header("Range", "bytes=$position-${position + 1023}").header("Accept-Encoding", "identity").build()
        exchange(request) { response ->
            checkStatus(response, Event.CDN_PROBE)
            val mime = response.header("Content-Type").orEmpty()
            if (!validMediaType(mime) || !validStreamRange(response.code, response.header("Content-Range").orEmpty(), position)) {
                throw StreamingConnectionException(ConnectionIssue.RESPONSE, response.code)
            }
            val prefix = response.body?.byteStream()?.let { input -> ByteArray(32).let { bytes -> input.read(bytes).takeIf { it > 0 }?.let { bytes.decodeToString(endIndex = it) } } }?.trimStart()?.lowercase().orEmpty()
            if (prefix.isEmpty() || prefix.startsWith("<html") || prefix.startsWith("<!doctype") || prefix.startsWith("<?xml")) {
                throw StreamingConnectionException(ConnectionIssue.RESPONSE, response.code)
            }
            LayaDiagnostics.record(Event.CDN_PROBE, code = response.code)
        }
    }

    private suspend fun details(id: String): JsonObject {
        details.get(id)?.let { return it }
        val data = upstream("song.getDetails", mapOf("pids" to id)) as? JsonObject
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        details.put(id, data)
        return data
    }

    private fun detailSong(data: JsonObject, id: String): JsonObject {
        data.obj(id)?.takeIf { it.text("id") == null || it.text("id") == id }?.let {
            return JsonObject(it + ("id" to JsonPrimitive(id)))
        }
        return (data["songs"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().firstOrNull { it.text("id") == id }
            ?: data.takeIf { it.text("id") == id } ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
    }

    private fun tracks(entries: List<JsonElement>): List<Song> = entries.mapNotNull { entry ->
        val raw = entry as? JsonObject ?: return@mapNotNull null
        if (raw.text("type")?.let { it != "song" } == true) return@mapNotNull null
        normalize(raw).toSong()
    }

    private fun normalize(raw: JsonObject): LayaOnlineTrack {
        val id = raw.text("id")
        val more = raw.obj("more_info")
        val artistMap = more?.obj("artistMap")
        val primary = artistMap?.get("primary_artists") as? JsonArray
        val featured = artistMap?.get("featured_artists") as? JsonArray
        val singers = artistMap?.get("artists") as? JsonArray
        val artistNames = buildList {
            primary.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.text("name")?.let(::html)?.takeIf(String::isNotBlank) }
            featured.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.text("name")?.let(::html)?.takeIf(String::isNotBlank) }
            if (isEmpty()) {
                singers.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.text("name")?.let(::html)?.takeIf(String::isNotBlank) }
            }
        }.distinct()
        val artist = artistNames.joinToString(", ")
        val metadata = JsonObject(buildMap {
            for (field in listOf("language", "genre", "subgenre", "mood", "year", "energy", "isrc")) {
                (raw[field] ?: more?.get(field))?.let { put(field, it) }
            }
            more?.get("music")?.let { put("composer", it) }
            more?.get("bpm")?.let { put("tempo", it) }
        })
        if (id != null) {
            if (playable(raw)) mediaRef(raw)?.let { references.put(id, it) }
            traits.put(id, metadata.trackTraits())
        }
        val primaryArtistId = OnlineArtistCatalogue.extractPrimaryArtistRef(raw)?.first
        val isDownloadAllowed = playable(raw) &&
            raw.text("is_drm") !in setOf("true", "1") &&
            more?.text("is_drm") !in setOf("true", "1") &&
            raw.text("download_disabled") !in setOf("true", "1")
        return LayaOnlineTrack(id, html(raw.text("title") ?: raw.text("song")),
            artist.ifBlank { html(more?.text("singers") ?: raw.text("subtitle") ?: raw.text("primary_artists")) },
            html(more?.text("album")),
            secureUrl(html(raw.text("image")))?.toString()?.replace("150x150", "500x500"),
            more?.get("duration"), "jiosaavn", playable(raw), metadata, more?.text("album_id"), primaryArtistId, isDownloadAllowed)
    }

    private suspend fun upstream(method: String, parameters: Map<String, String>): JsonElement {
        val url = PROVIDER.newBuilder().addQueryParameter("__call", method).addQueryParameter("_format", "json")
            .addQueryParameter("_marker", "0").addQueryParameter("api_version", "4").addQueryParameter("ctx", "web6dot0")
        parameters.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return requestJson(providerRequest(url.build()).build(), Event.SEARCH)
    }

    private fun providerRequest(url: HttpUrl) = Request.Builder().url(url)
        .header("User-Agent", USER_AGENT).header("Accept", "application/json, text/plain, */*")
        .header("Accept-Language", "en-IN,en;q=0.9").header("Referer", REFERER)

    private suspend fun requestJson(request: Request, event: Event): JsonElement = exchange(request) { response ->
        checkStatus(response, event)
        val source = response.body?.source() ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        if (source.request(4_194_305)) throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        try {
            Json.parseToJsonElement(source.readUtf8())
        } catch (_: IllegalArgumentException) {
            throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        }
    }

    private fun checkStatus(response: Response, event: Event) {
        val code = response.code
        LayaDiagnostics.record(event, code = code)
        if (response.isSuccessful) return
        val issue = if (code in setOf(401, 403, 410)) ConnectionIssue.AUTHORIZATION else ConnectionIssue.HTTP
        val retry = retryAfterMs(response.header("Retry-After"), System.currentTimeMillis())
        throw StreamingConnectionException(issue, code, isRetryableHttpStatus(code), retry)
    }

    private suspend fun <T> exchange(request: Request, transform: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    continuation.resume(Result.failure<T>(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(transform) }
                    continuation.resume(result)
                }
            })
        }.getOrThrow()

    private suspend fun <T> capture(event: Event, action: suspend () -> T): Result<T> = try {
        Result.success(action())
    } catch (error: IOException) {
        val failure = typed(error)
        LayaDiagnostics.record(event, failure.issue, failure.status)
        Result.failure(failure)
    }

    private fun typed(error: IOException) =
        error as? StreamingConnectionException ?: StreamingConnectionException(connectionIssue(error))

    private fun JsonObject.obj(key: String) = get(key) as? JsonObject
    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    private fun mediaRef(song: JsonObject) = song.obj("more_info")?.text("encrypted_media_url") ?: song.text("encrypted_media_url")
    private fun playable(song: JsonObject) =
        song.text("is_playable") !in setOf("false", "0") &&
            song.text("disabled") !in setOf("true", "1")
    private fun html(value: String?) = value?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }.orEmpty()
    private fun secureUrl(value: String) = value.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        .toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }

    internal companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val ORIGIN = "https://www.jiosaavn.com"
        const val REFERER = "$ORIGIN/"
        private val PROVIDER = "$ORIGIN/api.php".toHttpUrl()
    }
}

/**
 * Pure-Kotlin album catalogue parser, paginator, and bounded expiring cache.
 * Preserves original disc/track order, collaborating artists, unavailable track entries,
 * and deduplicates strictly by stable catalogue identity.
 */
internal class OnlineAlbumCatalogue(
    maxSize: Int = 128,
    ttlMs: Long = 600_000L,
    nowMs: () -> Long = System::currentTimeMillis
) {
    private val cache = StreamingCache<String, LayaAlbumDetails>(maxSize, ttlMs, nowMs)

    suspend fun getOrFetch(
        id: String,
        fetchPage: suspend (page: Int, pageSize: Int?) -> JsonObject
    ): LayaAlbumDetails {
        if (!id.matches(Regex("[0-9]+"))) throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        cache.get(id)?.let { return it }

        val firstData = fetchPage(1, null)
        val album = normalizeAlbum(firstData, ::decodeHtml)?.takeIf { it.id == id }
            ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)

        val collected = linkedMapOf<String, IndexedTrack>()
        var hasExplicitOrder = false
        var globalOrder = 0

        fun ingestPage(data: JsonObject): Int {
            val list = (data["list"] as? JsonArray)
                ?: (data["songs"] as? JsonArray)
                ?: (data["tracks"] as? JsonArray)
                ?: throw StreamingConnectionException(ConnectionIssue.RESPONSE)
            var added = 0
            for (entry in list) {
                val raw = entry as? JsonObject ?: continue
                if (raw.str("type")?.let { it != "song" } == true) continue
                val song = normalizeTrack(raw).toSong() ?: continue
                val key = song.stableSongKey
                if (collected.containsKey(key)) continue
                val more = raw["more_info"] as? JsonObject
                val discNo = (more?.str("disc_number") ?: raw.str("disc_number"))?.toIntOrNull()
                val trackNo = (more?.str("track_number") ?: raw.str("track_number"))?.toIntOrNull()
                if (discNo != null || trackNo != null) hasExplicitOrder = true
                collected[key] = IndexedTrack(
                    song = song.copy(
                        album = album.title,
                        catalogueAlbumId = id,
                        trackNumber = trackNo ?: (globalOrder + 1),
                        artworkUri = song.artworkUri ?: album.artwork
                    ),
                    discNumber = discNo,
                    trackNumber = trackNo,
                    sequence = globalOrder++
                )
                added++
            }
            return added
        }

        val firstPageAdded = ingestPage(firstData)
        val expectedCount = album.trackCount
        if (expectedCount != null && collected.size < expectedCount && firstPageAdded > 0) {
            val pageSize = firstPageAdded.coerceAtLeast(20)
            var page = 2
            while (collected.size < expectedCount && page <= 20) {
                val nextData = runCatching { fetchPage(page, pageSize) }.getOrNull() ?: break
                val added = ingestPage(nextData)
                if (added <= 0) break
                page++
            }
        }

        if (collected.isEmpty()) throw StreamingConnectionException(ConnectionIssue.RESPONSE)
        val ordered = if (hasExplicitOrder) {
            collected.values.sortedWith(
                compareBy<IndexedTrack>(
                    { it.discNumber ?: Int.MAX_VALUE },
                    { it.trackNumber ?: Int.MAX_VALUE },
                    { it.sequence }
                )
            ).map { it.song }
        } else {
            collected.values.map { it.song }
        }
        return LayaAlbumDetails(album, ordered).also { if (it.complete) cache.put(id, it) }
    }

    private data class IndexedTrack(
        val song: Song,
        val discNumber: Int?,
        val trackNumber: Int?,
        val sequence: Int
    )

    internal companion object {
        internal fun normalizeTrack(raw: JsonObject): LayaOnlineTrack {
            val id = raw.str("id")
            val more = raw["more_info"] as? JsonObject
            val artistMap = more?.get("artistMap") as? JsonObject
            val primary = artistMap?.get("primary_artists") as? JsonArray
            val featured = artistMap?.get("featured_artists") as? JsonArray
            val singers = artistMap?.get("artists") as? JsonArray
            val artistNames = buildList {
                primary.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.str("name")?.let(::decodeHtml)?.takeIf(String::isNotBlank) }
                featured.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.str("name")?.let(::decodeHtml)?.takeIf(String::isNotBlank) }
                if (isEmpty()) {
                    singers.orEmpty().mapNotNullTo(this) { (it as? JsonObject)?.str("name")?.let(::decodeHtml)?.takeIf(String::isNotBlank) }
                }
            }.distinct()
            val artist = artistNames.joinToString(", ")
            val metadata = JsonObject(buildMap {
                for (field in listOf("language", "genre", "subgenre", "mood", "year", "energy", "isrc")) {
                    (raw[field] ?: more?.get(field))?.let { put(field, it) }
                }
                more?.get("music")?.let { put("composer", it) }
                more?.get("bpm")?.let { put("tempo", it) }
            })
            val isPlayable = raw.str("is_playable") !in setOf("false", "0") &&
                raw.str("disabled") !in setOf("true", "1")
            val isDownloadAllowed = isPlayable &&
                raw.str("is_drm") !in setOf("true", "1") &&
                more?.str("is_drm") !in setOf("true", "1") &&
                raw.str("download_disabled") !in setOf("true", "1")
            val primaryArtistId = OnlineArtistCatalogue.extractPrimaryArtistRef(raw)?.first
            return LayaOnlineTrack(
                id = id,
                title = decodeHtml(raw.str("title") ?: raw.str("song")),
                artist = artist.ifBlank { decodeHtml(more?.str("singers") ?: raw.str("subtitle") ?: raw.str("primary_artists")) },
                album = decodeHtml(more?.str("album")),
                image = safeHttpsUrl(decodeHtml(raw.str("image")))?.replace("150x150", "500x500"),
                duration = more?.get("duration"),
                source = "jiosaavn",
                available = isPlayable,
                traits = metadata,
                catalogueAlbumId = more?.str("album_id"),
                catalogueArtistId = primaryArtistId,
                downloadAllowed = isDownloadAllowed
            )
        }

        fun normalizeAlbum(raw: JsonObject, unescape: (String?) -> String = ::decodeHtml): LayaAlbum? {
            val id = raw.str("id")?.takeIf { it.matches(Regex("[0-9]+")) } ?: return null
            if (raw.str("type")?.let { it != "album" } == true) return null
            val title = unescape(raw.str("title")).takeIf(String::isNotBlank) ?: return null
            return LayaAlbum(
                id = id,
                title = title,
                artist = unescape(raw.str("subtitle")),
                artwork = safeHttpsUrl(unescape(raw.str("image")))?.replace("150x150", "500x500"),
                trackCount = raw.str("list_count")?.toIntOrNull()?.takeIf { it > 0 }
            )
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
