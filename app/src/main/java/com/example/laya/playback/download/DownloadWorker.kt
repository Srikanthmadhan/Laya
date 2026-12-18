package com.example.laya.playback.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.laya.R
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.StreamingConnectionException
import com.example.laya.data.repository.LyricsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class DownloadWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun downloadManager(): LayaDownloadManager
        fun musicRepository(): LayaMusicRepository
        fun lyricsRepository(): LyricsRepository
        fun preferences(): PreferenceManager
    }

    companion object {
        const val KEY_SONG_KEY = "song_key"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_URL = "url"
        const val KEY_ARTWORK = "artwork"
        const val KEY_PROGRESS = "progress"
        const val CHANNEL_ID = "laya_download_channel"
        const val NOTIFICATION_ID = 2001
    }

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songKey = inputData.getString(KEY_SONG_KEY) ?: return@withContext Result.failure()
        if (!songKey.startsWith(LayaOnlineTrack.KEY_PREFIX)) return@withContext Result.failure()

        val deps = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        val manager = deps.downloadManager()
        val musicRepo = deps.musicRepository()
        val lyricsRepo = deps.lyricsRepository()
        val prefs = deps.preferences().preferencesFlow.first()

        val existingRecord = manager.downloads.value[songKey]
        val title = inputData.getString(KEY_TITLE) ?: existingRecord?.song?.title ?: "Song"
        val artwork = inputData.getString(KEY_ARTWORK) ?: existingRecord?.song?.image

        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        val metered = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        if (prefs.wifiOnlyDownloads && metered) {
            manager.markFailed(songKey, "Waiting for Wi-Fi (Wi-Fi-only downloads enabled)")
            return@withContext Result.retry()
        }

        val trackId = songKey.removePrefix(LayaOnlineTrack.KEY_PREFIX)
        val desiredBitrate = resolveDesiredBitrate(prefs, metered)
        val downloadDir = manager.downloadsDir()
        val stem = OnlineDownloadStore.safeFileStem(songKey)
        val targetFile = File(downloadDir, "$stem.m4a")
        val partFile = File(downloadDir, "$stem.m4a.part")

        createChannel()
        runCatching { setForeground(createForegroundInfo(title, 0)) }

        try {
            var refreshed = false
            var actualBitrate = desiredBitrate
            var downloadedBytes = 0L

            attemptLoop@ while (true) {
                val stream = musicRepo.resolveDownloadStream(trackId, desiredBitrate, refresh = refreshed)
                actualBitrate = stream.bitrate
                val req = Request.Builder()
                    .url(stream.signedUrl)
                    .header("User-Agent", LayaMusicRepository.USER_AGENT)
                    .header("Referer", LayaMusicRepository.REFERER)
                    .build()

                okHttpClient.newCall(req).execute().use { response ->
                    val expired = response.code in setOf(401, 403, 410)
                    if (expired && !refreshed) {
                        refreshed = true
                        musicRepo.invalidateStream(trackId)
                        return@use
                    }
                    if (!response.isSuccessful) {
                        val transient = response.code == 408 || response.code == 429 || response.code >= 500
                        if (transient && runAttemptCount < 2) {
                            throw RetryableDownloadException("Server returned HTTP ${response.code}")
                        }
                        throw IOException("Download rejected (${response.code})")
                    }

                    val body = response.body ?: throw IOException("Empty media response")
                    val totalBytes = body.contentLength().coerceAtLeast(0L)
                    partFile.delete()

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var read: Int
                            var lastProgress = -1
                            var lastPersistAt = 0L

                            while (input.read(buffer).also { read = it } != -1) {
                                if (isStopped) {
                                    partFile.delete()
                                    return@withContext Result.failure()
                                }
                                output.write(buffer, 0, read)
                                downloadedBytes += read

                                val now = System.currentTimeMillis()
                                val pct = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
                                if ((pct >= 0 && pct != lastProgress && (pct % 3 == 0 || pct == 100)) || now - lastPersistAt >= 500L) {
                                    lastProgress = pct
                                    lastPersistAt = now
                                    if (pct >= 0) {
                                        setProgress(workDataOf(KEY_PROGRESS to pct))
                                        runCatching { setForeground(createForegroundInfo(title, pct)) }
                                    }
                                    manager.updateProgress(songKey, downloadedBytes, totalBytes, actualBitrate)
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloadedBytes <= 0L) {
                        partFile.delete()
                        throw IOException("Downloaded file was empty")
                    }
                    if (targetFile.exists()) targetFile.delete()
                    check(partFile.renameTo(targetFile)) { "Could not finalize downloaded audio file" }
                    break@attemptLoop
                }
            }

            // Preserve album artwork offline in app-private download cache
            val artFile = artwork?.let { cacheArtwork(it, File(downloadDir, "art_$stem.img")) }

            // Best-effort sync of available lyrics for offline use (does not overwrite user lyrics)
            existingRecord?.song?.toSong()?.let { domainSong ->
                runCatching { lyricsRepo.ensureLyrics(domainSong, forceRefresh = false) }
            }

            manager.markCompleted(
                songKey = songKey,
                localAudioPath = targetFile.absolutePath,
                localArtworkPath = artFile?.absolutePath,
                sizeBytes = targetFile.length(),
                bitrateKbps = actualBitrate
            )
            Result.success()
        } catch (cancelled: CancellationException) {
            partFile.delete()
            throw cancelled
        } catch (retryable: RetryableDownloadException) {
            partFile.delete()
            if (runAttemptCount < 2) {
                manager.updateProgress(songKey, 0L, 0L, 0)
                Result.retry()
            } else {
                manager.markFailed(songKey, retryable.message ?: "Download interrupted — tap to retry")
                Result.failure()
            }
        } catch (conn: StreamingConnectionException) {
            partFile.delete()
            if (conn.canRetry && runAttemptCount < 2) {
                Result.retry()
            } else {
                manager.markFailed(songKey, conn.issue.message)
                Result.failure()
            }
        } catch (error: Exception) {
            partFile.delete()
            val transient = error is IOException && runAttemptCount < 2
            if (transient) {
                Result.retry()
            } else {
                manager.markFailed(songKey, error.message?.takeIf(String::isNotBlank) ?: "Download failed")
                Result.failure()
            }
        }
    }

    private fun resolveDesiredBitrate(prefs: com.example.laya.data.local.preferences.AppPreferences, metered: Boolean): Int {
        val raw = if (metered) {
            prefs.mobileStreamingQuality.kbps ?: prefs.mobileAudioQuality.kbps
        } else {
            prefs.wifiStreamingQuality.kbps ?: prefs.wifiAudioQuality.kbps
        }
        return if (prefs.dataSaver) minOf(raw, 128) else raw
    }

    private fun cacheArtwork(url: String, destination: File): File? {
        return try {
            val req = Request.Builder().url(url).build()
            okHttpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val bytes = res.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                FileOutputStream(destination).use { it.write(bytes) }
                destination
            }
        } catch (_: Exception) {
            destination.delete()
            null
        }
    }

    private class RetryableDownloadException(message: String) : IOException(message)

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("Downloading: $title")
            .setContentText("$progress%")
            .setSmallIcon(R.drawable.ic_notification_small)
            .setProgress(100, progress, progress <= 0)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LAYA Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }
}
