package com.example.laya

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.ui.player.PlayerSeekBar
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlayerProgressTest {
    @get:Rule val compose = createComposeRule()

    @Test fun everyStyleCommitsOneSeekAndResetsForNewTrack() {
        val style = mutableStateOf("Minimal")
        val buffer = MutableStateFlow(6000L)
        val seeks = mutableListOf<Long>()
        compose.setContent {
            PlayerSeekBar(
                appearance = AppPreferences(progressStyle = style.value), trackKey = style.value,
                playing = false, local = false, currentPositionMs = 1000L, durationMs = 10000L,
                onSeekTo = { seeks.add(it) }, accent = Color.White, bufferedPosition = buffer
            )
        }
        for ((index, option) in listOf("Minimal", "Capsule", "Classic", "Wave", "Segmented").withIndex()) {
            compose.runOnIdle { style.value = option; buffer.value = 9000L - index * 1000L }
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).performTouchInput { click(Offset(width * .7f, center.y)) }
            compose.runOnIdle {
                assertEquals(index + 1, seeks.size)
                assertTrue(seeks.last() in 6500L..7600L)
            }
        }
    }
}
