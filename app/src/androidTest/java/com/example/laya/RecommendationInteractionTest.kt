package com.example.laya

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.domain.model.Song
import com.example.laya.ui.common.RecommendationSongCard
import com.example.laya.ui.theme.LayaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecommendationInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun albumPlayAndLongPressAreIndependent() {
        val song = Song(title = "Fixture song", artist = "Fixture artist", album = "Fixture album")
        val actions = mutableListOf<String>()
        compose.setContent {
            LayaTheme {
                RecommendationSongCard(song, { actions.add("album") }, { actions.add("play") }, { actions.add("menu") })
            }
        }
        compose.onNodeWithText(song.title).performClick()
        compose.onNodeWithContentDescription("Play ${song.title}").performClick()
        compose.onNodeWithContentDescription("Logo Artwork").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(listOf("album", "play", "menu"), actions) }
    }
}
