package com.example.laya.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
    AMOLED
}

data class ThemeConfig(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentColor: AccentColor = AccentColor.EMERALD,
    val reducedMotion: Boolean = false
)

val LocalThemeConfig = staticCompositionLocalOf { ThemeConfig() }
val LocalAccentColor = staticCompositionLocalOf { AccentColor.EMERALD.color }
val LocalReducedMotion = staticCompositionLocalOf { false }

private fun createDarkColorScheme(accent: Color, isAmoled: Boolean) = darkColorScheme(
    primary = accent,
    onPrimary = Color.Black,
    primaryContainer = accent.copy(alpha = 0.2f),
    onPrimaryContainer = accent,
    secondary = accent,
    onSecondary = Color.Black,
    background = if (isAmoled) PureBlack else DarkCharcoal,
    onBackground = TextPrimaryDark,
    surface = if (isAmoled) PureBlack else SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = if (isAmoled) Color(0xFF0F0F0F) else SurfaceCardDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = BorderDark,
    outlineVariant = BorderDark.copy(alpha = 0.5f)
)

private fun createLightColorScheme(accent: Color) = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    primaryContainer = accent.copy(alpha = 0.15f),
    onPrimaryContainer = accent,
    secondary = accent,
    onSecondary = Color.White,
    background = SurfaceLight,
    onBackground = TextPrimaryLight,
    surface = PureWhite,
    onSurface = TextPrimaryLight,
    surfaceVariant = SurfaceCardLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = BorderLight,
    outlineVariant = BorderLight.copy(alpha = 0.5f)
)

@Composable
fun LayaTheme(
    config: ThemeConfig = ThemeConfig(),
    content: @Composable () -> Unit
) {
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (config.themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.LIGHT -> false
    }
    val isAmoled = config.themeMode == ThemeMode.AMOLED

    val colorScheme = if (isDark) {
        createDarkColorScheme(config.accentColor.color, isAmoled)
    } else {
        createLightColorScheme(config.accentColor.color)
    }

    CompositionLocalProvider(
        LocalThemeConfig provides config,
        LocalAccentColor provides config.accentColor.color,
        LocalReducedMotion provides config.reducedMotion
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LayaTypography,
            content = content
        )
    }
}
