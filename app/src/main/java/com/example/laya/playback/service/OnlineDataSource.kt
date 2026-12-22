package com.example.laya.playback.service

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.StreamUnavailable
import com.example.laya.data.remote.ConnectionIssue
import com.example.laya.data.remote.connectionIssue
import com.example.laya.data.remote.isRetryableHttpStatus
import com.example.laya.data.remote.validStreamRange
import com.example.laya.data.remote.validMediaType
import com.example.laya.playback.download.LayaDownloadManager
import com.example.laya.playback.player.LayaDiagnostics
import com.example.laya.playback.player.LayaDiagnostics.Event
import java.io.IOException

@OptIn(UnstableApi::class)
internal class OnlineDataSource(
    context: Context,
    repository: LayaMusicRepository,
    private val downloadManager: LayaDownloadManager? = null,
    private val onTransportOpened: (String, Int) -> Unit = { _, _ -> }
) : DataSource {
    private val local = DefaultDataSource.Factory(context).createDataSource()
    private val audio = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(20_000).setReadTimeoutMs(60_000)
        .setUserAgent(LayaMusicRepository.USER_AGENT)
        .setDefaultRequestProperties(mapOf("Referer" to LayaMusicRepository.REFERER, "Accept-Encoding" to "identity"))
        .setAllowCrossProtocolRedirects(false)
        .setContentTypePredicate(::validMediaType)
        .createDataSource()
    private val repository = repository
    private var active: DataSource = local
    private var stableUri: Uri? = null
    private var openedTrackId: String? = null
    private var openedBitrate: Int? = null

    override fun addTransferListener(listener: androidx.media3.datasource.TransferListener) {
        local.addTransferListener(listener)
        audio.addTransferListener(listener)
    }

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.uri.scheme != LayaOnlineTrack.SCHEME) {
            active = local
            return local.open(dataSpec)
        }
        val id = dataSpec.uri.lastPathSegment ?: throw StreamUnavailable(false)
        val localDownloaded = downloadManager?.localAudioFileForKey("${LayaOnlineTrack.KEY_PREFIX}$id")
        if (localDownloaded != null && localDownloaded.exists() && localDownloaded.length() > 0L) {
            active = local
            stableUri = dataSpec.uri
            openedTrackId = id
            openedBitrate = 0
            val length = local.open(dataSpec.withUri(Uri.fromFile(localDownloaded)))
            onTransportOpened("${LayaOnlineTrack.KEY_PREFIX}$id", 0)
            return length
        }
        active = audio
        stableUri = dataSpec.uri
        val pinnedBitrate = openedBitrate.takeIf { openedTrackId == id && dataSpec.position > 0 }
        var refreshed = false
        while (true) {
            val stream = repository.resolveStream(id, dataSpec.position, refreshed, pinnedBitrate)
            try {
                val length = audio.open(dataSpec.withUri(Uri.parse(stream.signedUrl)))
                val range = audio.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
                    ?.value?.firstOrNull().orEmpty()
                if (!validStreamRange(audio.responseCode, range, dataSpec.position)) {
                    throw StreamUnavailable(false, ConnectionIssue.RESPONSE)
                }
                openedTrackId = id
                openedBitrate = stream.bitrate
                onTransportOpened("${LayaOnlineTrack.KEY_PREFIX}$id", stream.bitrate)
                LayaDiagnostics.record(Event.MEDIA_OPEN, code = audio.responseCode)
                return length
            } catch (error: IOException) {
                try { audio.close() } catch (_: IOException) { }
                if (error is StreamUnavailable) throw error
                val status = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val expired = status in setOf(401, 403, 410)
                if (expired && !refreshed) {
                    refreshed = true
                    continue
                }
                if (expired) repository.invalidateStream(id)
                val issue = when (error) {
                    is HttpDataSource.InvalidContentTypeException -> ConnectionIssue.RESPONSE
                    is HttpDataSource.InvalidResponseCodeException ->
                        if (expired) ConnectionIssue.AUTHORIZATION else ConnectionIssue.HTTP
                    else -> connectionIssue((error.cause as? IOException) ?: error)
                }
                LayaDiagnostics.record(Event.MEDIA_OPEN, issue, status)
                val retry = (error as? HttpDataSource.InvalidResponseCodeException)?.headerFields
                    ?.entries?.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()
                throw StreamUnavailable(status?.let(::isRetryableHttpStatus) ?: issue.retryable, issue,
                    com.example.laya.data.remote.retryAfterMs(retry, System.currentTimeMillis()))
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        try { active.read(buffer, offset, length) } catch (error: IOException) {
            if (stableUri == null) throw error
            val issue = connectionIssue((error.cause as? IOException) ?: error)
            LayaDiagnostics.record(Event.MEDIA_OPEN, issue)
            throw StreamUnavailable(issue.retryable, issue)
        }

    override fun getUri(): Uri? = stableUri ?: active.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

    override fun close() {
        try { active.close() } finally { stableUri = null }
    }
}

@OptIn(UnstableApi::class)
internal class OnlineLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val failure = loadErrorInfo.exception as? StreamUnavailable ?: return super.getRetryDelayMsFor(loadErrorInfo)
        val baseline = streamRetryDelay(failure.retryable, loadErrorInfo.errorCount) ?: return C.TIME_UNSET
        val requested = failure.retryAfterMs ?: 0L
        if (requested > 30_000L) return C.TIME_UNSET
        val delay = maxOf(baseline, requested)
        LayaDiagnostics.record(Event.LOAD_RETRY, failure.issue, loadErrorInfo.errorCount)
        return delay
    }
}

internal fun streamRetryDelay(retryable: Boolean, attempt: Int): Long? =
    if (retryable && attempt in 1..2) 700L shl (attempt - 1) else null
