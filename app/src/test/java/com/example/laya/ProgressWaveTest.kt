package com.example.laya

import com.example.laya.ui.player.progressWaveOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ProgressWaveTest {
    @Test fun waveConnectsToBaselineAndHandlesEmptyProgress() {
        for (phase in listOf(0f, 1f, 3f, 6f)) {
            assertEquals(0f, progressWaveOffset(0f, 0f, 2.5f, 22f, phase), 0f)
            assertEquals(0f, progressWaveOffset(0f, 80f, 2.5f, 22f, phase), 0f)
            assertEquals(0f, progressWaveOffset(80f, 80f, 2.5f, 22f, phase), 0f)
            for (x in 0..80) assertTrue(abs(progressWaveOffset(x.toFloat(), 80f, 2.5f, 22f, phase)) <= 2.5f)
        }
    }
}
