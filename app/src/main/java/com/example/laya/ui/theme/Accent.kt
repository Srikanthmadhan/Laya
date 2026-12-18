package com.example.laya.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Composable
internal fun harmonyAccent(online: Boolean): Color {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    return when {
        light && online -> Color(0xFF355C84)
        light -> Color(0xFF454545)
        online -> Color(0xFF91B6DC)
        else -> Color(0xFFE5E5E5)
    }
}

@Composable
internal fun HarmonyAccentScope(online: Boolean, content: @Composable () -> Unit) {
    val accent = harmonyAccent(online)
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
    val scheme = MaterialTheme.colorScheme.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent.copy(alpha = 0.2f),
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = onAccent
    )
    CompositionLocalProvider(LocalAccentColor provides accent) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

enum class AccentColor(val displayName: String, val color: Color, val hex: String) {
    EMERALD("Emerald Green", Color(0xFF10B981), "#10B981"),
    ELECTRIC_BLUE("Electric Blue", Color(0xFF3B82F6), "#3B82F6"),
    SUNSET_ORANGE("Sunset Orange", Color(0xFFF97316), "#F97316"),
    RADIANT_PURPLE("Radiant Purple", Color(0xFFA855F7), "#A855F7"),
    CHERRY_ROSE("Cherry Rose", Color(0xFFF43F5E), "#F43F5E"),
    GOLDEN_AMBER("Golden Amber", Color(0xFFF59E0B), "#F59E0B"),
    MINIMAL_WHITE("Minimalist White", Color(0xFFE5E5EA), "#E5E5EA");

    companion object {
        fun fromName(name: String?): AccentColor {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: EMERALD
        }
    }
}
