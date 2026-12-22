package com.example.laya

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.di.DatabaseModule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LayaMigrationTest {
    @Test
    fun existingVersionsRetainUserDataAndRemoveOnlyInvalidPlaylistOwners() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        for (version in 1..7) {
            val schema = instrumentation.context.assets
                .open("com.example.laya.data.local.db.LayaDatabase/${if (version >= 4) version else 3}.json")
                .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
            val name = "migration-$version-${UUID.randomUUID()}.db"
            val path = context.getDatabasePath(name)
            check(path.parentFile!!.isDirectory || path.parentFile!!.mkdirs())
            try {
                SQLiteDatabase.openOrCreateDatabase(path, null).use { legacy ->
                    createLegacySchema(legacy, schema, version)
                    legacy.execSQL("""
                        INSERT INTO songs (
                            id, mediaStoreId, stableSongKey, title, artist, artistId, album, albumId,
                            durationMs, path, contentUri, dateAdded, size, trackNumber, year, genre,
                            mimeType, isLiked, isOnline, streamUrl, artworkUri, playCount,
                            lastPlayedTime, lyricsSyncOffsetMs, isHidden
                        ) VALUES (
                            1, 0, 'track', 'Song', 'Artist', 0, 'Album', 0, 1234, '/download.m4a',
                            'file:///download.m4a', 1, 123, 0, 0, 'Downloaded', 'audio/mp4',
                            1, 0, NULL, NULL, 3, 10, 100, 1
                        )
                    """.trimIndent())
                    legacy.execSQL("INSERT INTO playlists VALUES (1, 'List', 0, 0, NULL, NULL, 0)")
                    legacy.execSQL("INSERT INTO playlist_songs VALUES (1, 'track', 0)")
                    if (version < 4) legacy.execSQL("INSERT INTO playlist_songs VALUES (99, 'track', 0)")
                    legacy.execSQL("INSERT INTO lyrics VALUES ('track', 'Manually added lyrics', 0, 100, '[]', 0" + if (version >= 7) ", 'MANUAL', 0, 0, '', '')" else ")")
                    legacy.execSQL("INSERT INTO play_events (id, songKey, songTitle, artist, startTimeMs, listenedMs, durationMs, isCompleted, isSkipped, isOnline) VALUES (1, 'track', 'Song', 'Artist', 1000, 900, 1234, 1, 0, 0)")
                    if (version >= 5) {
                        legacy.execSQL("""INSERT INTO online_state VALUES ('library', '{"listening":[{"day":"2026-12-01","key":"jiosaavn:archive","listenedMs":60000}]}')""")
                    }
                    if (version >= 6) {
                        legacy.execSQL("""
                            INSERT INTO online_hours (
                                day, hour, trackKey, listenedMs, estimatedBytes, plays, skips,
                                completions, sessions, completionPercentTotal, recommendedStarts,
                                recommendedPlays, recommendedSkips, recommendedCompletions, recommendedFavourites
                            ) VALUES ('2026-12-01', 12, 'jiosaavn:archive', 60000, 960000, 1, 0, 1, 1, 100, 0, 0, 0, 0, 0)
                        """.trimIndent())
                    }
                    if (version == 1) {
                        legacy.execSQL("""
                            INSERT INTO queue_items VALUES
                            (1, 'track', 'Song', 'Artist', 'Album', 1234, 'file:///download.m4a', NULL, 0, NULL, 0, 0)
                        """.trimIndent())
                    } else if (version < 4) {
                        legacy.execSQL("INSERT INTO queue_items VALUES ('entry', 'track', 'USER', 0)")
                        legacy.execSQL("INSERT INTO queue_state VALUES (1, 0, 900, 0, 'OFF', 0, 'List')")
                    } else {
                        legacy.execSQL("INSERT INTO queue_items VALUES ('entry', 'track', 'USER', 0, NULL)")
                        legacy.execSQL("INSERT INTO queue_state VALUES (1, 0, 900, 0, 'OFF', 0, 'List', NULL)")
                    }
                }

                val migrated = Room.databaseBuilder(context, LayaDatabase::class.java, name)
                    .addMigrations(
                        DatabaseModule.MIGRATION_1_2, DatabaseModule.MIGRATION_2_3,
                        DatabaseModule.MIGRATION_3_4, DatabaseModule.MIGRATION_4_5,
                        DatabaseModule.MIGRATION_5_6, DatabaseModule.MIGRATION_6_7, DatabaseModule.MIGRATION_7_8
                    )
                    .build()
                try {
                    val online = migrated.onlineStateDao().read("library")
                    if (version >= 5) assertTrue(online.orEmpty().contains("60000")) else assertEquals(null, online)
                    if (version >= 6) assertEquals(1, migrated.onlineActivityDao().daily().size) else assertTrue(migrated.onlineActivityDao().daily().isEmpty())
                    assertTrue(migrated.resonanceDao().getAllEventsChronological().isEmpty())
                    assertEquals("MANUAL", migrated.lyricsDao().getLyrics("track")?.source)
                    val song = migrated.songDao().getSongByKey("track")!!
                    assertTrue(song.isLiked)
                    assertTrue(song.isHidden)
                    assertTrue(song.isAvailable)
                    assertEquals("Downloaded", song.genre)
                    assertEquals(3, song.playCount)
                    assertEquals(100L, song.lyricsSyncOffsetMs)
                    assertEquals("Manually added lyrics", migrated.lyricsDao().getLyrics("track")?.rawText)
                    assertEquals(900L, migrated.insightsDao().getTotalListenedMs())
                    assertEquals("track", migrated.queueDao().getQueueItems().single().trackKey)
                    assertEquals(if (version == 1) 0L else 900L, migrated.queueDao().getQueueState()?.positionMs)
                    assertEquals(0, migrated.playlistDao().getSongCount(99))
                    assertEquals("track", migrated.playlistDao().getPlaylistSongs(1).first().single().stableSongKey)
                    migrated.playlistDao().appendSong(1, "track")
                    assertEquals(1, migrated.playlistDao().getSongCount(1))
                    migrated.playlistDao().deletePlaylist(1)
                    assertEquals(0, migrated.playlistDao().getSongCount(1))
                } finally {
                    migrated.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    private fun createLegacySchema(db: SQLiteDatabase, schema: JSONObject, version: Int) {
        val entities = schema.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entry = entities.getJSONObject(index)
            val table = entry.getString("tableName")
            if (version < 3 && table == "missing_artwork") continue
            if (version < 5 && table == "online_state") continue
            if (version < 6 && table == "online_hours") continue
            if (version < 7 && table in setOf("resonance_events", "resonance_bandit_state")) continue
            if (version == 1 && table in setOf("queue_items", "queue_state")) continue

            db.execSQL(entry.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entry.optJSONArray("indices")
            for (indexNumber in 0 until (indices?.length() ?: 0)) {
                val sql = indices!!.getJSONObject(indexNumber).getString("createSql")
                db.execSQL(sql.replace("\${TABLE_NAME}", table))
            }
            val triggers = entry.optJSONArray("contentSyncTriggers")
            for (triggerNumber in 0 until (triggers?.length() ?: 0)) {
                db.execSQL(triggers!!.getString(triggerNumber))
            }
        }
        if (version == 1) {
            // Version 1 columns and index come from QueueItemEntity at 47889b4.
            db.execSQL("""
                CREATE TABLE queue_items (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, songKey TEXT NOT NULL,
                    title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL,
                    durationMs INTEGER NOT NULL, contentUri TEXT NOT NULL, artworkUri TEXT,
                    isOnline INTEGER NOT NULL, streamUrl TEXT, layer INTEGER NOT NULL, position INTEGER NOT NULL
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX index_queue_items_layer_position ON queue_items (layer, position)")
        }
        db.version = version
    }
}
