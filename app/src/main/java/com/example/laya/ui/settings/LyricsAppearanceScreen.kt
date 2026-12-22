package com.example.laya.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.laya.data.local.preferences.AppPreferences
import com.example.laya.data.local.preferences.FocusPosition
import com.example.laya.ui.lyrics.classicLyricDepth
import com.example.laya.ui.lyrics.FocusLyricLine
import com.example.laya.ui.lyrics.LyricDepth
import com.example.laya.ui.lyrics.lyricDepth
import com.example.laya.ui.theme.LocalReducedMotion

@Composable
internal fun LyricsAppearanceScreen(
    preferences: AppPreferences,
    onModeChange: (Boolean) -> Unit,
    onBlurChange: (Boolean) -> Unit,
    onScaleChange: (Boolean) -> Unit,
    onSizeChange: (Int) -> Unit,
    onOpacityChange: (FocusPosition, Float) -> Unit,
    onPositionBlurChange: (FocusPosition, Float) -> Unit,
    onResetFocus: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val reducedMotion = LocalReducedMotion.current || preferences.effectsDisabled
    Column(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(8.dp))
            Text("Focus Appearance", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = preferences.progressiveLyrics,
                    onClick = { onModeChange(true) },
                    label = { Text("Focus") },
                    modifier = Modifier.weight(1f).testTag("lyrics-mode-focus")
                )
                FilterChip(
                    selected = !preferences.progressiveLyrics,
                    onClick = { onModeChange(false) },
                    label = { Text("Classic") },
                    modifier = Modifier.weight(1f).testTag("lyrics-mode-classic")
                )
            }

            Column(
                Modifier.fillMaxWidth().background(Color(0xff161616), RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 24.dp).testTag("lyrics-appearance-preview"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val samples = listOf("Earlier line", "Previous line", "Current line", "Upcoming +1", "Upcoming +2", "Upcoming +3", "Remaining line")
                samples.forEachIndexed { index, text ->
                    val active = index == 2
                    FocusLyricLine(
                        text = text,
                        size = preferences.lyricSize,
                        depth = if (preferences.progressiveLyrics) lyricDepth(true, index, 2, preferences.focusAppearance)
                            else classicLyricDepth(true, index, 2),
                        active = active,
                        enlarge = preferences.progressiveLyrics && preferences.activeScaling,
                        blurEnabled = preferences.progressiveLyrics && preferences.depthBlur,
                        reducedMotion = reducedMotion
                    )
                }
            }

            if (preferences.progressiveLyrics && !preferences.effectsDisabled) {
                SettingsSwitchRow("Depth blur", "", preferences.depthBlur, onBlurChange)
                SettingsSwitchRow("Subtle enlargement", "", preferences.activeScaling, onScaleChange)
            }
            if (preferences.progressiveLyrics) {
                FocusPosition.entries.forEach { position ->
                    val style = preferences.focusAppearance[position]
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(position.label, style = MaterialTheme.typography.titleMedium)
                        Text("Opacity ${(style.opacity * 100).toInt()}%")
                        Slider(value = style.opacity, onValueChange = { onOpacityChange(position, it) },
                            valueRange = 0f..1f, steps = 19)
                        Text("Blur ${style.blurDp} dp")
                        Slider(value = style.blurDp, onValueChange = { onPositionBlurChange(position, it) },
                            valueRange = 0f..8f, steps = 15, enabled = preferences.depthBlur && !reducedMotion && android.os.Build.VERSION.SDK_INT >= 31)
                    }
                }
                TextButton(onClick = onResetFocus) { Text("Restore Defaults") }
            }
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Text size", style = MaterialTheme.typography.titleMedium)
                    Text("${preferences.lyricSize} sp", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Slider(
                    value = preferences.lyricSize.toFloat(),
                    onValueChange = { onSizeChange(it.toInt()) },
                    valueRange = 18f..32f,
                    steps = 13
                )
            }
            TextButton(onClick = {
                onModeChange(true)
                onBlurChange(true)
                onScaleChange(true)
                onSizeChange(24)
                onResetFocus()
            }) { Text("Reset lyrics appearance") }
        }
    }
}
