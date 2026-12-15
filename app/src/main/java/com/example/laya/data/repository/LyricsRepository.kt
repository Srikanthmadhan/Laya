package com.example.laya.data.repository

import com.example.laya.data.local.db.dao.LyricsDao
import com.example.laya.data.local.db.entity.LyricsEntity
import com.example.laya.domain.model.Lyrics
import com.example.laya.domain.model.LyricsLine
import com.example.laya.domain.model.LyricsWord
import com.example.laya.ui.lyrics.LyricsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

@Singleton
class LyricsRepository @Inject constructor(
    private val lyricsDao: LyricsDao
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val searchToken = Regex("[\\p{L}\\p{M}\\p{N}]+")

    fun getLyricsFlow(songKey: String): Flow<Lyrics?> =
        lyricsDao.getLyricsFlow(songKey).map { entity ->
            entity?.let { toDomain(it) }
        }

    suspend fun getLyrics(songKey: String): Lyrics? = withContext(Dispatchers.IO) {
        lyricsDao.getLyrics(songKey)?.let { toDomain(it) }
    }

    suspend fun saveLyrics(songKey: String, rawText: String, isLrc: Boolean, manualOffsetMs: Long = 0L) =
        withContext(Dispatchers.IO) {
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
                parsedJson = linesJson
            )
            lyricsDao.insertLyrics(entity)
        }

    suspend fun updateOffset(songKey: String, offsetMs: Long) = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyrics(songKey) ?: return@withContext
        lyricsDao.insertLyrics(existing.copy(offsetMs = offsetMs))
    }

    suspend fun deleteLyrics(songKey: String) = withContext(Dispatchers.IO) {
        lyricsDao.deleteLyrics(songKey)
    }

    suspend fun searchLyrics(query: String): List<String> = withContext(Dispatchers.IO) {
        val tokens = searchToken.findAll(query).map { it.value }.toList()
        if (tokens.isEmpty()) return@withContext emptyList()
        val phrase = tokens.joinToString(" ", prefix = "\"", postfix = "*\"")
        lyricsDao.searchLyricsFts(phrase)
    }

    private fun toDomain(entity: LyricsEntity): Lyrics {
        val lines = runCatching {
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
            lines = lines
        )
    }
}
