package com.example.laya

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.domain.model.Song
import com.example.laya.playlistmigration.PlaylistImports
import com.example.laya.ui.online.PlaylistInsightsPanel
import com.example.laya.ui.online.PlaylistMigrationViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistInsightsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun artistFilterPlaysOnlyItsTracksInPlaylistOrder() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (InstrumentationRegistry.getArguments().getString("capturePlaylistScreens") == "true" &&
            Build.VERSION.SDK_INT >= 27) {
            val fixture = compose.activity
            instrumentation.runOnMainSync {
                fixture.setShowWhenLocked(true)
                fixture.setTurnScreenOn(true)
            }
        }
        val db = Room.inMemoryDatabaseBuilder(context, LayaDatabase::class.java).build()
        try {
            val model = PlaylistMigrationViewModel(PlaylistImports(context, db, OnlineLibraryRepository(db),
                LayaMusicRepository(PreferenceManager(context), context)))
            val first = Song(title = "Song One", artist = "Artist One", album = "First Album", storedKey = "one")
            val second = Song(title = "Song Two", artist = "Artist Two", album = "Second Album", storedKey = "two")
            val third = first.copy(title = "Song Three", storedKey = "three")
            var played = emptyList<Song>()
            compose.setContent {
                MaterialTheme {
                    PlaylistInsightsPanel("test", "Fixture", listOf(first, second, third), emptyList(),
                        onClose = {}, onPlay = { tracks, _ -> played = tracks }, model = model)
                }
            }
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Track entries")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Import").assertDoesNotExist()
            capture(context, "playlist-insights-overview")
            compose.onNodeWithText("Music").performClick()
            compose.onNodeWithTag("playlist-insights").performScrollToNode(hasText("1. Artist One"))
            capture(context, "playlist-insights-music")
            compose.onNodeWithText("1. Artist One").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Song Three")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Song Two").assertDoesNotExist()
            compose.onNodeWithText("Song One").assertIsDisplayed()
            compose.onNodeWithText("Play selection").performClick()
            compose.runOnIdle { assertEquals(listOf(first, third), played) }
        } finally {
            db.close()
        }
    }

    private fun capture(context: Context, name: String) {
        if (InstrumentationRegistry.getArguments().getString("capturePlaylistScreens") != "true") return
        val directory = java.io.File(context.cacheDir, "playlist-verification").apply { mkdirs() }
        java.io.File(directory, "$name.png").outputStream().use { output ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }
}
