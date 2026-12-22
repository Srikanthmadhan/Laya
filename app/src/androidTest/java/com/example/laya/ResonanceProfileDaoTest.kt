package com.example.laya

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ResonanceProfileDaoTest {
    @Test
    fun aggregateRetainsOldHistoryAndIgnoresFailure() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LayaDatabase::class.java).build()
        try {
            val now = 1_765_000_000_000L
            val dao = db.resonanceDao()
            fun event(key: String, age: Int, reward: Float, outcome: String, source: String = "OFFLINE") =
                ResonanceEventEntity(songKey = key, source = source, transport = "LOCAL", sessionId = "fixture",
                    timestampMs = now - age * 86_400_000L, activePlaybackMs = 60_000L, totalDurationMs = 240_000L,
                    completionRatio = .25f, outcome = outcome, impression = false, recommendedOrigin = "MANUAL",
                    favourite = false, playlistAdd = false, voluntaryReplay = false, notInterested = false,
                    reward = reward, policyVersion = "fixture", propensity = 1f, dedupeKey = "$key:$age:$source")
            dao.insertEvent(event("old", 500, 3f, "COMPLETED"))
            dao.insertEvent(event("new", 1, 3f, "COMPLETED"))
            dao.insertEvent(event("error", 1, -5f, "FAILURE"))
            dao.insertEvent(event("online", 1, 3f, "COMPLETED", "ONLINE"))
            val weights = dao.getProfileWeights("OFFLINE", now - 7 * 86_400_000L, now - 90 * 86_400_000L, now)
                .associate { it.songKey to it.weight }
            assertEquals(setOf("old", "new"), weights.keys)
            assertTrue(weights.getValue("old") > 0f && weights.getValue("new") > weights.getValue("old"))
            assertEquals(4, dao.getAllEventsChronological().size)
        } finally { db.close() }
    }
    @Test
    fun offlineRepositoryUsesGraphForColdStartAndLearnsVerifiedFeedback() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        val prefs = com.example.laya.data.local.preferences.RecommendationPreferences(context)
        org.junit.Assume.assumeTrue(prefs.read().personalizationEnabled)
        try {
            val music = com.example.laya.data.repository.MusicRepository(db.songDao(),
                com.example.laya.data.local.mediastore.MediaStoreScanner(context),
                com.example.laya.data.local.preferences.PreferenceManager(context), db)
            val repository = com.example.laya.recommendation.ResonanceRepository(db.resonanceDao(), db.playlistDao(), music, prefs)
            val tracks = (0..40).map { index -> com.example.laya.domain.model.Song(
                title = "Graph fixture $index", artist = "Graph artist ${index % 8}", album = "Graph album ${index % 12}",
                genre = "Melody", durationMs = 200_000L, storedKey = "graph-fixture-$index") }
            db.songDao().insertSongs(tracks.map { com.example.laya.data.local.db.entity.SongEntity.fromDomain(it) })
            val seed = tracks.first()
            val first = repository.recommendOffline(seed, emptySet(), emptyList(), 8)
            assertEquals(8, first.size)
            assertTrue(first.all { repository.explainTrack(it.song.stableSongKey) != null })
            repository.recordExplicitFeedback(tracks[12], favourite = true)
            val later = repository.recommendOffline(seed, emptySet(), listOf(seed.stableSongKey), 8)
            assertEquals(8, later.size)
            assertTrue(later.map { it.song.stableSongKey } != first.map { it.song.stableSongKey })
            assertEquals(1, db.resonanceDao().getAllEventsChronological().size)
            assertEquals(5f, db.resonanceDao().getAllEventsChronological().single().reward, 0f)
        } finally {
            db.close()
        }
    }
}
