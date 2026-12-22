package com.example.laya.data.repository

import com.example.laya.data.local.db.dao.LyricsDao
import com.example.laya.data.local.db.entity.LyricsEntity
import com.example.laya.data.remote.LrcLibClient
import com.example.laya.data.remote.LrcLibLookupResult
import com.example.laya.data.remote.LrcLibRecord
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.domain.model.LyricsWord
import com.example.laya.domain.model.Song
import com.example.laya.domain.parser.ArtistCreditParser
import com.example.laya.ui.lyrics.LyricsMatcher
import com.example.laya.ui.lyrics.LyricsParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SerializableLyricsWord(
    val startMs: Long,
    val endMs: Long,
    val word: String
)

@Serializable
private data class SerializableLyricsLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<SerializableLyricsWord> = emptyList()
)

sealed interface LyricsFetchStatus {
    data object Idle : LyricsFetchStatus
    data object Loading : LyricsFetchStatus
    data object Ready : LyricsFetchStatus
    data object Instrumental : LyricsFetchStatus
    data object NotFound : LyricsFetchStatus
    data object Offline : LyricsFetchStatus
    data object Timeout : LyricsFetchStatus
    data object Malformed : LyricsFetchStatus
    data class RateLimited(val retryAfterMs: Long) : LyricsFetchStatus
}

