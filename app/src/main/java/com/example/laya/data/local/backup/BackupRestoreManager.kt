package com.example.laya.data.local.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.BookmarkEntity
import com.example.laya.data.local.db.entity.LyricsEntity
import com.example.laya.data.local.db.entity.PlaylistEntity
import com.example.laya.data.local.db.entity.PlaylistSongCrossRef
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class LayaBackupData(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val likedSongKeys: List<String> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val lyrics: List<BackupLyrics> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList()
)

@Serializable
data class BackupPlaylist(
    val name: String,
    val isPinned: Boolean,
    val songKeys: List<String>
)

@Serializable
data class BackupLyrics(
    val songKey: String,
    val rawText: String,
    val isSynced: Boolean,
    val offsetMs: Long,
    val parsedJson: String
)

@Serializable
data class BackupBookmark(
    val songKey: String,
    val positionMs: Long
)

@Singleton
class BackupRestoreManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LayaDatabase
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    suspend fun exportBackup(uri: Uri): Result<Unit> = backupOperation {
        val serialized = json.encodeToString(snapshot())
        val output = checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) {
            "Could not open output stream"
        }
        output.bufferedWriter().use { it.write(serialized) }
    }

    suspend fun importBackup(uri: Uri): Result<Unit> = backupOperation {
        val input = checkNotNull(context.contentResolver.openInputStream(uri)) {
            "Could not open input stream"
        }
        val backup = input.bufferedReader().use { json.decodeFromString<LayaBackupData>(it.readText()) }
        restore(backup)
    }

    internal suspend fun snapshot(): LayaBackupData = database.withTransaction {
        val playlistDao = database.playlistDao()
        LayaBackupData(
            likedSongKeys = database.songDao().getAllLikedKeys(),
            playlists = playlistDao.getAllPlaylists().first().map { playlist ->
                BackupPlaylist(playlist.name, playlist.isPinned, playlistDao.getPlaylistSongKeys(playlist.id))
            },
            lyrics = database.lyricsDao().getAllLyrics().map {
                BackupLyrics(it.songKey, it.rawText, it.isSynced, it.offsetMs, it.parsedJson)
            },
            bookmarks = database.bookmarkDao().getAllBookmarks().map {
                BackupBookmark(it.songKey, it.positionMs)
            }
        )
    }

    internal suspend fun restore(backup: LayaBackupData) = database.withTransaction {
        require(backup.version == 1) { "Unsupported backup version" }
        val songDao = database.songDao()
        val playlistDao = database.playlistDao()
        val existingPlaylists = playlistDao.getAllPlaylists().first().map {
            BackupPlaylist(it.name, it.isPinned, playlistDao.getPlaylistSongKeys(it.id))
        }.toMutableSet()
        for (key in backup.likedSongKeys) {
            songDao.updateLikeStatus(key, true)
        }
        for (playlist in backup.playlists) {
            val normalized = playlist.copy(songKeys = playlist.songKeys.distinct())
            if (!existingPlaylists.add(normalized)) continue
            val id = playlistDao.insertPlaylist(PlaylistEntity(name = playlist.name, isPinned = playlist.isPinned))
            playlistDao.addSongsToPlaylist(normalized.songKeys.mapIndexed { index, key ->
                PlaylistSongCrossRef(id, key, index)
            })
        }
        for (lyrics in backup.lyrics) {
            database.lyricsDao().insertLyrics(
                LyricsEntity(lyrics.songKey, lyrics.rawText, lyrics.isSynced, lyrics.offsetMs, lyrics.parsedJson)
            )
        }
        for (bookmark in backup.bookmarks) {
            database.bookmarkDao().saveBookmark(BookmarkEntity(bookmark.songKey, bookmark.positionMs))
        }
    }

    private suspend fun backupOperation(block: suspend () -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}
