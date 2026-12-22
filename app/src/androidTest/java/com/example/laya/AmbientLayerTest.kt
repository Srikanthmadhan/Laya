package com.example.laya

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.laya.ui.player.AmbientLayer
import com.example.laya.ui.player.ArtworkSurface
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AmbientLayerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun staticGradientAndSolidModesStayStable() {
        val mode = mutableStateOf("Artwork Gradient")
        val red = Color(0xff882848)
        val blue = Color(0xff21365e)
        val surface = ArtworkSurface(Brush.linearGradient(listOf(red, blue)), Color.White, red, blue)
        compose.setContent {
            Box(Modifier.size(160.dp).testTag("ambient")) { AmbientLayer(mode.value, surface) }
        }
        fun pixels(): List<Color> {
            val image = compose.onNodeWithTag("ambient").captureToImage().toPixelMap()
            return (1..5).flatMap { x -> (1..5).map { y -> image[x * image.width / 6, y * image.height / 6] } }
        }
        val start = pixels()
        assertTrue(start.toSet().size > 1)
        compose.waitForIdle()
        assertEquals(start, pixels())
        compose.runOnIdle { mode.value = "Solid Artwork Color" }
        assertEquals(setOf(red), pixels().toSet())
        compose.runOnIdle { mode.value = "AMOLED Black" }
        assertEquals(setOf(Color.Black), pixels().toSet())
    }
}
