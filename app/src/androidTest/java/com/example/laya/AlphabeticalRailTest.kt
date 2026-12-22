package com.example.laya

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.ui.library.AlphabeticalRail
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AlphabeticalRailTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun tapAndDragNavigateWithoutPlaying() {
        val songs = ('A'..'Z').flatMap { letter ->
            List(8) { Song(title = "$letter $it", artist = "", album = "") }
        } + List(32) { Song(title = "#$it", artist = "", album = "") }
        val state = LazyListState()
        var plays = 0
        compose.setContent {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f), state = state) {
                    items(songs) { song ->
                        Text(song.title, Modifier.height(52.dp).clickable { plays++ })
                    }
                }
                AlphabeticalRail(songs, state)
            }
        }
        compose.onNodeWithTag("alphabetical-rail").performTouchInput {
            click(Offset(center.x, height * 8.5f / 27f))
        }
        compose.runOnIdle { assertEquals(64, state.firstVisibleItemIndex) }
        compose.onNodeWithTag("alphabet-I").assertIsSelected()
        compose.onNodeWithTag("alphabetical-rail").performTouchInput {
            swipe(Offset(center.x, height * 2.5f / 27f), Offset(center.x, height * 14.5f / 27f))
        }
        compose.runOnIdle {
            assertEquals(112, state.firstVisibleItemIndex)
            assertEquals(0, plays)
        }
        compose.onNodeWithTag("alphabet-O").assertIsSelected()
        for ((letter, index) in listOf('A' to 0, 'Q' to 16, '#' to 26)) {
            compose.onNodeWithTag("alphabet-$letter").assertIsDisplayed()
            compose.onNodeWithTag("alphabetical-rail").performTouchInput {
                click(Offset(center.x, height * (index + .5f) / 27f))
            }
            compose.runOnIdle { assertEquals(index * 8, state.firstVisibleItemIndex) }
            compose.onNodeWithTag("alphabet-$letter").assertIsSelected()
        }
        compose.runOnIdle { assertEquals(0, plays) }
    }
}
