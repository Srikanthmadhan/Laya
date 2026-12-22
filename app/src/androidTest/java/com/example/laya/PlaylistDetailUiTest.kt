package com.example.laya

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.domain.model.Song
import com.example.laya.ui.detail.OfflinePlaylistDetails
import com.example.laya.ui.theme.LayaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistDetailUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun largePlaylistCollapsesAndRestoresHeaderWithoutLosingTrackOrder() {
        val tracks = (0 until 1000).map { Song(title = "Fixture track $it", artist = "Fixture artist",
            album = "Fixture album", durationMs = 120_000, storedKey = "fixture:$it") }
        var playIndex = -1
        compose.setContent {
            LayaTheme {
                OfflinePlaylistDetails("Fixture playlist", null, tracks, {}, {}, { _, _ -> }, { _, _ -> },
                    { _, index, _, _ -> playIndex = index }, {}, {}, {}, {}, {}, Modifier)
            }
        }
        compose.onNodeWithText("Fixture playlist").assertIsDisplayed()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(1001)
        compose.waitForIdle()
        compose.onNodeWithText("Fixture playlist").assertIsDisplayed()
        list.performScrollToNode(hasText("Fixture track 999"))
        compose.onNodeWithText("Fixture track 999").performClick()
        compose.runOnIdle { assertEquals(999, playIndex) }
        list.performScrollToIndex(0)
        compose.onNodeWithText("Fixture playlist").assertIsDisplayed()
    }
}
