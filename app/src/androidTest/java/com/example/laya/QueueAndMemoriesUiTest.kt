package com.example.laya

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import com.example.laya.domain.model.Song
import com.example.laya.playback.player.QueueEntryUi
import com.example.laya.playback.player.QueueItem
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.ui.queue.QueuePage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.ui.common.SwipeActionRow
import com.example.laya.ui.insights.MemoriesExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class QueueAndMemoriesUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rightAndLeftSwipeCommitDistinctActionsOnce() {
        val actions = mutableListOf<String>()
        compose.setContent {
            SwipeActionRow(enabled = true, onRight = { actions.add("next") }, onLeft = { actions.add("queue") },
                modifier = Modifier.width(300.dp).testTag("song-swipe")) {
                Box(Modifier.height(60.dp)) { Text("Track") }
            }
        }
        compose.onNodeWithTag("song-swipe").performTouchInput { swipeRight() }
        compose.onNodeWithTag("song-swipe").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(listOf("next", "queue"), actions) }
    }

    @Test fun calendarPngExportsReadableSizedMonth() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File.createTempFile("memories-fixture", ".png", context.cacheDir)
        try {
            val month = YearMonth.of(2026, 12)
            val report = calculateUnifiedInsights(InsightsSourceFilter.BOTH, emptyList(), emptyList(), emptyList(),
                emptyList(), emptyMap(), UnifiedInsightsRange.CUSTOM, month.atEndOfMonth(), ZoneId.of("UTC"),
                customStartDay = month.atDay(1), includeCalendar = true)
            withContext(Dispatchers.IO) { MemoriesExport.write(context, Uri.fromFile(file), month, report) }
            val decoded = BitmapFactory.decodeFile(file.path)
            assertNotNull(decoded)
            assertTrue(decoded.width >= 1400)
            assertTrue(decoded.height >= 1200)
            decoded.recycle()
        } finally { file.delete() }
    }
    @Test fun longPressDragAndMultiSelectCommitStableEntryIds() {
        val initial = (0..5).map { index ->
            QueueEntryUi(QueueItem("entry-$index", "song-$index", QueueOrigin.USER),
                Song(title = "Fixture $index", artist = "Fixture Artist", album = "Fixture Album"))
        }
        val entries = mutableStateOf(initial)
        val moved = mutableListOf<Pair<String, String>>()
        val batch = mutableListOf<Set<String>>()
        compose.setContent {
            QueuePage(currentSong = null, isPlaying = false, userQueueEntries = entries.value,
                contextQueueEntries = emptyList(), history = emptyList(), onJumpTo = {}, onRemove = {},
                onReorderIds = { from, to ->
                    moved.add(from to to)
                    val list = entries.value.toMutableList()
                    val source = list.indexOfFirst { it.queueItem.queueItemId == from }
                    val target = list.indexOfFirst { it.queueItem.queueItemId == to }
                    if (source >= 0 && target >= 0) list.add(target, list.removeAt(source))
                    entries.value = list
                }, onMoveSelected = { ids, _ -> batch.add(ids) },
                onClearQueue = {}, onRefreshRecommendations = null, onClearRecommendations = {},
                onExcludeRecommendation = { _, _ -> }, onSaveQueueAsPlaylist = {}, onPlayNext = {},
                onToggleLike = {}, onGoToAlbum = {}, onTrackMoreClick = {})
        }
        val handles = compose.onAllNodesWithContentDescription("Reorder handle", useUnmergedTree = true)
        val first = handles[0].fetchSemanticsNode().boundsInRoot
        val second = handles[1].fetchSemanticsNode().boundsInRoot
        val distance = second.center.y - first.center.y
        handles[0].performTouchInput { down(center) }
        // The long-press recognizer uses Android's timeout, not just synthetic event timestamps.
        Thread.sleep(750)
        handles[0].performTouchInput {
            repeat(5) { moveBy(Offset(0f, distance / 5f + 1f)); advanceEventTime(40) }
            up()
        }
        compose.runOnIdle {
            assertTrue("Drag should move an entry", moved.isNotEmpty())
            assertEquals("entry-0", moved.first().first)
        }
        compose.onNodeWithText("Select").performClick()
        val checks = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState), useUnmergedTree = true)
        checks[0].performClick()
        checks[1].performClick()
        compose.onNodeWithText("End").performClick()
        compose.runOnIdle {
            assertEquals(1, batch.size)
            assertEquals(2, batch.single().size)
            assertTrue(batch.single().all { it.startsWith("entry-") })
        }
    }
}
