package com.example.laya.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Restrained glassmorphism modifier for mini player, bottom navigation, and modal sheets.
 * Provides a semi-transparent surface (about 85-92% opacity) plus a hairline border.
 * NEVER blurs content itself.
 */
fun Modifier.glassmorphic(
    backgroundColor: Color,
    borderColor: Color,
    blurRadius: Dp = 0.dp,
    shape: Shape = RoundedCornerShape(16.dp),
    borderWidth: Dp = 1.dp,
    reducedMotion: Boolean = false
): Modifier {
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .border(
            width = borderWidth,
            color = borderColor.copy(alpha = 0.25f),
            shape = shape
        )
}
