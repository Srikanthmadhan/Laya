package com.example.laya

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import com.example.laya.playback.download.DownloadEnqueueOutcome
import com.example.laya.playback.download.LayaDownloadManager
import com.example.laya.playback.service.OnlineDataSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OfflineDownloadPlaybackTest {

    @Test
    fun downloadedTrackPlaysWithoutInternetAndDoesNotDuplicateLocalLibrary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        val prefs = PreferenceManager(context)
        val onlineLib = OnlineLibraryRepository(db)
        val repo = LayaMusicRepository(prefs, context)
        val manager = LayaDownloadManager(context, db, prefs, onlineLib)
        try {

            val trackKey = "jiosaavn:testdl900"
            val song = Song(
                title = "Offline Verification Track",
                artist = "Test Artist",
                album = "Test Album",
                durationMs = 120_000L,
                isOnline = true,
                storedKey = trackKey,
                contentUri = "laya-online://jiosaavn/testdl900"
            )

            // Pre-populate downloaded file in private app storage (outside MediaStore)
            val targetFile = File(manager.downloadsDir(), "testdl900.m4a")
            val payloadBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00)
            targetFile.writeBytes(payloadBytes)

            assertEquals(DownloadEnqueueOutcome.ENQUEUED, manager.enqueueSong(song))
            manager.markCompleted(trackKey, targetFile.absolutePath, null, payloadBytes.size.toLong(), 320)

            // Duplicate download attempt must be rejected
            assertEquals(DownloadEnqueueOutcome.ALREADY_DOWNLOADED, manager.enqueueSong(song))
            // Local MediaStore song table must have 0 duplicate rows created by online downloads
            assertEquals(0, db.songDao().getAllLocalSongs().size)

            // OnlineDataSource must read directly from local downloaded file even without network
            val ds = OnlineDataSource(context, repo, manager)
            val openedLength = ds.open(DataSpec(Uri.parse("laya-online://jiosaavn/testdl900")))
            assertEquals(payloadBytes.size.toLong(), openedLength)
            val buffer = ByteArray(payloadBytes.size)
            val read = ds.read(buffer, 0, buffer.size)
            assertEquals(payloadBytes.size, read)
            assertArrayEquals(payloadBytes, buffer)
            ds.close()

            // Deleting download removes file and store entry and cancels any scheduled WorkManager job
            manager.deleteDownload(trackKey)
            assertNull(manager.localAudioFileForKey(trackKey))
            assertTrue(!targetFile.exists())
        } finally {
            manager.shutdown()
            db.close()
        }
    }
}
