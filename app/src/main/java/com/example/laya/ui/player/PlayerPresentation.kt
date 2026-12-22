package com.example.laya.ui.player

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.LocalReducedMotion

internal object PlayerColors {
    val primary = Color(0xFFFFFFFF)
    val secondary = Color(0xB3FFFFFF)
    val tertiary = Color(0x80FFFFFF)
    val inactive = Color(0x99FFFFFF)
    val disabled = Color(0x4DFFFFFF)
    val divider = Color(0x1FFFFFFF)
    val border = Color(0x40FFFFFF)
    val surface = Color(0xFF202020)
    val scheme = darkColorScheme(
        primary = primary, onPrimary = Color.Black,
        primaryContainer = Color(0xFF363636), onPrimaryContainer = primary,
        secondary = primary, onSecondary = Color.Black,
        secondaryContainer = Color(0xFF363636), onSecondaryContainer = primary,
        tertiary = primary, onTertiary = Color.Black,
        tertiaryContainer = Color(0xFF363636), onTertiaryContainer = primary,
        background = Color.Black, onBackground = primary,
        surface = surface, onSurface = primary,
        surfaceVariant = Color(0xFF303030), onSurfaceVariant = secondary,
        surfaceBright = Color(0xFF303030), surfaceDim = Color(0xFF101010),
        surfaceContainerLowest = Color(0xFF101010), surfaceContainerLow = surface,
        surfaceContainer = surface, surfaceContainerHigh = Color(0xFF292929),
        surfaceContainerHighest = Color(0xFF303030), surfaceTint = Color.Transparent,
        outline = border, outlineVariant = divider,
        inverseSurface = primary, inverseOnSurface = Color.Black, inversePrimary = Color.Black
    )
}

@Composable
internal fun PlayerTheme(
    reducedMotion: Boolean = LocalReducedMotion.current,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val scheme = if (enabled) PlayerColors.scheme else MaterialTheme.colorScheme
    val foreground = if (enabled) PlayerColors.primary else LocalContentColor.current
    val accent = if (enabled) PlayerColors.primary else LocalAccentColor.current
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides foreground,
            LocalAccentColor provides accent,
            LocalReducedMotion provides reducedMotion,
            content = content
        )
    }
}

private val instantBounds = BoundsTransform { _, _ -> snap() }
private val playerBounds = BoundsTransform { _, _ ->
    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
}

@Composable
internal fun SharedTransitionScope.playerPanel(scope: AnimatedVisibilityScope): Modifier =
    Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState("now-playing-panel"),
        animatedVisibilityScope = scope,
        boundsTransform = if (LocalReducedMotion.current) instantBounds else playerBounds,
        enter = fadeIn(tween(250)), exit = fadeOut(tween(250)),
        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillBounds)
    )

@Composable
internal fun SharedTransitionScope.playerCover(scope: AnimatedVisibilityScope, trackKey: String): Modifier =
    Modifier.sharedElement(
        sharedContentState = rememberSharedContentState("now-playing-artwork:$trackKey"),
        animatedVisibilityScope = scope,
        boundsTransform = if (LocalReducedMotion.current) instantBounds else playerBounds,
        zIndexInOverlay = 2f
    )
