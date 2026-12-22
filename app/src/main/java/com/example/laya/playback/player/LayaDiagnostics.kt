package com.example.laya.playback.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import com.example.laya.BuildConfig
import com.example.laya.data.remote.ConnectionIssue
import java.util.ArrayDeque
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object LayaDiagnostics {
    enum class Event {
        SERVICE_STARTED, SERVICE_STOPPED, NETWORK_CHANGED, BUFFERING, AUDIO_DECODER_READY,
        PLAYBACK_ERROR, RETRY_REQUESTED, LOAD_RETRY, SEARCH_CACHE_HIT, MEDIA_REFERENCE, AUTHORIZATION, REQUESTED_BITRATE, STREAM_CACHE_HIT, STREAM_REFRESH, SEARCH, STREAM_RESOLUTION, CDN_PROBE, MEDIA_OPEN,
        OFFLINE_SCAN, PLAYBACK_STARTED, STREAM_EXPIRY
    }

    private data class Entry(val elapsedMs: Long, val event: Event, val issue: ConnectionIssue?, val code: Int?)
    private val entries = ArrayDeque<Entry>(96)
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = Channel<String>(96, BufferOverflow.DROP_OLDEST)
    private var historyFile: AtomicFile? = null

    @Synchronized
    fun startPersistence(context: Context) {
        if (historyFile != null) return
        val file = AtomicFile(File(context.filesDir, "laya-playback-history.txt"))
        historyFile = file
        writer.launch {
            val history = ArrayDeque(readHistory(file))
            for (first in pending) {
                if (history.size >= 120) history.removeFirst()
                history.addLast(first)
                delay(400L)
                while (true) {
                    val next = pending.tryReceive().getOrNull() ?: break
                    if (history.size >= 120) history.removeFirst()
                    history.addLast(next)
                }
                try {
                    synchronized(file) {
                        val output = file.startWrite()
                        try {
                            output.write(history.joinToString("\n").toByteArray(Charsets.UTF_8))
                            file.finishWrite(output)
                        } catch (failure: IOException) {
                            file.failWrite(output)
                            throw failure
                        }
                    }
                } catch (failure: IOException) {
                    android.util.Log.w("LayaDiagnostics", "Could not persist diagnostics: ${failure.javaClass.simpleName}")
                }
            }
        }
    }

    private fun readHistory(file: AtomicFile): List<String> = try {
        synchronized(file) { file.openRead().bufferedReader().use { it.readLines().takeLast(120) } }
    } catch (_: IOException) {
        emptyList()
    }

    @Synchronized
    fun record(event: Event, issue: ConnectionIssue? = null, code: Int? = null, durationMs: Long? = null) {
        if (entries.size == 96) entries.removeFirst()
        entries.addLast(Entry(SystemClock.elapsedRealtime(), event, issue, code))
        pending.trySend(listOfNotNull(
            System.currentTimeMillis().toString(), event.name, issue?.name, code?.toString(),
            durationMs?.let { "${it}ms" }
        ).joinToString(" "))
        PlaybackTrace.logEvent(event.name, details = listOfNotNull(issue?.name, code?.toString()).joinToString(" "))
    }

    @Synchronized
    fun recentRedactedEvents(limit: Int = 8): List<String> {
        val now = SystemClock.elapsedRealtime()
        return entries.toList()
            .takeLast(limit.coerceAtLeast(1))
            .reversed()
            .map { entry ->
                val secAgo = ((now - entry.elapsedMs).coerceAtLeast(0L)) / 1000L
                listOfNotNull(
                    "-${secAgo}s",
                    entry.event.name,
                    entry.issue?.name,
                    entry.code?.toString()
                ).joinToString(" ")
            }
    }

    fun write(context: Context, destination: Uri) {
        val network = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = network.getNetworkCapabilities(network.activeNetwork)
        val transport = when {
            capabilities == null -> "none"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "other"
        }
        val snapshot = synchronized(this) { entries.toList() }
        val now = SystemClock.elapsedRealtime()
        val report = buildString {
            appendLine("Laya playback diagnostics")
            val version = com.example.laya.installedAppVersion(context)
            appendLine("App ${version.name} (${version.code}, ${BuildConfig.BUILD_TYPE})")
            appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
            appendLine("ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Network $transport")
            appendLine("Internet validated ${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true}")
            appendLine("Recent events (seconds before export)")
            snapshot.forEach { entry ->
                append("-${((now - entry.elapsedMs).coerceAtLeast(0)) / 1000}s ${entry.event}")
                entry.issue?.let { append(" $it") }
                entry.code?.let { append(" $it") }
                appendLine()
            }
            appendLine("Persistent recent history (UTC epoch milliseconds)")
            synchronized(this@LayaDiagnostics) { historyFile }?.let { file ->
                readHistory(file).forEach { appendLine(it) }
            }
        }
        checkNotNull(context.contentResolver.openOutputStream(destination, "wt")).use {
            it.write(report.toByteArray(Charsets.UTF_8))
        }
    }
}
