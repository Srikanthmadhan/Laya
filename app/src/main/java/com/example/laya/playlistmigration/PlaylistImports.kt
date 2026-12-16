package com.example.laya.playlistmigration

import android.content.Context
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import androidx.work.await
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.OnlineStateEntity
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.StreamingConnectionException
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal enum class ImportPhase { PAUSED, RUNNING, READY, SAVED, FAILED, CANCELLED, UNDONE, SUPERSEDED }

@Serializable
internal data class ImportJob(
    val id: String,
    val name: String,
    val fileName: String,
    val fingerprint: String,
    val total: Int,
    val knownDuration: Long,
    val startedAt: Long,
    val phase: ImportPhase = ImportPhase.PAUSED,
    val processed: Int = 0,
    val matched: Int = 0,
    val review: Int = 0,
    val unavailable: Int = 0,
    val matchedDuration: Long = 0,
    val matchingMs: Long = 0,
    val finishedAt: Long? = null,
    val generation: String = "",
    val currentTrack: String? = null,
    val playlistId: String = id,
    val previousImportId: String? = null,
    val createdPlaylist: Boolean = false
)

@Serializable
internal data class ImportEntry(val source: ImportTrack, val result: ImportMatch? = null)

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ImportWorkerDependencies {
    fun imports(): PlaylistImports
}

