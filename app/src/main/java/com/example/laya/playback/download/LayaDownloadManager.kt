package com.example.laya.playback.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.OnlineStateEntity
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LayaDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LayaDatabase,
    private val preferences: PreferenceManager,
    private val onlineLibrary: OnlineLibraryRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao = database.onlineStateDao()
    private val workManager by lazy { WorkManager.getInstance(context) }
    private val stateMutex = Mutex()

    private val _downloads = kotlinx.coroutines.flow.MutableStateFlow<Map<String, OnlineDownloadRecord>>(emptyMap())
    internal val downloads: StateFlow<Map<String, OnlineDownloadRecord>> = _downloads

    init {
        scope.launch {
            dao.observe(OnlineDownloadStore.STATE_KEY)
                .map(OnlineDownloadStore::decode)
                .collect { observed ->
                    _downloads.value = observed
                }
        }
        scope.launch { recoverInterruptedDownloads() }
    }

    internal suspend fun shutdown() {
        scope.coroutineContext[Job]?.cancelAndJoin()
    }

    internal fun downloadsDir(): File = File(context.filesDir, "online_downloads").apply {
        if (!exists()) mkdirs()
    }

    fun localAudioFileForKey(songKey: String): File? {
        val record = downloads.value[songKey] ?: return null
        if (record.status != OnlineDownloadStatus.COMPLETED) return null
        val path = record.localAudioPath ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0L }
    }

    fun localArtworkFileForKey(songKey: String): File? {
        val record = downloads.value[songKey] ?: return null
        val path = record.localArtworkPath ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0L }
    }

    fun downloadedSong(songKey: String): Song? = downloads.value[songKey]
        ?.takeIf { it.status == OnlineDownloadStatus.COMPLETED && localAudioFileForKey(songKey) != null }
        ?.toDomainSong()

    fun downloadedSongs(): List<Song> = downloads.value.values
        .filter { it.status == OnlineDownloadStatus.COMPLETED }
        .sortedByDescending { it.addedAt }
        .mapNotNull { rec ->
            if (rec.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true) {
                rec.toDomainSong()
            } else null
        }

    fun totalStorageConsumedBytes(): Long = OnlineDownloadStore.totalStorageBytes(downloads.value)

    /** Backward-compatible synchronous fire-and-forget wrapper. */
    fun startDownload(song: Song): Boolean {
        if (!song.isDownloadPermitted()) return false
        val outcome = OnlineDownloadStore.evaluateEnqueue(downloads.value, song)
        if (outcome != DownloadEnqueueOutcome.ENQUEUED) return outcome == DownloadEnqueueOutcome.ALREADY_IN_PROGRESS
        scope.launch { enqueueSong(song) }
        return true
    }

    suspend fun enqueueSong(song: Song): DownloadEnqueueOutcome {
        if (!song.isDownloadPermitted()) return DownloadEnqueueOutcome.NOT_PERMITTED
        var shouldEnqueueWork = false
        val outcome = stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val check = OnlineDownloadStore.evaluateEnqueue(map, song)
            if (check != DownloadEnqueueOutcome.ENQUEUED) return@withLock check
            val track = LayaOnlineTrack.fromSong(song)
            val now = System.currentTimeMillis()
            val prior = map[song.stableSongKey]
            map[song.stableSongKey] = OnlineDownloadRecord(
                catalogueKey = song.stableSongKey,
                song = track,
                status = OnlineDownloadStatus.QUEUED,
                downloadedBytes = 0L,
                totalBytes = 0L,
                localAudioPath = prior?.localAudioPath,
                localArtworkPath = prior?.localArtworkPath,
                bitrateKbps = 0,
                errorMessage = null,
                addedAt = prior?.addedAt ?: now,
                updatedAt = now
            )
            writeMap(map)
            shouldEnqueueWork = true
            DownloadEnqueueOutcome.ENQUEUED
        }
        if (shouldEnqueueWork) {
            runCatching { onlineLibrary.cacheSong(song) }
            enqueueWork(song, ExistingWorkPolicy.KEEP)
        }
        return outcome
    }

    suspend fun enqueueCollection(songs: List<Song>): DownloadBatchSummary {
        var enqueued = 0
        var alreadyDownloaded = 0
        var alreadyInProgress = 0
        var skippedIneligible = 0
        val seen = HashSet<String>()
        for (song in songs) {
            if (!seen.add(song.stableSongKey)) continue
            when (enqueueSong(song)) {
                DownloadEnqueueOutcome.ENQUEUED -> enqueued++
                DownloadEnqueueOutcome.ALREADY_DOWNLOADED -> alreadyDownloaded++
                DownloadEnqueueOutcome.ALREADY_IN_PROGRESS -> alreadyInProgress++
                DownloadEnqueueOutcome.NOT_PERMITTED -> skippedIneligible++
            }
        }
        return DownloadBatchSummary(enqueued, alreadyDownloaded, alreadyInProgress, skippedIneligible)
    }

    suspend fun retryDownload(songKey: String): Boolean {
        var songToQueue: Song? = null
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val current = map[songKey] ?: return@withLock
            val domain = current.song.toSong()?.takeIf { it.isDownloadPermitted() } ?: return@withLock
            map[songKey] = current.copy(
                status = OnlineDownloadStatus.QUEUED,
                downloadedBytes = 0L,
                totalBytes = 0L,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            writeMap(map)
            songToQueue = domain
        }
        val song = songToQueue ?: return false
        enqueueWork(song, ExistingWorkPolicy.REPLACE)
        return true
    }

    fun cancelDownload(songKey: String) {
        scope.launch { cancelDownloadAndWait(songKey) }
    }

    suspend fun cancelDownloadAndWait(songKey: String) {
        workManager.cancelUniqueWork(workName(songKey)).await()
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val current = map[songKey] ?: return@withLock
            File(downloadsDir(), "${OnlineDownloadStore.safeFileStem(songKey)}.m4a.part").delete()
            if (current.status == OnlineDownloadStatus.COMPLETED) return@withLock
            map.remove(songKey)
            writeMap(map)
        }
    }

    suspend fun deleteDownload(songKey: String) = deleteDownloads(setOf(songKey))

    suspend fun deleteDownloads(keys: Set<String>) {
        if (keys.isEmpty()) return
        for (key in keys) {
            workManager.cancelUniqueWork(workName(key)).await()
        }
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            for (key in keys) {
                val rec = map.remove(key)
                rec?.localAudioPath?.let { File(it).delete() }
                rec?.localArtworkPath?.let { File(it).delete() }
                File(downloadsDir(), "${OnlineDownloadStore.safeFileStem(key)}.m4a").delete()
                File(downloadsDir(), "${OnlineDownloadStore.safeFileStem(key)}.m4a.part").delete()
                File(downloadsDir(), "art_${OnlineDownloadStore.safeFileStem(key)}.img").delete()
            }
            writeMap(map)
        }
    }

    internal suspend fun updateProgress(
        songKey: String,
        downloadedBytes: Long,
        totalBytes: Long,
        bitrateKbps: Int
    ) {
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val current = map[songKey] ?: return@withLock
            if (current.status == OnlineDownloadStatus.CANCELLED || current.status == OnlineDownloadStatus.COMPLETED) return@withLock
            map[songKey] = current.copy(
                status = OnlineDownloadStatus.DOWNLOADING,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                bitrateKbps = if (bitrateKbps > 0) bitrateKbps else current.bitrateKbps,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            writeMap(map)
        }
    }

    internal suspend fun markCompleted(
        songKey: String,
        localAudioPath: String,
        localArtworkPath: String?,
        sizeBytes: Long,
        bitrateKbps: Int
    ) {
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val current = map[songKey] ?: return@withLock
            map[songKey] = current.copy(
                status = OnlineDownloadStatus.COMPLETED,
                downloadedBytes = sizeBytes,
                totalBytes = sizeBytes,
                localAudioPath = localAudioPath,
                localArtworkPath = localArtworkPath,
                bitrateKbps = bitrateKbps,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            writeMap(map)
        }
    }

    internal suspend fun markFailed(songKey: String, reason: String) {
        stateMutex.withLock {
            val map = readCurrentMap().toMutableMap()
            val current = map[songKey] ?: return@withLock
            if (current.status == OnlineDownloadStatus.COMPLETED) return@withLock
            map[songKey] = current.copy(
                status = OnlineDownloadStatus.FAILED,
                errorMessage = reason,
                updatedAt = System.currentTimeMillis()
            )
            writeMap(map)
        }
    }

    fun getDownloadWorkInfo(songKey: String): Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(workName(songKey))

    private suspend fun recoverInterruptedDownloads() {
        val current = stateMutex.withLock { readCurrentMap() }
        val pending = current.values.filter {
            it.status == OnlineDownloadStatus.QUEUED || it.status == OnlineDownloadStatus.DOWNLOADING
        }
        for (record in pending) {
            val active = runCatching {
                workManager.getWorkInfosForUniqueWork(workName(record.catalogueKey)).get()
                    .any { !it.state.isFinished }
            }.getOrDefault(false)
            if (!active) {
                record.song.toSong()?.takeIf { it.isDownloadPermitted() }?.let { song ->
                    enqueueWork(song, ExistingWorkPolicy.KEEP)
                }
            }
        }
    }

    private suspend fun enqueueWork(song: Song, policy: ExistingWorkPolicy) {
        val wifiOnly = preferences.preferencesFlow.first().wifiOnlyDownloads
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        val data = Data.Builder()
            .putString(DownloadWorker.KEY_SONG_KEY, song.stableSongKey)
            .putString(DownloadWorker.KEY_TITLE, song.title)
            .putString(DownloadWorker.KEY_ARTIST, song.artist)
            .putString(DownloadWorker.KEY_ALBUM, song.album)
            .putString(DownloadWorker.KEY_ARTWORK, song.artworkUri)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setInputData(data)
            .addTag(workName(song.stableSongKey))
            .build()
        workManager.enqueueUniqueWork(workName(song.stableSongKey), policy, request)
    }

    private suspend fun readCurrentMap(): Map<String, OnlineDownloadRecord> =
        OnlineDownloadStore.decode(dao.read(OnlineDownloadStore.STATE_KEY))

    private suspend fun writeMap(map: Map<String, OnlineDownloadRecord>) {
        dao.write(OnlineStateEntity(OnlineDownloadStore.STATE_KEY, OnlineDownloadStore.encode(map)))
        _downloads.value = map
    }

    private fun workName(songKey: String) = "download_$songKey"
}
