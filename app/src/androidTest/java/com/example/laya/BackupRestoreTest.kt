package com.example.laya

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.backup.BackupBookmark
import com.example.laya.data.local.backup.BackupLyrics
import com.example.laya.data.local.backup.BackupPlaylist
import com.example.laya.data.local.backup.BackupRestoreManager
import com.example.laya.data.local.backup.LayaBackupData
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.repository.LyricsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    @Test
    fun restoresListeningDataAndRetainsMissingPlaylistEntriesOnRepeatedImport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            runBlocking {
                val manager = BackupRestoreManager(context, database)
                val input = LayaBackupData(
                    playlists = listOf(BackupPlaylist("Test", true, listOf("missing-a", "missing-b"))),
                    lyrics = listOf(BackupLyrics("missing-a", "[00:01.00]Sample", true, -100, "[]")),
                    bookmarks = listOf(BackupBookmark("missing-b", 12_000))
                )
                manager.restore(input)
                manager.restore(input)
                val output = manager.snapshot()
                assertEquals(input, output.copy(exportedAt = input.exportedAt))
                val lyrics = LyricsRepository(database.lyricsDao())
                assertEquals(listOf("missing-a"), lyrics.searchLyrics("\"Sampl"))
                assertEquals(emptyList<String>(), lyrics.searchLyrics("missing"))
            }
        } finally {
            database.close()
        }
    }
}
