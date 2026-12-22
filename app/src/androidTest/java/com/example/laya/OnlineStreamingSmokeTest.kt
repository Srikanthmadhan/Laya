package com.example.laya

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.StreamUnavailable
import com.example.laya.playback.service.OnlineDataSource
import com.example.laya.playback.service.OnlineLoadErrorPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class OnlineStreamingSmokeTest {
    @Test
    fun collaborationCreditsResolveDistinctLiveArtistProfiles() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val page = withTimeout(35_000) { repository.searchSongs("Munbe Vaa Shreya Ghoshal", 1).getOrThrow() }
        val song = page.songs.first { it.title.equals("Munbe Vaa", ignoreCase = true) }
        val credits = withTimeout(35_000) { repository.artistCredits(song) }.filter { it.id != null }
        assertTrue("Expected distinct credited artist identities", credits.map { it.id }.distinct().size >= 2)
        val selected = credits.first { it.id != credits.first().id }
        for (credit in listOf(selected, credits.first(), selected)) {
            val profile = withTimeout(35_000) { repository.artistProfile(credit.id, credit.name, song.stableSongKey).getOrThrow() }
            assertEquals(credit.id, profile.artist.id)
            assertTrue(profile.artist.name.isNotBlank())
        }
    }

    @Test
    fun lossOfInternetProducesRetryableFailure() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkUnavailable") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = OnlineDataSource(context, LayaMusicRepository(PreferenceManager(context), context))
        try {
            val failure = runCatching {
                source.open(DataSpec(Uri.parse("laya-online://jiosaavn/network-test")))
            }.exceptionOrNull()
            assertTrue(failure is StreamUnavailable && failure.retryable)
        } finally {
            source.close()
        }
    }

    @Test
    fun exactTamilHindiAndEnglishRecordingsOpenAtNonzeroByteOffsets() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val fixtures = listOf(
            Triple("Vaseegara Bombay Jayashri", "Vaseegara", "Bombay"),
            Triple("Tum Hi Ho Arijit Singh", "Tum Hi Ho", "Arijit Singh"),
            Triple("Blinding Lights The Weeknd", "Blinding Lights", "The Weeknd")
        )
        for ((query, title, artist) in fixtures) {
            val result = repository.searchSongs(query, 1).getOrThrow()
            val song = result.songs.firstOrNull {
                it.isAvailable && it.title.equals(title, ignoreCase = true) && it.artist.contains(artist, ignoreCase = true)
            } ?: error("Exact recording not found for $title")
            val source = OnlineDataSource(context, repository)
            try {
                val data = DataSpec.Builder().setUri(song.contentUri).setPosition(120_000).setLength(1024).build()
                source.open(data)
                val range = source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
                    ?.value?.firstOrNull().orEmpty()
                assertTrue("Expected a partial range for $title", range.startsWith("bytes 120000-"))
                assertTrue("Expected bytes for $title", source.read(ByteArray(32), 0, 32) > 0)
            } finally {
                source.close()
            }
        }
    }

    @Test
    fun realSearchAndAuthorizedStreamPlayAndSeek() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val page = withTimeout(35_000) { repository.searchSongs("Vaseegara", 1).getOrThrow() }
        assertTrue(page.songs.isNotEmpty())
        assertTrue(page.songs.all { it.isOnline && it.streamUrl == null })
        val song = page.songs.first()
        val player = withContext(Dispatchers.Main) {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { OnlineDataSource(context, repository) })
                    .setLoadErrorHandlingPolicy(OnlineLoadErrorPolicy()))
                .build().apply {
                    volume = 0f
                    setMediaItem(MediaItem.fromUri(Uri.parse(song.contentUri)))
                    prepare()
                    play()
                }
        }
        try {
            withTimeout(55_000) {
                while (withContext(Dispatchers.Main) { player.currentPosition < 750 }) {
                    check(withContext(Dispatchers.Main) { player.playerError == null }) { "Native stream failed" }
                    delay(150)
                }
            }
            val target = withContext(Dispatchers.Main) {
                assertEquals(Player.STATE_READY, player.playbackState)
                val position = player.duration / 2
                assertTrue(position > 10_000)
                player.seekTo(position)
                position
            }
            withTimeout(45_000) {
                while (withContext(Dispatchers.Main) { player.currentPosition < target + 750 }) {
                    check(withContext(Dispatchers.Main) { player.playerError == null }) { "Native seek failed" }
                    delay(150)
                }
            }
            withContext(Dispatchers.Main) {
                player.pause()
                assertTrue(!player.playWhenReady)
            }
            assertTrue(repository.confirmedBitrates.value[song.stableSongKey.substringAfter(':')] != null)
        } finally {
            withContext(Dispatchers.Main) { player.release() }
        }
    }
}
