package com.example.laya

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.repository.OnlineDiscovery
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.QueueEngine
import com.example.laya.playback.service.Media3QueueProjection
import com.example.laya.playback.service.OnlineDataSource
import com.example.laya.playback.service.OnlineLoadErrorPolicy
import com.example.laya.playback.player.RecordingIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class OnlineAutoplaySmokeTest {
    @Test
    fun liveResonanceCatalogueTamilAndEnglishRecommendations() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = PreferenceManager(context)
        val repository = LayaMusicRepository(preferences, context)
        val database = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val settings = com.example.laya.data.local.preferences.RecommendationPreferences(context)
            assumeTrue(settings.read().personalizationEnabled)
            val music = com.example.laya.data.repository.MusicRepository(database.songDao(),
                com.example.laya.data.local.mediastore.MediaStoreScanner(context), preferences, database)
            val resonance = com.example.laya.recommendation.ResonanceRepository(database.resonanceDao(), database.playlistDao(), music, settings)
            val discovery = OnlineDiscovery(repository, OnlineLibraryRepository(database), resonance)
            for ((query, expectedLanguage) in listOf("Vaseegara" to "Tamil", "Shape of You Ed Sheeran" to "English")) {
                val seed = withTimeout(30_000) { repository.searchSongs(query, 1).getOrThrow().songs.first { song ->
                    song.catalogueLanguage.equals(expectedLanguage, ignoreCase = true)
                } }
                val start = android.os.SystemClock.elapsedRealtime()
                val suggestions = withTimeout(60_000) { discovery.recommend(seed, emptySet(), count = 20) }
                val elapsed = android.os.SystemClock.elapsedRealtime() - start
                val recordings = RecordingIndex(listOf(discovery.recording(seed)))
                assertTrue(suggestions.isNotEmpty())
                assertTrue(suggestions.all { recordings.add(discovery.recording(it)) })
                assertTrue(suggestions.all { repository.knownTraits(it).language.equals(expectedLanguage, true) || repository.knownTraits(it).language.isNullOrBlank() })
                val knownLanguage = suggestions.count { repository.knownTraits(it).language.equals(expectedLanguage, true) }
                println("RECOMMENDATION_AUDIT language=$expectedLanguage count=${suggestions.size} knownLanguage=$knownLanguage artists=${suggestions.map { it.artist }.distinct().size} albums=${suggestions.map { it.album }.distinct().size} elapsedMs=$elapsed")
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun liveCatalogueRecommendationsKeepLanguageAndAdvanceAfterNaturalEnd() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val seed = withTimeout(30_000) { repository.searchSongs("Vaseegara", 1).getOrThrow() }.songs.first()
        val database = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val settings = com.example.laya.data.local.preferences.RecommendationPreferences(context)
            assumeTrue(settings.read().personalizationEnabled)
            val music = com.example.laya.data.repository.MusicRepository(database.songDao(),
                com.example.laya.data.local.mediastore.MediaStoreScanner(context), PreferenceManager(context), database)
            val resonance = com.example.laya.recommendation.ResonanceRepository(database.resonanceDao(), database.playlistDao(), music, settings)
            val discovery = OnlineDiscovery(repository, OnlineLibraryRepository(database), resonance)
            val candidates = withTimeout(30_000) { discovery.recommend(seed, emptySet(), count = 5) }
            assertTrue(candidates.size >= 3)
            assertTrue(candidates.all { resonance.explainTrack(it.stableSongKey) != null })
            val language = repository.trackTraits(seed).language
            assertTrue(!language.isNullOrBlank())
            assertTrue(candidates.all {
                repository.knownTraits(it).language.let { known -> known.isNullOrBlank() || known.equals(language, ignoreCase = true) }
            })
            val recordings = RecordingIndex(listOf(discovery.recording(seed)))
            assertTrue(candidates.all { recordings.add(discovery.recording(it)) })
            val known = (listOf(seed) + candidates).associateBy(Song::stableSongKey)
            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { OnlineDataSource(context, repository) })
                        .setLoadErrorHandlingPolicy(OnlineLoadErrorPolicy())).build().apply { volume = 0f }
                val projection = Media3QueueProjection(player) { items ->
                    items.map { item ->
                        MediaItem.Builder().setMediaId(item.queueItemId)
                            .setUri(Uri.parse(known.getValue(item.trackKey).contentUri)).build()
                    }
                }
                val queue = QueueEngine(
                    scope = this, dispatcher = Dispatchers.Main.immediate, onlineAutoplay = true,
                    autoplayProvider = AutoplayProvider { _, _, _ -> candidates.map(Song::stableSongKey) }
                )
                val playerScope = this
                player.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || mediaItem == null) return
                        playerScope.launch {
                            queue.onPlayerTransition(mediaItem.mediaId) { player.currentMediaItem?.mediaId == mediaItem.mediaId }
                        }
                    }
                })
                queue.attachProjection(projection)
                try {
                    queue.setAutoplayEnabled(true)
                    queue.setSingleTrack(seed.stableSongKey)
                    withTimeout(20_000) { queue.awaitAutoplay() }
                    assertTrue(player.mediaItemCount > 3)
                    val played = mutableSetOf<String?>()
                    repeat(3) {
                        withTimeout(40_000) {
                            while (player.playbackState != Player.STATE_READY || !player.isPlaying) {
                                check(player.playerError == null) { "Unable to start queued playback" }
                                delay(100)
                            }
                        }
                        val previous = player.currentMediaItem?.mediaId
                        assertTrue(played.add(previous))
                        assertTrue(player.duration > 1_000)
                        player.seekTo(player.duration - 450L)
                        withTimeout(40_000) {
                            while (player.currentMediaItem?.mediaId == previous || !player.isPlaying ||
                                player.currentPosition < 500L || queue.snapshot.value.currentItem?.queueItemId != player.currentMediaItem?.mediaId
                            ) {
                                check(player.playerError == null) { "Recommendation playback failed" }
                                delay(100)
                            }
                        }
                        assertNotEquals(previous, player.currentMediaItem?.mediaId)
                    }
                } finally {
                    projection.close()
                    queue.detachProjection(projection)
                    player.release()
                }
            }
        } finally {
            database.close()
        }
    }
}
