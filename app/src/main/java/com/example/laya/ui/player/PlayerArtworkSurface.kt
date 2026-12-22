package com.example.laya.ui.player

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val cache = LruCache<String, ArtworkSurface>(128)

internal data class ArtworkSurface(
    val background: Brush,
    val glow: Color,
    val field: Color,
    val secondary: Color,
    val sourceKey: String? = null
)

private fun colorToHsv(color: Color, hsv: FloatArray) {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, maxOf(g, b))
    val min = minOf(r, minOf(g, b))
    val delta = max - min

    hsv[2] = max
    hsv[1] = if (max == 0f) 0f else delta / max

    val h = when {
        delta == 0f -> 0f
        max == r -> ((g - b) / delta % 6f)
        max == g -> ((b - r) / delta + 2f)
        else -> ((r - g) / delta + 4f)
    } * 60f
    hsv[0] = if (h < 0f) h + 360f else h
}

private fun hsvToColor(hsv: FloatArray, alpha: Float = 1f): Color {
    val h = (hsv[0] % 360f + 360f) % 360f
    val s = hsv[1].coerceIn(0f, 1f)
    val v = hsv[2].coerceIn(0f, 1f)

    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c

    val (r1, g1, b1) = when ((h / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }

    return Color(
        red = r1 + m,
        green = g1 + m,
        blue = b1 + m,
        alpha = alpha
    )
}

internal fun buildArtworkSurface(tones: List<Color>, sourceKey: String?): ArtworkSurface {
    val fallback = listOf(Color(0xff343434), Color(0xff222222), Color(0xff454545))
    val colors = List(3) { index ->
        val source = tones.getOrNull(index % tones.size.coerceAtLeast(1)) ?: fallback[index]
        val hsv = FloatArray(3)
        colorToHsv(source, hsv)
        // Preserve hue and chroma while keeping white foreground text legible.
        hsv[1] = hsv[1].coerceAtMost(.68f)
        hsv[2] = hsv[2].coerceIn(0.30f, 0.85f)
        if (tones.size == 1) {
            hsv[2] *= when (index) {
                1 -> .65f
                2 -> .42f
                else -> 1f
            }
        }
        var stop = hsvToColor(hsv)
        while (stop.luminance() > 0.055f) {
            hsv[2] *= 0.94f
            stop = hsvToColor(hsv)
        }
        stop
    }
    return ArtworkSurface(
        background = Brush.linearGradient(colors),
        glow = lerp(colors[1], Color.White, 0.76f),
        field = colors[0],
        secondary = colors[2],
        sourceKey = sourceKey
    )
}

@Composable
internal fun playerArtworkSurface(artworkUri: String?): ArtworkSurface {
    val context = LocalContext.current

    val fallback = remember { buildArtworkSurface(emptyList(), null) }
    val surface by produceState(artworkUri?.let { cache.get(it) } ?: fallback, artworkUri) {
        if (artworkUri.isNullOrBlank()) {
            value = fallback
            return@produceState
        }
        cache.get(artworkUri)?.let {
            value = it
            return@produceState
        }
        val image = context.imageLoader.execute(
            ImageRequest.Builder(context).data(artworkUri).size(64).allowHardware(false).build()
        ) as? SuccessResult
        currentCoroutineContext().ensureActive()
        if (image == null) {
            value = fallback
            return@produceState
        }
        val computed = withContext(Dispatchers.Default) {
            runCatching {
                val palette = Palette.from(image.drawable.toBitmap(64, 64)).generate()
                val tones = palette.swatches.sortedByDescending { it.population }.take(3).map { Color(it.rgb) }
                buildArtworkSurface(tones, artworkUri).also { cache.put(artworkUri, it) }
            }.getOrDefault(fallback)
        }
        currentCoroutineContext().ensureActive()
        value = computed
    }
    return surface
}
