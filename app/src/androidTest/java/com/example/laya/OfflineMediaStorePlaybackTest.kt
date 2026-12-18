package com.example.laya

import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.repository.MusicRepository
import com.example.laya.playback.player.LayaPlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class OfflineMediaStorePlaybackTest {
    @Test
    fun publishedLocalAudioIsDiscoveredPlayedAndRemoved() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val filename = "Laya scan fixture ${System.nanoTime()}.wav"
        val uri = checkNotNull(resolver.insert(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Laya Test")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        ))
        var deleted = false
        var failure: Throwable? = null
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(testWave()) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var repository: MusicRepository
                lateinit var player: LayaPlayerManager
                scenario.onActivity {
                    repository = it.musicRepository
                    player = it.playerManager
                }
                // Complete the initial scan before publishing so discovery depends on the observer.
                delay(800)
                repository.rescanLibrary()
                assertFalse(repository.getAllSongs().first().any { it.contentUri == uri.toString() })
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)

                val song = withTimeout(20_000) {
                    repository.getAllSongs().first { songs -> songs.any { it.contentUri == uri.toString() } }
                        .first { it.contentUri == uri.toString() }
                }
                assertFalse(song.isOnline)
                withContext(Dispatchers.Main) { player.playSong(song) }
                try {
                    withTimeout(20_000) {
                        while (player.currentSong.value?.stableSongKey != song.stableSongKey ||
                            !player.isPlaying.value || player.currentPositionMs.value < 750L
                        ) delay(100)
                    }
                } finally {
                    withContext(Dispatchers.Main) { player.pausePlayback() }
                }
                check(resolver.delete(uri, null, null) == 1) { "The published audio fixture was not deleted" }
                deleted = true
                withTimeout(20_000) {
                    repository.getAllSongs().first { songs -> songs.none { it.contentUri == uri.toString() } }
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            if (!deleted) {
                try {
                    resolver.delete(uri, null, null)
                } catch (cleanup: SecurityException) {
                    failure?.addSuppressed(cleanup) ?: throw cleanup
                }
            }
        }
    }

    private fun testWave(): ByteArray {
        val rate = 8_000
        val samples = rate * 32
        return ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
            putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
            repeat(samples) { sample -> putShort((sin(sample * 2.0 * Math.PI * 440 / rate) * 700).toInt().toShort()) }
        }.array()
    }
}
