package com.example.laya

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class HarmonyCheckoutUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnyAncestor(hasTestTag("main-bottom-navigation"))

    @Test
    fun localPlaybackSurvivesHomeModeAndTabChanges() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val title = "Laya Continuity ${System.nanoTime()}"
        withLocalAudioFixture(title) { uri ->
            val repo = compose.activity.musicRepository
            val player = compose.activity.playerManager
            val song = withTimeout(25_000) {
                repo.rescanLibrary()
                repo.getAllSongs().first { songs -> songs.any { it.contentUri == uri.toString() } }
                    .first { it.contentUri == uri.toString() }
            }
            withContext(Dispatchers.Main) { player.playSong(song) }
            try {
                withTimeout(20_000) {
                    while (player.currentSong.value?.stableSongKey != song.stableSongKey ||
                        !player.isPlaying.value || player.currentPositionMs.value < 500L
                    ) delay(100)
                }
                val startPos = player.currentPositionMs.value
                val startQueue = player.queueManager.baseQueue.value.map { it.stableSongKey }

                compose.onNodeWithTag("home-source-ONLINE").performClick()
                compose.onNodeWithTag("home-source-ONLINE").assertIsSelected()
                compose.onNode(tab and hasText("Search")).performClick()
                compose.onNode(tab and hasText("Library")).performClick()
                compose.onNode(tab and hasText("Insights")).performClick()
                compose.onNode(tab and hasText("Home")).performClick()
                compose.onNodeWithTag("home-source-OFFLINE").performClick()

                delay(600)
                assertEquals(song.stableSongKey, player.currentSong.value?.stableSongKey)
                assertTrue(player.isPlaying.value)
                assertTrue(player.currentPositionMs.value > startPos)
                assertEquals(startQueue, player.queueManager.baseQueue.value.map { it.stableSongKey })
            } finally {
                withContext(Dispatchers.Main) { player.pausePlayback() }
            }
        }
    }

    @Test
    fun playerSharedTransitionAndAllAppearanceModesPreservePlayback() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val title = "Laya Player Transition ${System.nanoTime()}"
        withLocalAudioFixture(title, seconds = 90) { uri ->
            val activity = compose.activity
            val player = activity.playerManager
            val preferences = activity.preferenceManager
            val original = preferences.preferencesFlow.first()
            val song = withTimeout(25_000) {
                activity.musicRepository.rescanLibrary()
                activity.musicRepository.getAllSongs().first { songs -> songs.any { it.contentUri == uri.toString() } }
                    .first { it.contentUri == uri.toString() }
            }
            withContext(Dispatchers.Main) { player.playSong(song) }
            try {
                withTimeout(20_000) {
                    while (player.currentSong.value?.stableSongKey != song.stableSongKey || !player.isPlaying.value) delay(100)
                }
                preferences.setThemeMode(com.example.laya.ui.theme.ThemeMode.LIGHT)
                preferences.setPlayerLayout(com.example.laya.data.local.preferences.PlayerLayout.CLASSIC)
                for (mode in listOf("Artwork Gradient", "Solid Artwork Color", "AMOLED Black")) {
                    preferences.setBackgroundStyle(mode)
                    compose.waitForIdle()
                    compose.onNodeWithTag("mini-player").performClick()
                    compose.onNodeWithTag("full-player").assertIsDisplayed()
                    compose.onNodeWithText("Queue").performClick()
                    compose.onNodeWithText("Up next").assertIsDisplayed()
                    compose.onNodeWithText("Lyrics").performClick()
                    compose.onNodeWithText("Player").performClick()
                    compose.onNodeWithContentDescription("Collapse").performClick()
                    compose.onNodeWithTag("mini-player").assertIsDisplayed()
                }
                // Interrupt expansion, then reopen before collapse can finish.
                compose.mainClock.autoAdvance = false
                try {
                    compose.onNodeWithTag("mini-player").performSemanticsAction(SemanticsActions.OnClick)
                    compose.mainClock.advanceTimeBy(96)
                    compose.onNodeWithContentDescription("Collapse").performSemanticsAction(SemanticsActions.OnClick)
                    compose.mainClock.advanceTimeBy(96)
                    compose.onNodeWithTag("mini-player").performSemanticsAction(SemanticsActions.OnClick)
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                compose.onNodeWithTag("full-player").assertIsDisplayed()
                compose.onNodeWithContentDescription("Collapse").performClick()
                assertEquals(song.stableSongKey, player.currentSong.value?.stableSongKey)
                assertTrue(player.isPlaying.value)
            } finally {
                preferences.setThemeMode(original.themeMode)
                preferences.setPlayerLayout(original.playerLayout)
                preferences.setBackgroundStyle(original.backgroundStyle)
                withContext(Dispatchers.Main) { player.pausePlayback() }
            }
        }
    }

    @Test
    fun collaborationCreditsNavigateToSelectedLocalArtist() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val title = "Laya Credits ${System.nanoTime()}"
        val primary = "Laya Primary Artist"
        val featured = "Laya Featured Artist"
        withLocalAudioFixture(title, artist = "$primary, $featured", seconds = 90) { uri ->
            val activity = compose.activity
            val player = activity.playerManager
            val song = withTimeout(25_000) {
                activity.musicRepository.rescanLibrary()
                activity.musicRepository.getAllSongs().first { songs -> songs.any { it.contentUri == uri.toString() } }
                    .first { it.contentUri == uri.toString() }
            }
            withContext(Dispatchers.Main) { player.playSong(song) }
            try {
                withTimeout(20_000) {
                    while (player.currentSong.value?.stableSongKey != song.stableSongKey) delay(100)
                }
                for (artist in listOf(featured, primary)) {
                    compose.onNodeWithTag("mini-player").performClick()
                    compose.onNode(hasText("$primary, $featured", substring = true) and hasAnyAncestor(hasTestTag("full-player")), useUnmergedTree = true).performClick()
                    compose.onNodeWithText(artist).performClick()
                    compose.waitUntil(10_000) { compose.onAllNodesWithText(artist).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNodeWithText(artist).assertIsDisplayed()
                    compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
                }
            } finally {
                withContext(Dispatchers.Main) { player.pausePlayback() }
            }
        }
    }

    @Test
    fun unifiedSearchFiltersHistoryDeleteAndClearWithLocalAndOnline() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val localTitle = "Vaseegara Local ${System.nanoTime()}"
        withLocalAudioFixture(localTitle, artist = "Bombay Jayashri", album = "Laya Test") { uri ->
            withTimeout(25_000) {
                compose.activity.musicRepository.rescanLibrary()
                compose.activity.musicRepository.getAllSongs().first { it.any { s -> s.contentUri == uri.toString() } }
            }
            compose.onNode(tab and hasText("Search")).performClick()
            val input = compose.onNode(hasSetTextAction())
            input.performTextReplacement("Vaseegara")

            compose.waitUntil(35_000) {
                compose.onAllNodes(hasText(localTitle) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodes(hasText("Online", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText(localTitle) and !hasSetTextAction()).assertIsDisplayed()

            compose.onNodeWithTag("search-scope-OFFLINE").performClick()
            compose.onNode(hasText(localTitle) and !hasSetTextAction()).assertIsDisplayed()

            compose.onNodeWithTag("search-category-SONGS").performClick()
            compose.onNode(hasText(localTitle) and !hasSetTextAction()).assertIsDisplayed()

            compose.onNodeWithTag("search-category-ALL").performClick()
            compose.onNodeWithTag("search-scope-ALL").performClick()

            // Wait for debounced recent-search recording (>450 ms)
            delay(1000)
            input.performTextReplacement("Laya Test")
            compose.onNodeWithTag("search-category-ALBUMS").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText("Laya Test", substring = true) and !hasSetTextAction())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            delay(1000)
            compose.onNodeWithContentDescription("Clear").performClick()
            compose.onNodeWithText("Recent Searches").assertIsDisplayed()
            compose.onNodeWithText("Laya Test").assertIsDisplayed()
            compose.onNodeWithText("Vaseegara").assertIsDisplayed()

            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Delete")))[0]
                .performClick()
            compose.onNodeWithText("Vaseegara").assertIsDisplayed()

            compose.onNodeWithText("Clear").performClick()
            compose.onNodeWithText("Recent Searches").assertDoesNotExist()
        }
    }

    @Test
    fun albumSearchOpensTheCompleteProviderAlbum() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveOnline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalogue = com.example.laya.data.remote.LayaMusicRepository(
            com.example.laya.data.local.preferences.PreferenceManager(context), context)
        val expected = catalogue.albumDetails("26737446", null).getOrThrow()
        assertTrue(expected.complete)
        compose.onNode(tab and hasText("Search")).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Minnalae")
        compose.onNodeWithTag("search-scope-ONLINE").performClick()
        compose.onNodeWithTag("search-category-ALBUMS").performClick()
        val label = "${expected.album.title} ${'•'} Online album"
        compose.waitUntil(25_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(label).performClick()
        compose.waitUntil(25_000) {
            compose.onAllNodesWithText("${expected.songs.size} tracks").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("${expected.songs.size} tracks").assertIsDisplayed()
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(
            hasText(expected.songs.last().title)
        )
        compose.onNodeWithText(expected.songs.last().title).assertIsDisplayed()
    }

    @Test
    fun unifiedSearchPartialFailurePreservesLocalResultsAndShowsRetry() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkUnavailable") == "true")
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val localTitle = "Laya Outage ${System.nanoTime()}"
        withLocalAudioFixture(localTitle) { uri ->
            withTimeout(25_000) {
                compose.activity.musicRepository.rescanLibrary()
                compose.activity.musicRepository.getAllSongs().first { it.any { s -> s.contentUri == uri.toString() } }
            }
            compose.onNode(tab and hasText("Search")).performClick()
            val input = compose.onNode(hasSetTextAction())
            input.performTextReplacement(localTitle)

            compose.waitUntil(25_000) {
                compose.onAllNodes(hasText(localTitle) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("Online search is unavailable").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText(localTitle) and !hasSetTextAction()).assertIsDisplayed()
            compose.onNodeWithText("Online search is unavailable").assertIsDisplayed()
            val retryActions = compose.onAllNodes(hasText("Retry") and hasClickAction())
            assertTrue(retryActions.fetchSemanticsNodes().indices.any { retryActions[it].isDisplayed() })
        }
    }

    @Test
    fun onlineForYouReturnsTwentyOneTimesDuringPlaybackAndSearch() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineMedia") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        withLocalAudioFixture("For You navigation ${System.nanoTime()}", seconds = 600) { uri ->
            val repo = compose.activity.musicRepository
            val player = compose.activity.playerManager
            val song = withTimeout(25_000) {
                repo.rescanLibrary()
                repo.getAllSongs().first { songs -> songs.any { it.contentUri == uri.toString() } }.first { it.contentUri == uri.toString() }
            }
            withContext(Dispatchers.Main) { player.playSong(song) }
            try {
                withTimeout(25_000) { while (!player.isPlaying.value || player.currentSong.value?.stableSongKey != song.stableSongKey) delay(100) }
                val sectionTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and !hasAnyAncestor(hasTestTag("main-bottom-navigation"))
                compose.onNodeWithTag("home-source-ONLINE").performClick()
                repeat(21) { index ->
                    val section = listOf("Search", "Library", "Playlists")[index % 3]
                    compose.onNode(sectionTab and hasText(section)).performClick()
                    if (section == "Search") compose.onNode(hasSetTextAction()).performTextReplacement("Vaseegara ${index % 2}")
                    compose.onNode(sectionTab and hasText("For you")).performClick()
                    compose.onNode(sectionTab and hasText("For you")).assertIsSelected()
                    assertEquals(song.stableSongKey, player.currentSong.value?.stableSongKey)
                    assertTrue(player.isPlaying.value)
                    if (index % 7 == 6) {
                        compose.onNodeWithTag("home-source-OFFLINE").performClick()
                        compose.onNodeWithTag("home-source-ONLINE").performClick()
                        compose.onNode(sectionTab and hasText("For you")).assertIsSelected()
                    }
                }
            } finally { withContext(Dispatchers.Main) { if (player.isPlaying.value) player.togglePlayPause() } }
        }
    }

    private suspend fun withLocalAudioFixture(
        title: String,
        artist: String = "Laya Test Artist",
        album: String = "Laya Test Album",
        seconds: Int = 32,
        block: suspend (Uri) -> Unit
    ) {
        val resolver = compose.activity.contentResolver
        val uri = checkNotNull(
            resolver.insert(
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                ContentValues().apply {
                    put(MediaStore.Audio.Media.TITLE, title)
                    put(MediaStore.Audio.Media.ARTIST, artist)
                    put(MediaStore.Audio.Media.ALBUM, album)
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$title.wav")
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Laya Test")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            )
        )
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(testWave(seconds)) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            block(uri)
        } finally {
            runCatching { resolver.delete(uri, null, null) }
        }
    }

    private fun testWave(seconds: Int): ByteArray {
        val rate = 8_000
        val samples = rate * seconds
        return ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
            putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
            repeat(samples) { sample -> putShort((sin(sample * 2.0 * Math.PI * 440 / rate) * 700).toInt().toShort()) }
        }.array()
    }
}
