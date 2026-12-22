package com.example.laya.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.dao.BookmarkDao
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.LyricsDao
import com.example.laya.data.local.db.dao.MissingArtworkDao
import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.QueueDao
import com.example.laya.data.local.db.dao.ResonanceDao
import com.example.laya.data.local.db.dao.SongDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE queue_items RENAME TO legacy_queue_items")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS queue_items (
                    queueItemId TEXT NOT NULL PRIMARY KEY,
                    trackKey TEXT NOT NULL,
                    origin TEXT NOT NULL,
                    position INTEGER NOT NULL
                )
            """.trimIndent())
            db.query("SELECT id, songKey, layer FROM legacy_queue_items ORDER BY layer, position, id").use { rows ->
                db.compileStatement(
                    "INSERT INTO queue_items (queueItemId, trackKey, origin, position) VALUES (?, ?, ?, ?)"
                ).use { insert ->
                    var position = 0L
                    while (rows.moveToNext()) {
                        insert.bindString(1, "legacy-${rows.getLong(0)}")
                        insert.bindString(2, rows.getString(1))
                        insert.bindString(3, if (rows.getInt(2) == 0) "USER" else "CONTEXT")
                        insert.bindLong(4, position++)
                        insert.executeInsert()
                    }
                }
            }
            db.execSQL("DROP TABLE legacy_queue_items")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS queue_state (
                    id INTEGER NOT NULL PRIMARY KEY,
                    currentIndex INTEGER NOT NULL,
                    positionMs INTEGER NOT NULL,
                    isShuffle INTEGER NOT NULL,
                    repeatMode TEXT NOT NULL,
                    isAutoplay INTEGER NOT NULL,
                    contextSourceTitle TEXT NOT NULL
                )
            """.trimIndent())
            db.execSQL("""
                INSERT INTO queue_state (id, currentIndex, positionMs, isShuffle, repeatMode, isAutoplay, contextSourceTitle)
                SELECT 1, 0, 0, 0, 'OFF', 1, '' WHERE EXISTS (SELECT 1 FROM queue_items)
            """.trimIndent())
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS missing_artwork (
                    trackKey TEXT NOT NULL PRIMARY KEY
                )
            """.trimIndent())
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE songs ADD COLUMN isAvailable INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE queue_items ADD COLUMN originalContextOrder INTEGER")
            db.execSQL("ALTER TABLE queue_state ADD COLUMN contextTrackKeys TEXT")
            db.execSQL("""
                CREATE TABLE playlist_songs_new (
                    playlistId INTEGER NOT NULL,
                    songKey TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    PRIMARY KEY (playlistId, songKey),
                    FOREIGN KEY (playlistId) REFERENCES playlists (id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("""
                INSERT INTO playlist_songs_new (playlistId, songKey, position)
                SELECT playlist_songs.playlistId, songKey, position
                FROM playlist_songs INNER JOIN playlists ON playlists.id = playlist_songs.playlistId
            """.trimIndent())
            db.execSQL("DROP TABLE playlist_songs")
            db.execSQL("ALTER TABLE playlist_songs_new RENAME TO playlist_songs")
            db.execSQL("CREATE INDEX index_playlist_songs_playlistId ON playlist_songs (playlistId)")
            db.execSQL("CREATE INDEX index_playlist_songs_songKey ON playlist_songs (songKey)")
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS online_state (name TEXT NOT NULL PRIMARY KEY, payload TEXT NOT NULL)")
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS online_hours (
                    day TEXT NOT NULL,
                    hour INTEGER NOT NULL,
                    trackKey TEXT NOT NULL,
                    listenedMs INTEGER NOT NULL,
                    estimatedBytes INTEGER NOT NULL,
                    plays INTEGER NOT NULL,
                    skips INTEGER NOT NULL,
                    completions INTEGER NOT NULL,
                    sessions INTEGER NOT NULL,
                    completionPercentTotal INTEGER NOT NULL,
                    recommendedStarts INTEGER NOT NULL,
                    recommendedPlays INTEGER NOT NULL,
                    recommendedSkips INTEGER NOT NULL,
                    recommendedCompletions INTEGER NOT NULL,
                    recommendedFavourites INTEGER NOT NULL,
                    PRIMARY KEY (day, hour, trackKey)
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX index_online_hours_trackKey ON online_hours (trackKey)")
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS resonance_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    songKey TEXT NOT NULL,
                    source TEXT NOT NULL,
                    transport TEXT NOT NULL,
                    sessionId TEXT NOT NULL,
                    timestampMs INTEGER NOT NULL,
                    activePlaybackMs INTEGER NOT NULL,
                    totalDurationMs INTEGER NOT NULL,
                    completionRatio REAL NOT NULL,
                    outcome TEXT NOT NULL,
                    impression INTEGER NOT NULL,
                    recommendedOrigin TEXT NOT NULL,
                    favourite INTEGER NOT NULL,
                    playlistAdd INTEGER NOT NULL,
                    voluntaryReplay INTEGER NOT NULL,
                    notInterested INTEGER NOT NULL,
                    reward REAL NOT NULL,
                    policyVersion TEXT NOT NULL,
                    propensity REAL NOT NULL,
                    dedupeKey TEXT NOT NULL
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS index_resonance_events_songKey ON resonance_events (songKey)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_resonance_events_timestampMs ON resonance_events (timestampMs)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_resonance_events_dedupeKey ON resonance_events (dedupeKey)")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS resonance_bandit_state (
                    id INTEGER NOT NULL PRIMARY KEY,
                    policyVersion TEXT NOT NULL,
                    dimension INTEGER NOT NULL,
                    invAMatrixJson TEXT NOT NULL,
                    bVectorJson TEXT NOT NULL,
                    updatesCount INTEGER NOT NULL,
                    updatedAtMs INTEGER NOT NULL
                )
            """.trimIndent())
            db.execSQL("ALTER TABLE lyrics ADD COLUMN source TEXT NOT NULL DEFAULT 'MANUAL'")
            db.execSQL("ALTER TABLE lyrics ADD COLUMN isInstrumental INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE lyrics ADD COLUMN cachedAtMs INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE lyrics ADD COLUMN matchedTrackName TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE lyrics ADD COLUMN matchedArtistName TEXT NOT NULL DEFAULT ''")
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE online_hours ADD COLUMN streamedMs INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE online_hours ADD COLUMN downloadedMs INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE play_events ADD COLUMN listeningIntervals TEXT")
        }
    }

    @Provides
    @Singleton
    fun provideLayaDatabase(@ApplicationContext context: Context): LayaDatabase {
        return Room.databaseBuilder(
            context,
            LayaDatabase::class.java,
            "laya_music.db"
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build()
    }

    @Provides
    fun provideSongDao(database: LayaDatabase): SongDao = database.songDao()

    @Provides
    fun providePlaylistDao(database: LayaDatabase): PlaylistDao = database.playlistDao()

    @Provides
    fun provideLyricsDao(database: LayaDatabase): LyricsDao = database.lyricsDao()

    @Provides
    fun provideInsightsDao(database: LayaDatabase): InsightsDao = database.insightsDao()

    @Provides
    fun provideQueueDao(database: LayaDatabase): QueueDao = database.queueDao()

    @Provides
    fun provideBookmarkDao(database: LayaDatabase): BookmarkDao = database.bookmarkDao()

    @Provides
    fun provideMissingArtworkDao(database: LayaDatabase): MissingArtworkDao = database.missingArtworkDao()

    @Provides
    fun provideResonanceDao(database: LayaDatabase): ResonanceDao = database.resonanceDao()
}
