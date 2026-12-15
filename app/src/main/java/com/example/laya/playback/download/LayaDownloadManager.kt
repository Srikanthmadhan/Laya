package com.example.laya.playback.download

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.laya.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LayaDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val workManager = WorkManager.getInstance(context)

    fun startDownload(song: Song) {
        val stream = song.streamUrl ?: return
        val data = Data.Builder()
            .putString(DownloadWorker.KEY_SONG_KEY, song.stableSongKey)
            .putString(DownloadWorker.KEY_TITLE, song.title)
            .putString(DownloadWorker.KEY_ARTIST, song.artist)
            .putString(DownloadWorker.KEY_ALBUM, song.album)
            .putString(DownloadWorker.KEY_URL, stream)
            .putString(DownloadWorker.KEY_ARTWORK, song.artworkUri)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(data)
            .addTag("download_${song.stableSongKey}")
            .build()

        workManager.enqueueUniqueWork(
            "download_${song.stableSongKey}",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun getDownloadWorkInfo(songKey: String): Flow<List<WorkInfo>> {
        return workManager.getWorkInfosForUniqueWorkFlow("download_$songKey")
    }

    fun cancelDownload(songKey: String) {
        workManager.cancelUniqueWork("download_$songKey")
    }
}
