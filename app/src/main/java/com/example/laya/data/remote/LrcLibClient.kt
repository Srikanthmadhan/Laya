package com.example.laya.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.random.Random

@Serializable
data class LrcLibRecord(
    val id: Long = 0,
    val name: String? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
)

sealed interface LrcLibLookupResult {
    data class Match(val record: LrcLibRecord) : LrcLibLookupResult
    data class Candidates(val records: List<LrcLibRecord>) : LrcLibLookupResult
    data object NotFound : LrcLibLookupResult
    data class RateLimited(val retryAfterMs: Long) : LrcLibLookupResult
    data object Offline : LrcLibLookupResult
    data object Timeout : LrcLibLookupResult
    data object Malformed : LrcLibLookupResult
}

@Singleton
class LrcLibClient private constructor(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val nowMs: () -> Long,
    private val minSpacingMs: Long
) {
    @Inject
    constructor() : this(
        client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build(),
        baseUrl = DEFAULT_BASE_URL.toHttpUrl(),
        nowMs = System::currentTimeMillis,
        minSpacingMs = 250L
    )

    companion object {
        const val DEFAULT_BASE_URL = "https://lrclib.net"
        const val USER_AGENT = "Laya/1.2.1 (https://github.com/Srikanthmadhan/Laya)"

        fun forTesting(
            client: OkHttpClient,
            baseUrl: String,
            nowMs: () -> Long = System::currentTimeMillis,
            minSpacingMs: Long = 0L
        ) = LrcLibClient(client, baseUrl.toHttpUrl(), nowMs, minSpacingMs)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val throttleMutex = Mutex()
    private var lastRequestAtMs = 0L
    @Volatile private var backoffUntilMs = 0L

    suspend fun getExact(
        trackName: String,
        artistName: String,
        albumName: String?,
        durationSec: Int?,
        cachedOnly: Boolean = false
    ): LrcLibLookupResult {
        if (trackName.isBlank() || artistName.isBlank()) return LrcLibLookupResult.NotFound
        val url = baseUrl.newBuilder()
            .addPathSegments(if (cachedOnly) "api/get-cached" else "api/get")
            .addQueryParameter("track_name", trackName.trim())
            .addQueryParameter("artist_name", artistName.trim())
            .apply {
                if (!albumName.isNullOrBlank()) addQueryParameter("album_name", albumName.trim())
                if (durationSec != null && durationSec > 0) addQueryParameter("duration", durationSec.toString())
            }
            .build()
        return executeGet(url) { body ->
            val record = json.decodeFromString<LrcLibRecord>(body)
            LrcLibLookupResult.Match(record)
        }
    }

    suspend fun search(
        query: String? = null,
        trackName: String? = null,
        artistName: String? = null,
        albumName: String? = null
    ): LrcLibLookupResult {
        val url = baseUrl.newBuilder()
            .addPathSegments("api/search")
            .apply {
                if (!query.isNullOrBlank()) addQueryParameter("q", query.trim())
                if (!trackName.isNullOrBlank()) addQueryParameter("track_name", trackName.trim())
                if (!artistName.isNullOrBlank()) addQueryParameter("artist_name", artistName.trim())
                if (!albumName.isNullOrBlank()) addQueryParameter("album_name", albumName.trim())
            }
            .build()
        return executeGet(url) { body ->
            val records = json.decodeFromString<List<LrcLibRecord>>(body)
            LrcLibLookupResult.Candidates(records)
        }
    }

    suspend fun getById(id: Long): LrcLibLookupResult {
        if (id <= 0L) return LrcLibLookupResult.NotFound
        val url = baseUrl.newBuilder()
            .addPathSegments("api/get/$id")
            .build()
        return executeGet(url) { body ->
            LrcLibLookupResult.Match(json.decodeFromString<LrcLibRecord>(body))
        }
    }

    private suspend fun executeGet(
        url: HttpUrl,
        parse: (String) -> LrcLibLookupResult
    ): LrcLibLookupResult {
        val currentNow = nowMs()
        if (currentNow < backoffUntilMs) {
            return LrcLibLookupResult.RateLimited((backoffUntilMs - currentNow).coerceAtLeast(1_000L))
        }

        throttleMutex.withLock {
            val now = nowMs()
            val wait = (lastRequestAtMs + minSpacingMs) - now
            if (wait > 0L) delay(wait)
            lastRequestAtMs = nowMs()
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return try {
            val response = awaitCall(request)
            response.use { res ->
                when (res.code) {
                    200 -> {
                        val raw = res.body?.string().orEmpty()
                        if (raw.isBlank()) return LrcLibLookupResult.Malformed
                        runCatching { parse(raw) }.getOrElse { LrcLibLookupResult.Malformed }
                    }
                    404 -> LrcLibLookupResult.NotFound
                    429, 503 -> {
                        val retryMs = parseRetryAfterMs(res.header("Retry-After"), nowMs())
                        backoffUntilMs = nowMs() + retryMs
                        LrcLibLookupResult.RateLimited(retryMs)
                    }
                    else -> LrcLibLookupResult.Malformed
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SocketTimeoutException) {
            LrcLibLookupResult.Timeout
        } catch (_: IOException) {
            LrcLibLookupResult.Offline
        }
    }

    private suspend fun awaitCall(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWith(Result.failure(e))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isActive) {
                        continuation.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }

    internal fun parseRetryAfterMs(header: String?, now: Long): Long {
        val jitter = Random.nextLong(100L, 450L)
        if (header.isNullOrBlank()) return 30_000L + jitter
        val seconds = header.trim().toLongOrNull()
        if (seconds != null) return (seconds.coerceIn(1L, 300L) * 1_000L) + jitter
        val dateMs = runCatching {
            ZonedDateTime.parse(header.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now
        }.getOrNull()
        return ((dateMs ?: 30_000L).coerceIn(1_000L, 300_000L)) + jitter
    }
}
