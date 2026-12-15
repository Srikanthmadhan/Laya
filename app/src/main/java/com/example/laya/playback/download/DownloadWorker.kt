package com.example.laya.playback.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.local.db.entity.SongEntity
import com.example.laya.domain.model.Song
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class DownloadWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun songDao(): SongDao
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

    private val okHttpClient = OkHttpClient()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songKey = inputData.getString(KEY_SONG_KEY) ?: return@withContext Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Song"
        val artist = inputData.getString(KEY_ARTIST) ?: "Unknown Artist"
        val album = inputData.getString(KEY_ALBUM) ?: "Unknown Album"
        val downloadUrl = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val artwork = inputData.getString(KEY_ARTWORK)

        createChannel()
        setForeground(createForegroundInfo(title, 0))

        try {
            val downloadDir = File(context.getExternalFilesDir(null), "downloads").apply {
                if (!exists()) mkdirs()
            }
            val sanitizedName = "${title}_${artist}".replace("[^a-zA-Z0-9_]".toRegex(), "_")
            val targetFile = File(downloadDir, "$sanitizedName.m4a")

            val request = Request.Builder().url(downloadUrl).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext Result.failure()
                val body = response.body ?: return@withContext Result.failure()
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        var read: Int
                        var lastProgress = 0

                        while (input.read(buffer).also { read = it } != -1) {
                            if (isStopped) {
                                targetFile.delete()
                                return@withContext Result.failure()
                            }
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            if (totalBytes > 0) {
                                val progress = ((downloadedBytes * 100) / totalBytes).toInt()
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    setProgress(workDataOf(KEY_PROGRESS to progress))
                                    setForeground(createForegroundInfo(title, progress))
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            // Save to Room DB as an offline song in Downloads
            val offlineSong = Song(
                title = title,
                artist = artist,
                album = album,
                durationMs = 0L,
                path = targetFile.absolutePath,
                contentUri = targetFile.toURI().toString(),
                size = targetFile.length(),
                artworkUri = artwork,
                genre = "Downloaded",
                isOnline = false
            )

            val dependencies = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
            dependencies.songDao().upsertSong(SongEntity.fromDomain(offlineSong))

            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure()
        }
    }

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("Downloading: $title")
            .setContentText("$progress%")
            .setSmallIcon(com.example.laya.R.drawable.ic_notification_small)
            .setProgress(100, progress, false)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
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