@Singleton
class LyricsRepository @Inject constructor(
    private val lyricsDao: LyricsDao,
    private val lrcLib: LrcLibClient
) {
    constructor(lyricsDao: LyricsDao) : this(lyricsDao, LrcLibClient())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val searchToken = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val inFlightMutex = Mutex()
    private val inFlightLookups = HashMap<String, CompletableDeferred<LyricsFetchStatus>>()

    fun getLyricsFlow(songKey: String): Flow<Lyrics?> =
        lyricsDao.getLyricsFlow(songKey).map { entity ->
            entity?.takeUnless { it.source == SOURCE_LRCLIB_MISS }?.let { toDomain(it) }
        }.flowOn(Dispatchers.IO)

    suspend fun getLyrics(songKey: String): Lyrics? = withContext(Dispatchers.IO) {
        lyricsDao.getLyrics(songKey)?.takeUnless { it.source == SOURCE_LRCLIB_MISS }?.let { toDomain(it) }
    }

    suspend fun saveLyrics(
        songKey: String,
        rawText: String,
        isLrc: Boolean,
        manualOffsetMs: Long = 0L,
        source: String = SOURCE_MANUAL,
        isInstrumental: Boolean = false,
        matchedTrackName: String = "",
        matchedArtistName: String = ""
    ) = withContext(Dispatchers.IO) {
        val parsed = LyricsParser.parse(songKey, rawText, isLrc)
        val linesJson = json.encodeToString(
            parsed.lines.map { line ->
                SerializableLyricsLine(
                    startMs = line.startMs,
                    endMs = line.endMs,
                    text = line.text,
                    words = line.words.map { SerializableLyricsWord(it.startMs, it.endMs, it.word) }
                )
            }
        )
        val entity = LyricsEntity(
            songKey = songKey,
            rawText = rawText,
            isSynced = parsed.isSynced,
            offsetMs = manualOffsetMs,
            parsedJson = linesJson,
            lastUpdated = System.currentTimeMillis(),
            source = source,
            isInstrumental = isInstrumental,
            cachedAtMs = System.currentTimeMillis(),
            matchedTrackName = matchedTrackName,
            matchedArtistName = matchedArtistName
        )
        if (source == SOURCE_MANUAL) lyricsDao.insertLyrics(entity) else lyricsDao.insertAutomaticLyrics(entity)
    }

    suspend fun updateOffset(songKey: String, offsetMs: Long) = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyrics(songKey) ?: return@withContext
        lyricsDao.insertLyrics(existing.copy(offsetMs = offsetMs))
    }

    suspend fun deleteLyrics(songKey: String) = withContext(Dispatchers.IO) {
        lyricsDao.deleteLyrics(songKey)
    }

    suspend fun clearRemoteLyricsCache(): Int = withContext(Dispatchers.IO) {
        lyricsDao.clearRemoteLyricsCache()
    }

    suspend fun searchLyrics(query: String): List<String> = withContext(Dispatchers.IO) {
        val tokens = searchToken.findAll(query).map { it.value }.toList()
        if (tokens.isEmpty()) return@withContext emptyList()
        val phrase = tokens.joinToString(" ", prefix = "\"", postfix = "*\"")
        lyricsDao.searchLyricsFts(phrase)
    }

    /**
     * Automatic lookup honoring priority:
     * manual override > valid cached/embedded > exact LRCLIB lookup > bounded LRCLIB search.
     * Never overwrites manual user lyrics. Coalesces concurrent requests for the same songKey.
     */
    suspend fun ensureLyrics(
        song: Song,
        forceRefresh: Boolean = false,
        allowOnlineFetch: Boolean = true
    ): LyricsFetchStatus =
        withContext(Dispatchers.IO) {
            val key = song.stableSongKey
            val existing = lyricsDao.getLyrics(key)
            if (existing != null) {
                if (existing.source == SOURCE_MANUAL) {
                    return@withContext LyricsFetchStatus.Ready
                }
                if (!forceRefresh) {
                    when (existing.source) {
                        SOURCE_LRCLIB_INSTRUMENTAL -> return@withContext LyricsFetchStatus.Instrumental
                        SOURCE_EMBEDDED -> return@withContext LyricsFetchStatus.Ready
                        SOURCE_LRCLIB -> {
                            val age = System.currentTimeMillis() - existing.cachedAtMs
                            if (existing.isSynced || age in 0L until MISS_TTL_MS || !allowOnlineFetch) return@withContext LyricsFetchStatus.Ready
                        }
                        SOURCE_LRCLIB_MISS -> {
                            val age = System.currentTimeMillis() - existing.cachedAtMs
                            if (age in 0L until MISS_TTL_MS) return@withContext LyricsFetchStatus.NotFound
                        }
                    }
                }
            }
            if (!forceRefresh && !allowOnlineFetch) {
                return@withContext LyricsFetchStatus.Idle
            }

            val (deferred, isOwner) = inFlightMutex.withLock {
                val active = inFlightLookups[key]
                if (active != null && active.isActive) {
                    active to false
                } else {
                    val created = CompletableDeferred<LyricsFetchStatus>()
                    inFlightLookups[key] = created
                    created to true
                }
            }
            if (!isOwner) return@withContext deferred.await()

            try {
                val status = fetchAndCache(song)
                deferred.complete(status)
                status
            } catch (cancelled: CancellationException) {
                deferred.cancel(cancelled)
                throw cancelled
            } catch (error: Throwable) {
                deferred.complete(LyricsFetchStatus.Malformed)
                LyricsFetchStatus.Malformed
            } finally {
                inFlightMutex.withLock {
                    if (inFlightLookups[key] === deferred) inFlightLookups.remove(key)
                }
            }
        }

    suspend fun searchLrcLibChoices(song: Song, customQuery: String? = null): Pair<LyricsFetchStatus, List<LrcLibRecord>> =
        withContext(Dispatchers.IO) {
            val q = customQuery?.trim()?.takeIf { it.isNotEmpty() }
                ?: "${song.title} ${ArtistCreditParser.parse(song.artist, song.title).firstOrNull()?.name ?: song.artist}".trim()
            when (val res = lrcLib.search(query = q)) {
                is LrcLibLookupResult.Candidates -> {
                    val ranked = LyricsMatcher.rankForManualChoice(song, res.records)
                    (if (ranked.isEmpty()) LyricsFetchStatus.NotFound else LyricsFetchStatus.Ready) to ranked
                }
                is LrcLibLookupResult.NotFound -> LyricsFetchStatus.NotFound to emptyList()
                is LrcLibLookupResult.RateLimited -> LyricsFetchStatus.RateLimited(res.retryAfterMs) to emptyList()
                is LrcLibLookupResult.Offline -> LyricsFetchStatus.Offline to emptyList()
                is LrcLibLookupResult.Timeout -> LyricsFetchStatus.Timeout to emptyList()
                is LrcLibLookupResult.Malformed -> LyricsFetchStatus.Malformed to emptyList()
                is LrcLibLookupResult.Match -> LyricsFetchStatus.Ready to listOf(res.record)
            }
        }

    suspend fun applyLrcLibRecord(songKey: String, record: LrcLibRecord) = withContext(Dispatchers.IO) {
        persistRecord(songKey, record, manual = true)
    }

    private suspend fun fetchAndCache(song: Song): LyricsFetchStatus {
        val primaryArtist = ArtistCreditParser.parse(song.artist, song.title).firstOrNull()?.name
            ?.takeIf { it.isNotBlank() } ?: song.artist
        val durationSec = (song.durationMs / 1000L).toInt().takeIf { it > 0 }
        val exact = lrcLib.getExact(
            trackName = song.title,
            artistName = primaryArtist,
            albumName = song.album.takeIf { it.isNotBlank() && !it.equals("Unknown Album", true) },
            durationSec = durationSec
        )
        var exactFallback: LrcLibRecord? = null
        when (exact) {
            is LrcLibLookupResult.Match -> {
                val latest = lyricsDao.getLyrics(song.stableSongKey)
                if (latest?.source == SOURCE_MANUAL) return LyricsFetchStatus.Ready
                if (LyricsMatcher.scoreCandidate(song, exact.record) != null) {
                    if (LyricsMatcher.hasValidSync(exact.record)) return persistRecord(song.stableSongKey, exact.record)
                    exactFallback = exact.record
                }
            }
            is LrcLibLookupResult.RateLimited -> return LyricsFetchStatus.RateLimited(exact.retryAfterMs)
            is LrcLibLookupResult.Offline -> return LyricsFetchStatus.Offline
            is LrcLibLookupResult.Timeout -> return LyricsFetchStatus.Timeout
            is LrcLibLookupResult.Malformed -> return LyricsFetchStatus.Malformed
            is LrcLibLookupResult.NotFound, is LrcLibLookupResult.Candidates -> Unit
        }

        val search = lrcLib.search(trackName = song.title, artistName = primaryArtist)
        return when (search) {
            is LrcLibLookupResult.Candidates -> {
                val best = LyricsMatcher.selectBest(song, search.records + listOfNotNull(exactFallback))
                if (best != null) {
                    val latest = lyricsDao.getLyrics(song.stableSongKey)
                    if (latest?.source == SOURCE_MANUAL) return LyricsFetchStatus.Ready
                    persistRecord(song.stableSongKey, best)
                } else {
                    cacheMiss(song.stableSongKey)
                    LyricsFetchStatus.NotFound
                }
            }
            is LrcLibLookupResult.NotFound -> {
                exactFallback?.let { return persistRecord(song.stableSongKey, it) }
                cacheMiss(song.stableSongKey)
                LyricsFetchStatus.NotFound
            }
            is LrcLibLookupResult.RateLimited -> exactFallback?.let { persistRecord(song.stableSongKey, it) } ?: LyricsFetchStatus.RateLimited(search.retryAfterMs)
            is LrcLibLookupResult.Offline -> exactFallback?.let { persistRecord(song.stableSongKey, it) } ?: LyricsFetchStatus.Offline
            is LrcLibLookupResult.Timeout -> exactFallback?.let { persistRecord(song.stableSongKey, it) } ?: LyricsFetchStatus.Timeout
            is LrcLibLookupResult.Malformed -> exactFallback?.let { persistRecord(song.stableSongKey, it) } ?: LyricsFetchStatus.Malformed
            is LrcLibLookupResult.Match -> LyricsMatcher.selectBest(song, listOfNotNull(search.record, exactFallback))?.let { persistRecord(song.stableSongKey, it) } ?: LyricsFetchStatus.NotFound
        }
    }

    private suspend fun persistRecord(songKey: String, record: LrcLibRecord, manual: Boolean = false): LyricsFetchStatus {
        val synced = record.syncedLyrics?.takeIf { LyricsMatcher.hasValidSync(record) }
        val plain = record.plainLyrics?.takeIf { it.isNotBlank() }
        val trackName = record.trackName ?: record.name.orEmpty()
        val artistName = record.artistName.orEmpty()
        if (record.instrumental && synced == null && plain == null) {
            saveLyrics(
                songKey = songKey,
                rawText = "",
                isLrc = false,
                source = if (manual) SOURCE_MANUAL else SOURCE_LRCLIB_INSTRUMENTAL,
                isInstrumental = true,
                matchedTrackName = trackName,
                matchedArtistName = artistName
            )
            return LyricsFetchStatus.Instrumental
        }
        val content = synced ?: plain
        if (content.isNullOrBlank()) {
            cacheMiss(songKey)
            return LyricsFetchStatus.NotFound
        }
        saveLyrics(
            songKey = songKey,
            rawText = content,
            isLrc = synced != null,
            source = if (manual) SOURCE_MANUAL else SOURCE_LRCLIB,
            isInstrumental = false,
            matchedTrackName = trackName,
            matchedArtistName = artistName
        )
        return LyricsFetchStatus.Ready
    }

    private suspend fun cacheMiss(songKey: String) {
        val existing = lyricsDao.getLyrics(songKey)
        if (existing?.source == SOURCE_MANUAL || existing?.rawText?.isNotBlank() == true) return
        lyricsDao.insertAutomaticLyrics(
            LyricsEntity(
                songKey = songKey,
                rawText = "",
                isSynced = false,
                offsetMs = 0L,
                parsedJson = "[]",
                lastUpdated = System.currentTimeMillis(),
                source = SOURCE_LRCLIB_MISS,
                isInstrumental = false,
                cachedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun toDomain(entity: LyricsEntity): Lyrics {
        val lines = if (entity.rawText.isNotBlank()) {
            LyricsParser.parse(entity.songKey, entity.rawText, entity.isSynced).lines
        } else runCatching {
            json.decodeFromString<List<SerializableLyricsLine>>(entity.parsedJson).map { sLine ->
                LyricsLine(
                    startMs = sLine.startMs,
                    endMs = sLine.endMs,
                    text = sLine.text,
                    words = sLine.words.map { LyricsWord(it.startMs, it.endMs, it.word) }
                )
            }
        }.getOrDefault(emptyList())

        return Lyrics(
            songKey = entity.songKey,
            rawText = entity.rawText,
            isSynced = entity.isSynced,
            offsetMs = entity.offsetMs,
            lines = lines,
            source = entity.source,
            isInstrumental = entity.isInstrumental,
            matchedTrackName = entity.matchedTrackName,
            matchedArtistName = entity.matchedArtistName
        )
    }

    companion object {
        const val SOURCE_MANUAL = "MANUAL"
        const val SOURCE_EMBEDDED = "EMBEDDED"
        const val SOURCE_LRCLIB = "LRCLIB"
        const val SOURCE_LRCLIB_INSTRUMENTAL = "LRCLIB_INSTRUMENTAL"
        const val SOURCE_LRCLIB_MISS = "LRCLIB_MISS"
        private const val MISS_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
