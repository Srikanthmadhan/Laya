package com.example.laya

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.repository.calculateOnlineInsights
import com.example.laya.domain.model.Song
import com.example.laya.ui.online.InsightsState
import com.example.laya.ui.online.OnlineInsightsScreen
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineInsightsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun changingPeriodUpdatesRankingsAndHourlySelection() {
        val today = LocalDate.of(2026, 12, 7)
        val a = Song(title = "Current fixture track", artist = "Artist A", album = "Album A",
            isOnline = true, storedKey = "a")
        val b = Song(title = "Previous fixture track", artist = "Artist B", album = "Album B",
            isOnline = true, storedKey = "b")
        val hours = listOf(
            OnlineHour(today.toString(), 17, "a", 30_000, plays = 1),
            OnlineHour(today.minusDays(1).toString(), 16, "b", 90_000, plays = 2)
        )
        var played: Song? = null
        compose.setContent {
            MaterialTheme {
                OnlineInsightsScreen(rememberLazyListState(), { period, custom ->
                    flowOf(InsightsState.Ready(calculateOnlineInsights(emptyList(), hours,
                        mapOf("a" to a, "b" to b), period, today, custom)))
                }, onPlay = { played = it }, onCollection = { _, _ -> }, onRadio = { _, _ -> },
                    onSave = { _, _, _, _ -> })
            }
        }
        compose.onNodeWithText("Listening insights").assertIsDisplayed()
        compose.onNodeWithTag("online-insights").performScrollToNode(hasText(b.title))
        compose.onNodeWithText(b.title).assertIsDisplayed()
        compose.onNodeWithTag("online-insights").performScrollToNode(hasText("Listening insights"))
        compose.onNodeWithText("Today").performClick()
        compose.onNodeWithTag("online-insights").performScrollToNode(hasText("Listening trends"))
        compose.onNodeWithText("By hour").performClick()
        compose.waitUntil(5_000) {
            compose.onNodeWithContentDescription("17:00, 30 sec").isDisplayed()
        }
        compose.onNodeWithContentDescription("17:00, 30 sec").performClick()
        compose.onNodeWithText("17:00  30 sec").assertIsDisplayed()
        compose.onNodeWithTag("online-insights").performScrollToNode(hasText(a.title))
        compose.onNodeWithText(a.title).performClick()
        compose.runOnIdle { assertEquals(a, played) }
    }
}
