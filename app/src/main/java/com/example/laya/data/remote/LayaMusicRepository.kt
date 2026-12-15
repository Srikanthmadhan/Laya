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
    val traits: JsonObject? = null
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
            contentUri = Uri.Builder().scheme(SCHEME).authority("jiosaavn").appendPath(trackId).toString(),
            artworkUri = image?.takeIf { it.startsWith("https://") },
            isOnline = true,
            storedKey = "$KEY_PREFIX$trackId",
            year = metadata?.year ?: 0,
            genre = metadata?.genre ?: "Unknown",
            isAvailable = available,
            recordingId = metadata?.recordingId,
            catalogueLanguage = metadata?.language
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

data class LayaSearchPage(val songs: List<Song>, val hasMore: Boolean)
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
        val primary = more?.obj("artistMap")?.get("primary_artists") as? JsonArray
        val artist = primary.orEmpty().mapNotNull { (it as? JsonObject)?.text("name") }.joinToString(", ") { html(it) }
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
        return LayaOnlineTrack(id, html(raw.text("title") ?: raw.text("song")),
            artist.ifBlank { html(raw.text("subtitle") ?: raw.text("primary_artists")) }, html(more?.text("album")),
            secureUrl(html(raw.text("image")))?.toString()?.replace("150x150", "500x500"),
            more?.get("duration"), "jiosaavn", playable(raw), metadata)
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
    private fun playable(song: JsonObject) = song.text("is_playable") !in setOf("false", "0")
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
