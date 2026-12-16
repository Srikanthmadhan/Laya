package com.example.laya

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.playlistmigration.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import com.example.laya.data.repository.OnlineLibraryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistImportPersistenceTest {
    @Test
    fun importIsIdempotentAndDoesNotReplaceEditedOrUnrelatedPlaylists() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val existing = checkNotNull(LayaOnlineTrack(id = "existing", title = "Existing").toSong())
            val matched = checkNotNull(LayaOnlineTrack(id = "matched", title = "Matched").toSong())
            val entries = listOf(matched, existing, matched)
            val expected = entries.map { it.stableSongKey }
            val repository = OnlineLibraryRepository(db)
            repository.createPlaylist("Already saved", existing)
            assertTrue(repository.saveImportedPlaylist("import", "Imported", entries, emptyList()))
            assertTrue(repository.saveImportedPlaylist("import", "Imported", entries, expected))
            val recreated = OnlineLibraryRepository(db)
            assertEquals(2, recreated.snapshot().playlists.size)
            assertEquals(expected, recreated.snapshot().playlists.single { it.id == "import" }.keys)
            recreated.remove("import", matched.stableSongKey)
            assertFalse(recreated.saveImportedPlaylist("import", "Imported", entries, expected))
            assertFalse(recreated.undoImportedPlaylist("import", expected))
            assertEquals(listOf(existing.stableSongKey, matched.stableSongKey),
                recreated.snapshot().playlists.single { it.id == "import" }.keys)
        } finally {
            db.close()
        }
    }

    @Test
    fun pauseRejectsLateResultsAndNewRepositoryResumesFromCheckpoint() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "playlist-import-test-${java.util.UUID.randomUUID()}.db"
        val repository = LayaMusicRepository(PreferenceManager(context), context)
        val source = ImportPlaylist("Fixture", (0..2).map {
            ImportTrack("Track $it", listOf("Artist"), album = "Fixture",
                durationMs = 180_000, playlistPosition = it)
        })
        val db = Room.databaseBuilder(context, LayaDatabase::class.java, name).build()
        try {
            val imports = PlaylistImports(context, db, OnlineLibraryRepository(db), repository)
            val id = imports.create(source.name, "fixture.csv", source)
            val readyToPause = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val matched = checkNotNull(LayaOnlineTrack(id = "fixture", title = "Track 0", artist = "Artist",
                album = "Fixture", duration = kotlinx.serialization.json.JsonPrimitive(180)).toSong())
            imports.resume(id)
            val first = imports.history.first().single()
            val task = launch {
                imports.run(id, first.generation, 1) { query ->
                    if (query.contains("Track 1", true)) {
                        readyToPause.complete(Unit)
                        release.await()
                        emptyList()
                    } else listOf(matched)
                }
            }
            withTimeout(5_000) { readyToPause.await() }
            imports.stop(id, false)
            release.complete(Unit)
            task.join()
            val paused = imports.history.first().single()
            assertEquals(ImportPhase.PAUSED, paused.phase)
            assertEquals(1, paused.processed)
            db.close()
            val recreatedDb = Room.databaseBuilder(context, LayaDatabase::class.java, name).build()
            try {
                val recreated = PlaylistImports(context, recreatedDb, OnlineLibraryRepository(recreatedDb), repository)
                assertEquals(1, recreated.history.first().single().processed)
                recreated.resume(id)
                val resumed = recreated.history.first().single()
                recreated.run(id, resumed.generation, 1) { query ->
                    assertFalse(query.contains("Track 0", true))
                    emptyList()
                }
                val completed = recreated.history.first().single()
                assertEquals(3, completed.processed)
                assertEquals(1, completed.matched)
                assertEquals(2, completed.unavailable)
                recreated.save(id)
                assertEquals(listOf(matched.stableSongKey), OnlineLibraryRepository(recreatedDb)
                    .snapshot().playlists.single().keys)
                assertEquals(3, recreated.entries(completed).size)
                val cancelledId = recreated.create("Cancelled", "fixture.csv", source)
                recreated.stop(cancelledId, true)
                assertEquals(ImportPhase.CANCELLED, recreated.history.first().first().phase)
            } finally {
                recreatedDb.close()
            }
        } finally {
            if (db.isOpen) db.close()
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun anImportedLibraryCanExceedTheAndroidCursorWindow() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val library = OnlineLibraryRepository(db)
            val tracks = List(5_000) { index ->
                checkNotNull(LayaOnlineTrack(id = "fixture-$index", title = "Fixture $index ".repeat(50)).toSong())
            }
            assertTrue(library.saveImportedPlaylist("long", "Large", tracks, emptyList()))
            val state = withTimeout(10_000) { library.catalogue.first() }
            assertFalse(state.readFailed)
            assertEquals(5_000, state.tracks.size)
            assertEquals(tracks.map { it.stableSongKey }, state.playlists.single().keys)
            library.renamePlaylist("long", "Updated")
            assertEquals("Updated", library.snapshot().playlists.single().name)
        } finally {
            db.close()
        }
    }
}
