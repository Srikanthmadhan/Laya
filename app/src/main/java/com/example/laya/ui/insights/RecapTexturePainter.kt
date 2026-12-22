package com.example.laya.ui.insights

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import java.util.Random
import kotlin.math.roundToInt

enum class RecapTexture(val label: String) {
    NONE("None"), FILM_GRAIN("Film grain"), PAPER("Paper"), HALFTONE("Halftone"),
    GAUSSIAN_NOISE("Gaussian noise"), FROSTED_GLASS("Frosted glass"), GEOMETRIC("Geometric"),
    VINTAGE_PRINT("Vintage print"), ARTWORK_AMBIENT("Artwork ambient")
}

internal object RecapTexturePainter {
    private const val SIZE = 128
    private val tiles = mutableMapOf<RecapTexture, Bitmap>()

    @Synchronized
    private fun tile(texture: RecapTexture): Bitmap = tiles.getOrPut(texture) {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val random = Random(8917L + texture.ordinal)
        val pixels = IntArray(SIZE * SIZE) { index ->
            val x = index % SIZE
            val y = index / SIZE
            val value = when (texture) {
                RecapTexture.GAUSSIAN_NOISE -> (random.nextGaussian() * 28).roundToInt()
                RecapTexture.PAPER -> (random.nextGaussian() * 10).roundToInt() + if ((x + y * 3) % 17 == 0) 18 else 0
                RecapTexture.VINTAGE_PRINT -> (random.nextGaussian() * 16).roundToInt() + if (y % 8 == 0) -24 else 0
                RecapTexture.FROSTED_GLASS -> (random.nextGaussian() * 8).roundToInt()
                RecapTexture.FILM_GRAIN -> random.nextInt(41) - 20
                RecapTexture.HALFTONE -> if ((x % 8 - 4) * (x % 8 - 4) + (y % 8 - 4) * (y % 8 - 4) < 5) 42 else 0
                RecapTexture.GEOMETRIC -> if ((x + y) % 32 == 0 || (x - y).mod(32) == 0) 32 else 0
                else -> 0
            }
            val ink = if (value < 0) 0 else 255
            Color.argb(kotlin.math.abs(value).coerceAtMost(100), ink, ink, ink)
        }
        bitmap.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        bitmap
    }

    private fun sampleArtwork(artwork: Bitmap?): Int? = artwork?.takeUnless { it.isRecycled }?.let { image ->
        val colors = (1..3).flatMap { y -> (1..3).map { x -> image.getPixel(image.width * x / 4, image.height * y / 4) } }
        Color.rgb(colors.sumOf(Color::red) / colors.size, colors.sumOf(Color::green) / colors.size, colors.sumOf(Color::blue) / colors.size)
    }

    fun resolvePalette(style: RecapCustomization, artwork: Bitmap?): RecapCustomization {
        if (style.template == RecapTemplate.MIDNIGHT_GLASS) return style.copy(
            backgroundArgb = 0xFF101010L, accentArgb = 0xFFF4F4F4L, artworkPalette = false)
        if (!style.artworkPalette) return style
        val sampled = sampleArtwork(artwork) ?: return style
        val background = ColorUtils.blendARGB(style.backgroundArgb.toInt(), sampled, 0.24f)
        val target = if (ColorUtils.calculateLuminance(background) > 0.55) Color.BLACK else Color.WHITE
        val accent = ColorUtils.blendARGB(sampled, target, 0.65f)
        return style.copy(backgroundArgb = background.toLong() and 0xffffffffL, accentArgb = accent.toLong() and 0xffffffffL)
    }

    fun draw(canvas: Canvas, width: Int, height: Int, style: RecapCustomization, artwork: Bitmap?) {
        val intensity = style.textureIntensity.coerceIn(0f, 1f)
        if (style.texture == RecapTexture.NONE || intensity == 0f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (style.texture == RecapTexture.ARTWORK_AMBIENT || style.texture == RecapTexture.FROSTED_GLASS) {
            val sampled = sampleArtwork(artwork) ?: style.accentArgb.toInt()
            val tone = ColorUtils.blendARGB(style.backgroundArgb.toInt(), sampled, 0.5f)
            paint.shader = RadialGradient(width * 0.75f, height * 0.25f, maxOf(width, height) * 0.85f,
                ColorUtils.setAlphaComponent(tone, (160 * intensity).roundToInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            if (style.texture == RecapTexture.ARTWORK_AMBIENT) return
        }
        paint.shader = BitmapShader(tile(style.texture), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        paint.alpha = (255 * intensity).roundToInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}
