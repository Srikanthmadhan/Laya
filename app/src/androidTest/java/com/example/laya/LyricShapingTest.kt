package com.example.laya

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.ui.lyrics.LyricsParser
import com.example.laya.ui.lyrics.FocusLyricText
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LyricShapingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun highlightPreservesShapedLine() {
        val examples = mutableListOf("மழை பொழிகிறது", "മഴ പെയ്യുന്നു", "చినుకులు రాలే",
            "ಮಳೆಯ ಹಾಡು", "बरसे रे मेघ", "Rain is falling", "Rain — மழை,  മഴ!")
        InstrumentationRegistry.getArguments().getString("raga")?.let { encoded ->
            val raw = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT).toString(Charsets.UTF_8)
            val payloads = raw.lines().map { it.replace(Regex("""^\s*(?:\[\d+:\d+(?:[.:]\d+)?\])+"""), "") }
                .filter { line -> line.any { it in '஀'..'௿' } }
            assertTrue(payloads.isNotEmpty())
            val parsed = LyricsParser.parse("raga", raw).lines.map { it.text }
            assertTrue(payloads.all { it in parsed })
            examples.addAll(payloads.distinct())
        }
        val selected = mutableStateOf(0)
        val enabled = mutableStateOf(false)
        val lines = examples.map { raw ->
            LyricsParser.parse("fixture", "[00:00]<00:00>$raw").lines.single().also { assertEquals(raw, it.text) }
        }
        compose.setContent {
            val line = lines[selected.value]
            Box(Modifier.background(Color.Black)) {
                FocusLyricText(line.text, 24, Modifier.graphicsLayer {
                    scaleX = if (enabled.value) 1.05f else 1f
                    scaleY = scaleX
                })
            }

        }
        for ((index, raw) in examples.withIndex()) {
            compose.runOnIdle { selected.value = index; enabled.value = false }
            fun layout(): TextLayoutResult {
                val results = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(raw).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                return results.single()
            }
            val before = layout()
            compose.runOnIdle { enabled.value = true }
            val after = layout()
            assertEquals(raw, after.layoutInput.text.text)
            val spans = after.layoutInput.text.spanStyles
            val boundaries = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(raw) }
            for (span in spans) {
                assertTrue(boundaries.isBoundary(span.start))
                assertTrue(boundaries.isBoundary(span.end))
            }
            assertEquals(before.size, after.size)
            for (i in raw.indices) assertEquals(before.getBoundingBox(i), after.getBoundingBox(i))
        }
    }
}
