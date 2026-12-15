package com.example.laya.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.laya.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun playerArtworkSurface(artworkUri: String?): Color {
    val context = LocalContext.current
    val base = MaterialTheme.colorScheme.background
    val artColor by produceState<Color?>(null, artworkUri) {
        value = null
        if (artworkUri.isNullOrBlank()) return@produceState
        val image = context.imageLoader.execute(
            ImageRequest.Builder(context).data(artworkUri).size(64).allowHardware(false).build()
        ) as? SuccessResult ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                val palette = Palette.from(image.drawable.toBitmap(64, 64)).generate()
                (palette.mutedSwatch ?: palette.dominantSwatch)?.let { Color(it.rgb) }
            }.getOrNull()
        }
    }
    val target = artColor?.let { lerp(base, it, 0.16f) } ?: base
    if (LocalReducedMotion.current) return target
    val animated by animateColorAsState(target, label = "Artwork tint")
    return animated
}