@Singleton
internal class PlaylistImports @Inject constructor(
    @ApplicationContext context: Context,
    private val db: LayaDatabase,
    private val library: OnlineLibraryRepository,
    private val catalogue: LayaMusicRepository
) {
    private val dao = db.onlineStateDao()
    private val scheduler by lazy { WorkManager.getInstance(context) }
    private val queryGate = Mutex()
    private val requests = Semaphore(3)
    private val controls = Mutex()
    private var nextQueryAt = 0L
    private var restrictedUntil = 0L
    private val json = Json { ignoreUnknownKeys = true }
    private val historyKey = "playlist-import-history"
    val history = dao.observe(historyKey).map { it?.let { payload -> json.decodeFromString<List<ImportJob>>(payload) }.orEmpty() }

    private suspend inline fun <reified T> read(key: String): T? =
        dao.read(key)?.let { json.decodeFromString<T>(it) }

    private suspend inline fun <reified T> write(key: String, value: T) =
        dao.write(OnlineStateEntity(key, json.encodeToString(value)))

    private suspend fun jobs() = read<List<ImportJob>>(historyKey).orEmpty()
    private suspend fun job(id: String) = jobs().firstOrNull { it.id == id }
    private suspend fun update(job: ImportJob) = write(historyKey, jobs().map { if (it.id == job.id) job else it })
    private fun savedKeysKey(id: String) = "playlist-import-saved-$id"
    private fun entryKey(id: String, index: Int) = "playlist-import-$id-$index"
    private fun matchIdentity(track: ImportTrack): String = listOf(
        track.identity(), PlaylistMatchingEngine.normalize(track.title),
        track.artists.map(PlaylistMatchingEngine::normalize).sorted(), track.durationMs, track.explicit
    ).joinToString("\u0000")

    private fun cacheKey(track: ImportTrack) = "playlist-confirmed-" + digest(matchIdentity(track))
    private fun jobCacheKey(id: String, identity: String) = "playlist-match-$id-" + digest(identity)
    private fun workName(id: String) = "playlist-import-$id"

    fun fingerprint(playlist: ImportPlaylist) = digest(json.encodeToString(playlist.tracks))

    suspend fun create(name: String, fileName: String, playlist: ImportPlaylist, previous: ImportJob? = null): String =
        db.withTransaction {
            val prior = previous?.let { job(it.id) }
            if (prior != null) check(prior.phase == ImportPhase.SAVED)
            val id = UUID.randomUUID().toString()
            val created = ImportJob(id, name.trim(), fileName, fingerprint(playlist), playlist.tracks.size,
                playlist.tracks.sumOf { it.durationMs ?: 0L }, System.currentTimeMillis(),
                playlistId = prior?.playlistId ?: id, previousImportId = prior?.id)
            playlist.tracks.forEachIndexed { index, track -> write(entryKey(id, index), ImportEntry(track)) }
            write(historyKey, listOf(created) + jobs())
            id
        }

    suspend fun resume(id: String, retryUnavailable: Boolean = false) = controls.withLock {
        val token = UUID.randomUUID().toString()
        if (!db.withTransaction {
            val current = job(id) ?: return@withTransaction false
            if (current.phase == ImportPhase.RUNNING || current.phase in setOf(ImportPhase.CANCELLED, ImportPhase.UNDONE)) return@withTransaction false
            if (retryUnavailable && current.phase in setOf(ImportPhase.READY, ImportPhase.SAVED)) {
                for (index in 0 until current.total) {
                    val item = read<ImportEntry>(entryKey(id, index)) ?: continue
                    if (item.result?.status == MatchStatus.UNAVAILABLE) write(entryKey(id, index), item.copy(result = null))
                }
                update(recount(current.copy(phase = ImportPhase.RUNNING, generation = token, finishedAt = null)))
            } else {
                if (current.phase !in setOf(ImportPhase.PAUSED, ImportPhase.FAILED)) return@withTransaction false
                update(current.copy(phase = ImportPhase.RUNNING, generation = token, finishedAt = null))
            }
            true
        }) return@withLock
        try {
            enqueue(id, token, ExistingWorkPolicy.REPLACE)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed(id, token)
            throw error
        }
    }

    private suspend fun enqueue(id: String, token: String, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<PlaylistImportWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setInputData(workDataOf("id" to id, "generation" to token))
            .build()
        scheduler.enqueueUniqueWork(workName(id), policy, request).await()
    }

    suspend fun recoverScheduledJobs() = controls.withLock {
        for (job in jobs().filter { it.phase == ImportPhase.RUNNING }) {
            val scheduled = withContext(Dispatchers.IO) {
                scheduler.getWorkInfosForUniqueWork(workName(job.id)).get().any { !it.state.isFinished }
            }
            if (!scheduled) enqueue(job.id, job.generation, ExistingWorkPolicy.KEEP)
        }
    }
    suspend fun stop(id: String, cancel: Boolean) = controls.withLock {
        db.withTransaction {
            val current = job(id) ?: return@withTransaction
            if (current.phase !in setOf(ImportPhase.RUNNING, ImportPhase.PAUSED, ImportPhase.FAILED)) return@withTransaction
            update(current.copy(phase = if (cancel) ImportPhase.CANCELLED else ImportPhase.PAUSED,
                currentTrack = null, generation = ""))
        }
        scheduler.cancelUniqueWork(workName(id)).await()
    }

    suspend fun matchedArtwork(job: ImportJob): List<Song> = db.withTransaction {
        buildList {
            for (index in 0 until minOf(job.total, 32)) {
                val song = read<ImportEntry>(entryKey(job.id, index))?.result?.selected?.toSong() ?: continue
                if (song.artworkUri != null && none { it.artworkUri == song.artworkUri }) add(song)
                if (size == 4) break
            }
        }
    }

    suspend fun entries(job: ImportJob): List<ImportEntry> = db.withTransaction {
        List(job.total) { index -> checkNotNull(read<ImportEntry>(entryKey(job.id, index))) }
    }

    suspend fun search(query: String): List<Song> = requests.withPermit {
        queryGate.withLock {
            val now = android.os.SystemClock.elapsedRealtime()
            delay((nextQueryAt - now).coerceAtLeast(0))
            val started = android.os.SystemClock.elapsedRealtime()
            nextQueryAt = started + if (started < restrictedUntil) 1_200 else 400
        }
        try {
            catalogue.searchSongs(query, 1).getOrThrow().songs
        } catch (failure: StreamingConnectionException) {
            if (failure.status == 429) {
                queryGate.withLock {
                    val now = android.os.SystemClock.elapsedRealtime()
                    nextQueryAt = maxOf(nextQueryAt, now + (failure.retryAfterMs ?: 15_000L).coerceIn(1_000, 120_000))
                    restrictedUntil = nextQueryAt + 60_000
                }
            }
            throw failure
        }
    }
    private suspend fun active(id: String, generation: String) =
        job(id)?.takeIf { it.phase == ImportPhase.RUNNING && it.generation == generation }

    suspend fun run(id: String, generation: String, attempt: Int, catalogueSearch: suspend (String) -> List<Song>) {
        val initial = active(id, generation) ?: return
        val engine = PlaylistMatchingEngine(catalogueSearch)
        val pool = mutableMapOf<String, ImportMatch>()
        val width = if (attempt > 0) 1 else 3
        val deadline = android.os.SystemClock.elapsedRealtime() + 240_000
        for (batch in (0 until initial.total).chunked(width)) {
            if (android.os.SystemClock.elapsedRealtime() >= deadline) {
                controls.withLock {
                    if (active(id, generation) != null) enqueue(id, generation, ExistingWorkPolicy.APPEND_OR_REPLACE)
                }
                return
            }
            val pending = batch.mapNotNull { index ->
                val item = checkNotNull(read<ImportEntry>(entryKey(id, index)))
                item.takeIf { it.result == null }?.let { index to it }
            }
            if (pending.isEmpty()) continue
            if (!db.withTransaction {
                val current = active(id, generation) ?: return@withTransaction false
                update(current.copy(currentTrack = pending.first().second.source.title))
                true
            }) return
            val batchStarted = android.os.SystemClock.elapsedRealtime()
            val resolved = coroutineScope {
                pending.map { it.second.source }.distinctBy(::matchIdentity).map { track ->
                    async {
                        val identity = matchIdentity(track)
                        val result = pool[identity] ?: read<LayaOnlineTrack>(cacheKey(track))?.let {
                            ImportMatch(MatchStatus.MATCHED, selected = it)
                        } ?: read<ImportMatch>(jobCacheKey(id, identity))?.takeUnless { it.status == MatchStatus.UNAVAILABLE }
                            ?: engine.match(track)
                        identity to result
                    }
                }.awaitAll().toMap()
            }
            pool.putAll(resolved)
            if (!db.withTransaction {
                val current = active(id, generation) ?: return@withTransaction false
                resolved.forEach { (identity, match) -> write(jobCacheKey(id, identity), match) }
                val results = pending.map { (index, entry) ->
                    val result = resolved.getValue(matchIdentity(entry.source))
                    write(entryKey(id, index), entry.copy(result = result))
                    result
                }
                update(current.copy(processed = current.processed + results.size,
                    matched = current.matched + results.count { it.status == MatchStatus.MATCHED },
                    review = current.review + results.count { it.status == MatchStatus.REVIEW },
                    unavailable = current.unavailable + results.count { it.status == MatchStatus.UNAVAILABLE },
                    matchingMs = current.matchingMs + android.os.SystemClock.elapsedRealtime() - batchStarted,
                    matchedDuration = current.matchedDuration + results.sumOf { it.selected?.toSong()?.durationMs ?: 0L }))
                true
            }) return
        }
        db.withTransaction {
            val current = active(id, generation) ?: return@withTransaction false
            update(current.copy(phase = ImportPhase.READY, currentTrack = null, finishedAt = System.currentTimeMillis()))
        }
    }

    suspend fun finishAutomatically(id: String) {
        try {
            save(id)
        } catch (_: ImportPlaylistChanged) {
            // The existing playlist was edited during matching. Keep the results available for review.
        }
    }

    suspend fun failed(id: String, generation: String) = db.withTransaction {
        active(id, generation)?.let { update(it.copy(phase = ImportPhase.FAILED, currentTrack = null)) }
    }

    private suspend fun recount(job: ImportJob): ImportJob {
        val results = entries(job).mapNotNull(ImportEntry::result)
        return job.copy(processed = results.size, matched = results.count { it.status == MatchStatus.MATCHED },
            review = results.count { it.status == MatchStatus.REVIEW },
            unavailable = results.count { it.status == MatchStatus.UNAVAILABLE },
            matchedDuration = results.sumOf { it.selected?.toSong()?.durationMs ?: 0L })
    }

    suspend fun review(id: String, index: Int, selection: LayaOnlineTrack?) = db.withTransaction {
        val current = job(id) ?: return@withTransaction
        if (current.phase !in setOf(ImportPhase.READY, ImportPhase.SAVED)) return@withTransaction
        val item = read<ImportEntry>(entryKey(id, index)) ?: return@withTransaction
        if (selection != null) write(cacheKey(item.source), selection)
        val result = ImportMatch(if (selection == null) MatchStatus.SKIPPED else MatchStatus.MATCHED,
            item.result?.candidates.orEmpty(), selection)
        write(entryKey(id, index), item.copy(result = result))
        val refreshed = recount(current)
        if (current.phase == ImportPhase.SAVED) saveInternal(refreshed) else update(refreshed)
    }

    suspend fun save(id: String) = db.withTransaction {
        val current = job(id) ?: return@withTransaction
        if (current.phase == ImportPhase.READY) saveInternal(current)
    }

    private suspend fun saveInternal(job: ImportJob) {
        val songs = entries(job).mapNotNull { it.result?.selected?.toSong() }
        val keys = songs.map(Song::stableSongKey)
        val previous = job.previousImportId?.let { id -> this.job(id) }
        if (!job.createdPlaylist && previous != null) {
            check(previous.phase == ImportPhase.SAVED) { "The previous import is no longer available to update." }
        }
        val expected = read<List<String>>(savedKeysKey(if (job.createdPlaylist) job.id else previous?.id ?: job.id)).orEmpty()
        if (!library.saveImportedPlaylist(job.playlistId, job.name, songs, expected, replaceName = !job.createdPlaylist)) {
            throw ImportPlaylistChanged()
        }
        if (!job.createdPlaylist && previous != null) update(previous.copy(phase = ImportPhase.SUPERSEDED))
        write(savedKeysKey(job.id), keys)
        update(job.copy(phase = ImportPhase.SAVED, createdPlaylist = true))
    }

    suspend fun undo(id: String) = db.withTransaction {
        val current = job(id) ?: return@withTransaction
        if (current.phase != ImportPhase.SAVED) return@withTransaction
        val expected = read<List<String>>(savedKeysKey(id)).orEmpty()
        val previous = current.previousImportId?.let { job(it) }
        if (previous?.phase == ImportPhase.SUPERSEDED) {
            val songs = entries(previous).mapNotNull { it.result?.selected?.toSong() }
            check(library.saveImportedPlaylist(current.playlistId, previous.name, songs, expected, replaceName = true)) {
                "This playlist has been edited."
            }
            update(previous.copy(phase = ImportPhase.SAVED))
        } else {
            check(library.undoImportedPlaylist(current.playlistId, expected)) { "This playlist has been edited." }
        }
        update(current.copy(phase = ImportPhase.UNDONE, createdPlaylist = false))
    }
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

private class ImportPlaylistChanged : IllegalStateException("This playlist has been edited. The import cannot overwrite those changes.")

class PlaylistImportWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.failure()
        val generation = inputData.getString("generation") ?: return Result.failure()
        val imports = EntryPointAccessors.fromApplication(applicationContext, ImportWorkerDependencies::class.java).imports()
        return try {
            imports.run(id, generation, runAttemptCount, imports::search)
            imports.finishAutomatically(id)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val retryable = (failure as? StreamingConnectionException)?.canRetry ?: (failure is java.io.IOException)
            if (retryable && runAttemptCount < 4) Result.retry() else {
                imports.failed(id, generation)
                Result.failure()
            }
        }
    }
}
