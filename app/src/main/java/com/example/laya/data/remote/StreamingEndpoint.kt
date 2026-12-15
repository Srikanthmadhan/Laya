package com.example.laya.data.remote

import okhttp3.HttpUrl
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException

internal enum class ConnectionIssue(val message: String, val retryable: Boolean = false) {
    DNS("Online music could not be reached.", true),
    TLS("A secure connection to online music could not be verified."),
    TIMEOUT("The streaming connection timed out.", true),
    CONNECTION("Check your internet connection and try again.", true),
    RESPONSE("Online music returned an unexpected response."),
    AUTHORIZATION("This track is unavailable for playback."),
    HTTP("Online music rejected the request.")
}

internal class StreamingConnectionException(
    val issue: ConnectionIssue,
    val status: Int? = null,
    val canRetry: Boolean = issue.retryable,
    val retryAfterMs: Long? = null
) : IOException(issue.message)

internal fun connectionIssue(error: IOException): ConnectionIssue = when (error) {
    is StreamingConnectionException -> error.issue
    is SSLException -> ConnectionIssue.TLS
    is UnknownHostException -> ConnectionIssue.DNS
    is InterruptedIOException -> ConnectionIssue.TIMEOUT
    else -> ConnectionIssue.CONNECTION
}

internal fun isRetryableHttpStatus(status: Int) = status == 408 || status == 429 || status in 500..599

private val allowedBitrates = listOf(320, 128, 64, 32, 16)

internal fun authorizationBitrates(requested: Int, pinned: Boolean): List<Int> =
    if (pinned) allowedBitrates.filter { it == requested }
    else allowedBitrates.filter { it <= requested }.take(3).ifEmpty { listOf(16) }

internal fun validMediaType(value: String): Boolean {
    val type = value.substringBefore(';').trim().lowercase()
    return type.startsWith("audio/") || type in setOf("application/octet-stream", "binary/octet-stream", "video/mp4")
}

private val streamRange = Regex("""bytes ([0-9]+)-([0-9]+)/([0-9]+|\*)""")

internal fun validStreamRange(status: Int, range: String, requestedStart: Long): Boolean {
    if (status == 200) return requestedStart == 0L
    if (status != 206) return false
    val (start, end, total) = streamRange.matchEntire(range)?.destructured ?: return false
    val last = end.toLongOrNull() ?: return false
    return start.toLongOrNull() == requestedStart && last >= requestedStart &&
        (total == "*" || (total.toLongOrNull()?.let { it > last } == true))
}

internal fun signedExpiryMs(url: HttpUrl): Long? {
    val token = Regex("""(?:^|[~;])exp=(\d+)(?=$|[~;])""")
    val direct = listOf("exp", "expires", "Expires").flatMap(url::queryParameterValues)
    val nested = listOf("hdnea", "hdnts").flatMap(url::queryParameterValues)
        .filterNotNull().flatMap { value -> token.findAll(value).map { it.groupValues[1] }.toList() }
    return (direct + nested).filterNotNull().filter { it.length == 10 }
        .mapNotNull(String::toLongOrNull).minOrNull()?.times(1000)
}

internal fun retryAfterMs(value: String?, now: Long): Long? {
    if (value == null) return null
    val seconds = value.toLongOrNull()
    if (seconds != null) return seconds.coerceIn(0, 3600) * 1000
    return runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        .getOrNull()?.minus(now)?.coerceIn(0, 3_600_000)
}

internal class StreamingCache<K, V>(
    private val capacity: Int,
    private val ttlMs: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private data class Entry<V>(val value: V, val validUntil: Long)
    private val entries = LinkedHashMap<K, Entry<V>>(16, 0.75f, true)

    @Synchronized
    fun get(key: K): V? {
        val entry = entries[key] ?: return null
        if (entry.validUntil > now()) return entry.value
        entries.remove(key)
        return null
    }

    @Synchronized
    fun put(key: K, value: V, maxAgeMs: Long? = null) {
        val age = minOf(ttlMs, maxAgeMs ?: ttlMs)
        if (age <= 0) return
        entries[key] = Entry(value, now() + age)
        if (entries.size > capacity) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun removeMatching(predicate: (K) -> Boolean) {
        entries.keys.removeAll(predicate)
    }
}
