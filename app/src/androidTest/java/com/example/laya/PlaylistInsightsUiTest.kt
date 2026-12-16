package com.example.laya

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
    @get:Rule val compose = createComposeRule()

    @Test
    fun artistFilterPlaysOnlyItsTracksInPlaylistOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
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
            compose.onNodeWithTag("playlist-insights").performScrollToNode(hasText("Artist One", substring = true))
            compose.onNodeWithText("Artist One", substring = true).performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Song Three")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Song Two").assertDoesNotExist()
            compose.onNodeWithText("Song One").assertIsDisplayed()
            compose.onNodeWithText("Play selection").performClick()
            compose.runOnIdle { assertEquals(listOf(first, third), played) }
        } finally {
            db.close()
        }
    }
}
