package com.example.laya.ui.insights

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.laya.data.repository.LayaRecapData
import com.example.laya.data.repository.RecapRankedEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.FileOutputStream
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class RecapTemplate(val label: String, val subtitle: String) {
    MINIMAL("Minimal", "Clean typography and generous spacing"),
    ALBUM_MOSAIC("Artwork Collage", "Album artwork grid framed around your stats"),
    ARTIST_SPOTLIGHT("Editorial", "Featured artist artwork & signature tracks"),
    LISTENING_PORTRAIT("Listening Portrait", "Daily timeline & rhythm portrait"),
    LANGUAGE_MIX("Language Mix", "Languages & genres weighted by listening time"),
    MIDNIGHT_GLASS("Monochrome", "Black, white and grey with restrained accents")
}

enum class RecapAspectRatio(val label: String, val widthPx: Int, val heightPx: Int) {
    STORY_9_16("9:16 — Story", 1080, 1920),
    SQUARE_1_1("1:1 — Square", 1080, 1080),
    PORTRAIT_4_5("4:5 — Portrait", 1080, 1350),
    LANDSCAPE_16_9("16:9 — Landscape", 1920, 1080)
}

enum class RecapStatSection(val label: String) {
    OVERVIEW("Overview cover"),
    TOTAL_DURATION("Listening duration"),
    QUALIFIED_PLAYS("Qualified plays"),
    UNIQUE_COUNTS("Unique songs, artists & albums"),
    TOP_SONGS("Top songs"),
    TOP_ARTISTS("Top artists"),
    TOP_ALBUMS("Top albums"),
    LANGUAGES("Top languages"),
    GENRES("Top genres"),
    MOST_REPLAYED("Most replayed"),
    MOST_SKIPPED("Most skipped"),
    STREAKS("Listening streaks"),
    PEAK_HOURS("Peak listening hours"),
    DAILY_TRENDS("Daily trends"),
    MONTHLY_TRENDS("Monthly trends"),
    SOURCE_MIX("Online vs offline"),
    NEW_ARTISTS("Newly discovered artists"),
    LANGUAGES_GENRES("Languages & genres"),
    HABITS_TIMELINE("Listening habits & timeline"),
    REPLAYS_SKIPS("Replays & skips")
}

internal val recapStatSections = RecapStatSection.entries.filterNot { it in setOf(RecapStatSection.LANGUAGES_GENRES, RecapStatSection.HABITS_TIMELINE, RecapStatSection.REPLAYS_SKIPS) }

data class RecapColorPreset(val name: String, val backgroundArgb: Long, val accentArgb: Long)

val recapColorPresets = listOf(
    RecapColorPreset("Obsidian", 0xFF0E0E10L, 0xFFF4F4F5L),
    RecapColorPreset("Emerald Night", 0xFF0B1411L, 0xFF10B981L),
    RecapColorPreset("Indigo Slate", 0xFF0F1322L, 0xFF60A5FAL),
    RecapColorPreset("Warm Clay", 0xFF17110EL, 0xFFF59E0BL),
    RecapColorPreset("Studio Chalk", 0xFFF4F4F0L, 0xFF18181BL)
)

data class RecapCustomization(
    val template: RecapTemplate = RecapTemplate.MINIMAL,
    val aspectRatio: RecapAspectRatio = RecapAspectRatio.STORY_9_16,
    val backgroundArgb: Long = 0xFF0E0E10L,
    val accentArgb: Long = 0xFFF4F4F5L,
    val includedStats: Set<RecapStatSection> = recapStatSections.toSet(),
    val showArtwork: Boolean = true,
    val showBranding: Boolean = true,
    val texture: RecapTexture = RecapTexture.NONE,
    val textureIntensity: Float = 0.35f,
    val artworkPalette: Boolean = false
)

internal object RecapArtworkRenderer {

    private val artworkCache = LruCache<String, Bitmap>(16)

    suspend fun loadArtworkBitmaps(
        context: Context,
        recap: LayaRecapData,
        customization: RecapCustomization,
        page: RecapPage? = null
    ): Map<String, Bitmap> {
        if (!customization.showArtwork) return emptyMap()
        val urls = if (page != null && !page.cover) page.rows.mapNotNull { it.artwork?.artworkUri }.distinct() else buildList {
            recap.topAlbums.forEach { it.artworkUri?.let(::add) }
            recap.topArtists.forEach { it.artworkUri?.let(::add) }
            recap.topSongs.forEach { it.artworkUri?.let(::add) }
            recap.newlyDiscoveredArtists.forEach { it.artworkUri?.let(::add) }
        }.distinct().take(12)
        if (urls.isEmpty()) return emptyMap()

        val cached = linkedMapOf<String, Bitmap>()
        val missing = mutableListOf<String>()
        for (url in urls) {
            val hit = artworkCache.get(url)
            if (hit != null && !hit.isRecycled) cached[url] = hit else missing += url
        }
        if (missing.isEmpty()) return cached

        val tileSizePx = 640
        val loader = context.imageLoader
        val loaded = coroutineScope {
            missing.map { url ->
                async(Dispatchers.IO) {
                    try {
                        val request = ImageRequest.Builder(context)
                            .data(url)
                            .size(tileSizePx)
                            .allowHardware(false)
                            .networkCachePolicy(CachePolicy.ENABLED)
                            .build()
                        val result = loader.execute(request) as? SuccessResult ?: return@async null
                        val decoded = result.drawable.toBitmap(tileSizePx, tileSizePx, Bitmap.Config.ARGB_8888)
                        val copy = decoded.copy(Bitmap.Config.ARGB_8888, false) ?: return@async null
                        artworkCache.put(url, copy)
                        url to copy
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
        for ((url, bmp) in loaded) cached[url] = bmp
        return cached
    }

    fun renderBitmap(
        recap: LayaRecapData,
        customization: RecapCustomization,
        artworkBitmaps: Map<String, Bitmap>,
        resolutionScale: Float = 1f
    ): Bitmap {
        val style = RecapTexturePainter.resolvePalette(customization, artworkBitmaps.values.firstOrNull())
        val w = (style.aspectRatio.widthPx * resolutionScale).toInt().coerceAtLeast(1)
        val h = (style.aspectRatio.heightPx * resolutionScale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bg = style.backgroundArgb.toInt()
        val accent = style.accentArgb.toInt()
        val lightSurface = ColorUtils.calculateLuminance(bg) > 0.55
        val primaryInk = if (lightSurface) Color.rgb(18, 18, 22) else Color.rgb(245, 245, 247)
        val secondaryInk = if (lightSurface) Color.rgb(88, 88, 98) else Color.rgb(168, 172, 182)
        val cardFill = when (style.template) {
            RecapTemplate.MIDNIGHT_GLASS -> ColorUtils.blendARGB(bg, primaryInk, 0.09f)
            else -> ColorUtils.blendARGB(bg, primaryInk, 0.06f)
        }
        val borderColor = ColorUtils.setAlphaComponent(primaryInk, if (style.template == RecapTemplate.MIDNIGHT_GLASS) 46 else 26)

        drawBackground(canvas, w.toFloat(), h.toFloat(), bg, accent, style.template)
        RecapTexturePainter.draw(canvas, w, h, style, artworkBitmaps.values.firstOrNull())

        val scale = min(w, h) / 1080f
        val pad = 56f * scale
        val isLandscape = w > h

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = (if (isLandscape) 46f else 52f) * scale
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 23f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.09f
        }
        val bodyBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 28f * scale
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 24f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 21f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        // Top header bar
        var headerBottom = pad
        val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
        val rangeLine = "${recap.startDay.format(dateFormatter)} \u2014 ${recap.endDay.format(dateFormatter)} \u00B7 ${recap.filter.source.label}"
        val heading = when (style.template) {
            RecapTemplate.ARTIST_SPOTLIGHT -> recap.topArtists.firstOrNull()?.title ?: "Laya Rewind"
            RecapTemplate.ALBUM_MOSAIC -> "Artwork Collage"
            RecapTemplate.LISTENING_PORTRAIT -> "Listening Portrait"
            RecapTemplate.LANGUAGE_MIX -> "Language & Sound Mix"
            RecapTemplate.MIDNIGHT_GLASS -> "Laya Rewind"
            RecapTemplate.MINIMAL -> "Laya Rewind"
        }

        run {
            headerBottom += drawMultilineText(canvas, "LAYA REWIND \u00B7 ${style.template.label.uppercase(Locale.ROOT)}", sectionPaint, pad, headerBottom, w - 2 * pad, 1)
            headerBottom += 6f * scale
        }
        headerBottom += drawMultilineText(canvas, heading, titlePaint, pad, headerBottom, w - 2 * pad, 2)
        headerBottom += 4f * scale
        headerBottom += drawMultilineText(canvas, rangeLine, mutedPaint, pad, headerBottom, w - 2 * pad, 2)
        if (recap.filteredByPlaylistMembership) {
            headerBottom += 4f * scale
            headerBottom += drawMultilineText(
                canvas,
                "Playlist membership filter applied",
                mutedPaint,
                pad,
                headerBottom,
                w - 2 * pad,
                1
            )
        }
        headerBottom += 24f * scale

        val contentRect = RectF(pad, headerBottom, w - pad, h - pad)
        if (isLandscape) {
            val splitX = contentRect.left + contentRect.width() * 0.44f
            val gap = 28f * scale
            val leftRect = RectF(contentRect.left, contentRect.top, splitX - gap / 2f, contentRect.bottom)
            val rightRect = RectF(splitX + gap / 2f, contentRect.top, contentRect.right, contentRect.bottom)
            drawVisualHero(canvas, leftRect, recap, style, artworkBitmaps, cardFill, borderColor, accent, primaryInk, secondaryInk, scale)
            drawMetricsColumn(canvas, rightRect, recap, style, artworkBitmaps, cardFill, borderColor, accent, bodyBoldPaint, bodyPaint, mutedPaint, sectionPaint, scale)
        } else {
            val heroHeight = when (style.aspectRatio) {
                RecapAspectRatio.STORY_9_16 -> contentRect.height() * 0.30f
                RecapAspectRatio.PORTRAIT_4_5 -> contentRect.height() * 0.28f
                RecapAspectRatio.SQUARE_1_1 -> contentRect.height() * 0.26f
                RecapAspectRatio.LANDSCAPE_16_9 -> contentRect.height() * 0.30f
            }
            val heroRect = RectF(contentRect.left, contentRect.top, contentRect.right, contentRect.top + heroHeight)
            val bodyRect = RectF(contentRect.left, heroRect.bottom + 20f * scale, contentRect.right, contentRect.bottom)
            drawVisualHero(canvas, heroRect, recap, style, artworkBitmaps, cardFill, borderColor, accent, primaryInk, secondaryInk, scale)
            drawMetricsColumn(canvas, bodyRect, recap, style, artworkBitmaps, cardFill, borderColor, accent, bodyBoldPaint, bodyPaint, mutedPaint, sectionPaint, scale)
        }

        return bitmap
    }

    /** Detail sheets use the same background, palette, artwork and text engine as the cover. */
    fun renderPageBitmap(
        recap: LayaRecapData, customization: RecapCustomization, page: RecapPage,
        artworks: Map<String, Bitmap>, resolutionScale: Float = 1f
    ): Bitmap {
        val style = RecapTexturePainter.resolvePalette(customization, artworks.values.firstOrNull())
        if (page.cover) return renderBitmap(recap, style, artworks, resolutionScale)
        val w = (style.aspectRatio.widthPx * resolutionScale).toInt().coerceAtLeast(1)
        val h = (style.aspectRatio.heightPx * resolutionScale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bg = style.backgroundArgb.toInt()
        val accent = style.accentArgb.toInt()
        val light = ColorUtils.calculateLuminance(bg) > 0.55
        val ink = if (light) Color.rgb(20, 20, 24) else Color.rgb(245, 245, 245)
        val muted = if (light) Color.rgb(75, 75, 80) else Color.rgb(185, 185, 190)
        drawBackground(canvas, w.toFloat(), h.toFloat(), bg, accent, style.template)
        RecapTexturePainter.draw(canvas, w, h, style, artworks.values.firstOrNull())
        val scale = min(w, h) / 1080f
        val pad = 64f * scale
        val width = w - pad * 2
        fun type(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * scale
            this.color = color
            typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val titlePaint = type(if (style.template == RecapTemplate.ARTIST_SPOTLIGHT) 66f else 52f, ink, true)
        val labelPaint = type(24f, accent, true)
        val body = type(32f, ink, true)
        val detail = type(24f, muted)
        var y = pad
        y += drawMultilineText(canvas, "LAYA REWIND", labelPaint, pad, y, width, 1) + 10 * scale
        y += drawMultilineText(canvas, page.title, titlePaint, pad, y, width, 2) + 8 * scale
        y += drawMultilineText(canvas, "${recap.startDay} \u00B7 ${recap.endDay} \u00B7 ${recap.filter.source.label}", detail, pad, y, width, 2) + 30 * scale
        val rowHeight = ((h - pad - y) / page.rows.size.coerceAtLeast(1)).coerceAtMost(174f * scale)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(ink, 32); strokeWidth = scale }
        page.rows.forEach { row ->
            val artSize = min(72f * scale, rowHeight - 16f * scale)
            val artwork = row.artwork?.takeIf { style.showArtwork }
            if (artwork != null && artSize > 0) drawEntryArtwork(canvas,
                RectF(pad, y + 8 * scale, pad + artSize, y + 8 * scale + artSize), artwork,
                artworks[artwork.artworkUri], accent, ink, scale, false)
            val x = if (artwork != null) pad + artSize + 18 * scale else pad
            val textWidth = w - pad - x
            val next = y + rowHeight
            var ty = y + 6 * scale
            ty += drawMultilineText(canvas, row.title, body, x, ty, textWidth, 2)
            if (row.detail.isNotBlank()) ty += drawMultilineText(canvas, row.detail, detail, x, ty, textWidth, 1)
            drawMultilineText(canvas, row.value, detail, x, ty, textWidth, 2)
            canvas.drawLine(pad, next - 6 * scale, w - pad, next - 6 * scale, line)
            y = next
        }
        return bitmap
    }

    suspend fun exportToMediaStore(
        context: Context,
        bitmap: Bitmap,
        fileName: String = "laya-recap-${System.currentTimeMillis()}.png"
    ): Uri {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Laya Recaps")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create image entry in gallery")
            resolver.openOutputStream(uri)?.use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG compression failed" }
            } ?: error("Could not open MediaStore stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Laya Recaps")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG compression failed" }
            }
            val values = ContentValues().apply {
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, outFile.absolutePath)
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            }
            return resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: Uri.fromFile(outFile)
        }
    }

    fun writeShareCachePng(
        context: Context,
        bitmap: Bitmap,
        fileName: String = "laya-recap-share.png"
    ): Uri {
        val dir = File(context.cacheDir, "recap").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG compression failed" }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private fun drawBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        bg: Int,
        accent: Int,
        template: RecapTemplate
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (template) {
            RecapTemplate.MINIMAL -> canvas.drawColor(bg)
            RecapTemplate.ARTIST_SPOTLIGHT -> {
                canvas.drawColor(bg)
                paint.color = ColorUtils.setAlphaComponent(accent, 26)
                canvas.drawRect(w * .78f, 0f, w, h, paint)
                canvas.drawCircle(w * .95f, h * .08f, min(w, h) * .23f, paint)
            }
            RecapTemplate.MIDNIGHT_GLASS -> {
                val top = ColorUtils.blendARGB(bg, accent, 0.14f)
                paint.shader = LinearGradient(0f, 0f, w, h, top, bg, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = RadialGradient(
                    w * 0.82f, h * 0.18f, max(w, h) * 0.52f,
                    ColorUtils.setAlphaComponent(accent, 58), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            else -> {
                val end = ColorUtils.blendARGB(bg, Color.BLACK, 0.18f)
                paint.shader = LinearGradient(0f, 0f, 0f, h, bg, end, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
                paint.color = ColorUtils.setAlphaComponent(accent, 22)
                canvas.drawCircle(w * 0.88f, h * 0.12f, min(w, h) * 0.28f, paint)
            }
        }
    }

    private fun drawVisualHero(
        canvas: Canvas,
        bounds: RectF,
        recap: LayaRecapData,
        customization: RecapCustomization,
        bitmaps: Map<String, Bitmap>,
        cardFill: Int,
        borderColor: Int,
        accent: Int,
        primaryInk: Int,
        secondaryInk: Int,
        scale: Float
    ) {
        drawCard(canvas, bounds, cardFill, borderColor, 24f * scale)
        val inner = RectF(bounds.left + 22f * scale, bounds.top + 22f * scale, bounds.right - 22f * scale, bounds.bottom - 22f * scale)

        when (customization.template) {
            RecapTemplate.ALBUM_MOSAIC -> {
                val albums = recap.topAlbums.ifEmpty { recap.topSongs }.take(4)
                if (customization.showArtwork && albums.isNotEmpty()) {
                    val cols = 2
                    val rows = if (albums.size <= 2 && inner.width() > inner.height()) 1 else 2
                    val cellGap = 12f * scale
                    val cellSize = min(
                        (inner.width() - cellGap * (cols - 1)) / cols,
                        (inner.height() - cellGap * (rows - 1)) / rows
                    )
                    val startX = inner.centerX() - (cols * cellSize + (cols - 1) * cellGap) / 2f
                    val startY = inner.centerY() - (rows * cellSize + (rows - 1) * cellGap) / 2f
                    albums.forEachIndexed { idx, entry ->
                        val r = idx / cols
                        val c = idx % cols
                        if (r < rows) {
                            val tile = RectF(
                                startX + c * (cellSize + cellGap),
                                startY + r * (cellSize + cellGap),
                                startX + c * (cellSize + cellGap) + cellSize,
                                startY + r * (cellSize + cellGap) + cellSize
                            )
                            drawEntryArtwork(canvas, tile, entry, bitmaps[entry.artworkUri], accent, primaryInk, scale, false)
                        }
                    }
                } else {
                    drawHeroNumberSummary(canvas, inner, recap, accent, primaryInk, secondaryInk, scale)
                }
            }
            RecapTemplate.ARTIST_SPOTLIGHT -> {
                val topArtist = recap.topArtists.firstOrNull()
                if (topArtist != null) {
                    val artSize = min(inner.height(), inner.width() * 0.44f)
                    val artRect = RectF(inner.left, inner.centerY() - artSize / 2f, inner.left + artSize, inner.centerY() + artSize / 2f)
                    if (customization.showArtwork) {
                        drawEntryArtwork(canvas, artRect, topArtist, bitmaps[topArtist.artworkUri], accent, primaryInk, scale, true)
                    }
                    val textLeft = if (customization.showArtwork) artRect.right + 22f * scale else inner.left
                    val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = primaryInk; textSize = 36f * scale; typeface = Typeface.DEFAULT_BOLD
                    }
                    val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = secondaryInk; textSize = 23f * scale
                    }
                    val accP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent; textSize = 22f * scale; typeface = Typeface.DEFAULT_BOLD
                    }
                    var ty = inner.top + 8f * scale
                    ty += drawMultilineText(canvas, "FEATURED ARTIST", accP, textLeft, ty, inner.right - textLeft, 1) + 8f * scale
                    ty += drawMultilineText(canvas, topArtist.title, titleP, textLeft, ty, inner.right - textLeft, 2) + 8f * scale
                    drawMultilineText(
                        canvas,
                        "${formatMinutes(topArtist.listenedMs)} listened · ${topArtist.plays} plays",
                        subP,
                        textLeft,
                        ty,
                        inner.right - textLeft,
                        2
                    )
                } else {
                    drawHeroNumberSummary(canvas, inner, recap, accent, primaryInk, secondaryInk, scale)
                }
            }
            RecapTemplate.LISTENING_PORTRAIT -> {
                drawTimelineChart(canvas, inner, recap, accent, primaryInk, secondaryInk, scale)
            }
            RecapTemplate.LANGUAGE_MIX -> {
                drawLanguageBars(canvas, inner, recap, accent, primaryInk, secondaryInk, scale)
            }
            RecapTemplate.MINIMAL, RecapTemplate.MIDNIGHT_GLASS -> {
                val lead = recap.topSongs.firstOrNull() ?: recap.topArtists.firstOrNull()
                if (customization.showArtwork && lead != null && inner.width() >= 320f * scale) {
                    val artSize = min(inner.height() * 0.90f, inner.width() * 0.36f)
                    val artRect = RectF(inner.right - artSize, inner.centerY() - artSize / 2f, inner.right, inner.centerY() + artSize / 2f)
                    val backing = recap.topAlbums.firstOrNull { it.artworkUri != null && it.artworkUri != lead.artworkUri }
                        ?: recap.topSongs.getOrNull(1)
                    if (backing != null) {
                        val backRect = RectF(artRect).apply { offset(-18f * scale, -14f * scale) }
                        drawEntryArtwork(canvas, backRect, backing, bitmaps[backing.artworkUri], accent, primaryInk, scale, false)
                    }
                    drawEntryArtwork(canvas, artRect, lead, bitmaps[lead.artworkUri], accent, primaryInk, scale, false)
                    drawHeroNumberSummary(
                        canvas,
                        RectF(inner.left, inner.top, artRect.left - 24f * scale, inner.bottom),
                        recap, accent, primaryInk, secondaryInk, scale
                    )
                } else {
                    drawHeroNumberSummary(canvas, inner, recap, accent, primaryInk, secondaryInk, scale)
                }
            }
        }
    }

    private fun drawHeroNumberSummary(
        canvas: Canvas,
        bounds: RectF,
        recap: LayaRecapData,
        accent: Int,
        primaryInk: Int,
        secondaryInk: Int,
        scale: Float
    ) {
        val bigPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 62f * scale
            typeface = Typeface.DEFAULT_BOLD
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 26f * scale
            typeface = Typeface.DEFAULT_BOLD
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 21f * scale
        }
        var y = bounds.top + 8f * scale
        y += drawMultilineText(canvas, formatMinutes(recap.totalListeningMs), bigPaint, bounds.left, y, bounds.width(), 1)
        y += 6f * scale
        y += drawMultilineText(
            canvas,
            "${recap.qualifiedPlayCount} plays · ${recap.uniqueSongs} tracks",
            labelPaint, bounds.left, y, bounds.width(), 2
        )
        y += 8f * scale
        drawMultilineText(
            canvas,
            "${recap.uniqueArtists} artists · Avg ${formatMinutes(recap.averageDailyListeningMs)}/day",
            subPaint, bounds.left, y, bounds.width(), 2
        )
    }

    private fun drawTimelineChart(
        canvas: Canvas,
        bounds: RectF,
        recap: LayaRecapData,
        accent: Int,
        primaryInk: Int,
        secondaryInk: Int,
        scale: Float
    ) {
        val headP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk; textSize = 26f * scale; typeface = Typeface.DEFAULT_BOLD
        }
        val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk; textSize = 20f * scale
        }
        var y = bounds.top
        y += drawMultilineText(canvas, "Listening timeline", headP, bounds.left, y, bounds.width(), 1) + 4f * scale
        y += drawMultilineText(
            canvas,
            "Streak ${recap.currentStreakDays}d (best ${recap.longestStreakDays}d) · ${formatMinutes(recap.totalListeningMs)} total",
            subP, bounds.left, y, bounds.width(), 1
        ) + 14f * scale

        val points = recap.timeline.takeLast(14)
        if (points.isEmpty()) {
            drawMultilineText(canvas, "No listening events recorded in this window.", subP, bounds.left, y + 12f * scale, bounds.width(), 2)
            return
        }
        val chartTop = y
        val chartBottom = bounds.bottom - 24f * scale
        val maxMs = points.maxOf { it.totalMs }.coerceAtLeast(1L).toFloat()
        val gap = 6f * scale
        val barW = ((bounds.width() - gap * (points.size - 1)) / points.size).coerceAtLeast(6f * scale)
        val offlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.blendARGB(accent, primaryInk, 0.35f) }
        val onlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        points.forEachIndexed { idx, pt ->
            val left = bounds.left + idx * (barW + gap)
            val totalH = ((pt.totalMs / maxMs) * (chartBottom - chartTop)).coerceAtLeast(4f * scale)
            val top = chartBottom - totalH
            val onH = if (pt.totalMs > 0L) (pt.onlineMs.toFloat() / pt.totalMs) * totalH else 0f
            canvas.drawRoundRect(RectF(left, top, left + barW, chartBottom), 4f * scale, 4f * scale, offlinePaint)
            if (onH > 0f) {
                canvas.drawRoundRect(RectF(left, top, left + barW, top + onH), 4f * scale, 4f * scale, onlinePaint)
            }
        }
    }

    private fun drawLanguageBars(
        canvas: Canvas,
        bounds: RectF,
        recap: LayaRecapData,
        accent: Int,
        primaryInk: Int,
        secondaryInk: Int,
        scale: Float
    ) {
        val headP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk; textSize = 26f * scale; typeface = Typeface.DEFAULT_BOLD
        }
        val rowP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk; textSize = 21f * scale; typeface = Typeface.DEFAULT_BOLD
        }
        val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk; textSize = 19f * scale
        }
        var y = bounds.top
        y += drawMultilineText(canvas, "Language mix", headP, bounds.left, y, bounds.width(), 1) + 12f * scale
        val langs = recap.topLanguages.take(4)
        if (langs.isEmpty()) {
            drawMultilineText(canvas, "No language metadata recorded yet.", subP, bounds.left, y, bounds.width(), 2)
            return
        }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(primaryInk, 28) }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        for (lang in langs) {
            if (y + 38f * scale > bounds.bottom) break
            val pct = (lang.share * 100).toInt()
            y += drawMultilineText(canvas, "${lang.label} · ${formatMinutes(lang.listenedMs)} ($pct%)", rowP, bounds.left, y, bounds.width(), 1) + 6f * scale
            val barRect = RectF(bounds.left, y, bounds.right, y + 10f * scale)
            canvas.drawRoundRect(barRect, 5f * scale, 5f * scale, trackPaint)
            val fillRight = bounds.left + bounds.width() * lang.share.coerceIn(0.03f, 1f)
            canvas.drawRoundRect(RectF(bounds.left, y, fillRight, y + 10f * scale), 5f * scale, 5f * scale, barPaint)
            y += 22f * scale
        }
    }

    private fun drawMetricsColumn(
        canvas: Canvas,
        bounds: RectF,
        recap: LayaRecapData,
        customization: RecapCustomization,
        bitmaps: Map<String, Bitmap>,
        cardFill: Int,
        borderColor: Int,
        accent: Int,
        bodyBold: TextPaint,
        body: TextPaint,
        muted: TextPaint,
        section: TextPaint,
        scale: Float
    ) {
        var y = bounds.top
        val maxY = bounds.bottom
        val width = bounds.width()
        val pad = 16f * scale

        fun hasSpace(needed: Float): Boolean = y + needed <= maxY

        val stats = customization.includedStats
        val overviewEnabled = RecapStatSection.OVERVIEW in stats
        val overviewParts = buildList {
            if (overviewEnabled || RecapStatSection.TOTAL_DURATION in stats) add(formatMinutes(recap.totalListeningMs))
            if (overviewEnabled || RecapStatSection.QUALIFIED_PLAYS in stats) add("${recap.qualifiedPlayCount} plays")
            if (overviewEnabled || RecapStatSection.UNIQUE_COUNTS in stats) {
                add("${recap.uniqueSongs} songs")
                add("${recap.uniqueArtists} artists")
                if (recap.uniqueAlbums > 0) add("${recap.uniqueAlbums} albums")
            }
        }
        if (overviewParts.isNotEmpty() && hasSpace(100f * scale)) {
            val boxH = 108f * scale
            val rect = RectF(bounds.left, y, bounds.right, y + boxH)
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "OVERVIEW", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            drawMultilineText(
                canvas,
                overviewParts.joinToString(" \u00B7 "),
                bodyBold, rect.left + pad, cy, width - 2 * pad, 2
            )
            y = rect.bottom + 12f * scale
        }

        val rankedLists = buildList {
            if (RecapStatSection.TOP_SONGS in stats && recap.topSongs.isNotEmpty()) {
                add("TOP SONGS (${recap.topSongs.size})" to recap.topSongs)
            }
            if (RecapStatSection.TOP_ARTISTS in stats && recap.topArtists.isNotEmpty()) {
                add("TOP ARTISTS (${recap.topArtists.size})" to recap.topArtists)
            }
            if (RecapStatSection.TOP_ALBUMS in stats && recap.topAlbums.isNotEmpty()) {
                add("TOP ALBUMS (${recap.topAlbums.size})" to recap.topAlbums)
            }
            if ((RecapStatSection.MOST_REPLAYED in stats || RecapStatSection.REPLAYS_SKIPS in stats) &&
                recap.mostReplayedTracks.isNotEmpty()
            ) {
                add("MOST REPLAYED" to recap.mostReplayedTracks)
            }
            if ((RecapStatSection.MOST_SKIPPED in stats || RecapStatSection.REPLAYS_SKIPS in stats) &&
                recap.mostSkippedTracks.isNotEmpty()
            ) {
                add("MOST SKIPPED" to recap.mostSkippedTracks)
            }
            if (RecapStatSection.NEW_ARTISTS in stats && recap.newlyDiscoveredArtists.isNotEmpty()) {
                add("NEW DISCOVERIES" to recap.newlyDiscoveredArtists)
            }
        }
        val rowCapPerCard = when {
            rankedLists.size >= 3 -> 3
            rankedLists.size == 2 -> 4
            else -> 6
        }

        for ((title, rows) in rankedLists) {
            val rowH = 42f * scale
            val cappedRows = rows.take(rowCapPerCard)
            val visibleRows = cappedRows.takeWhileIndexed { idx ->
                y + 52f * scale + (idx + 1) * rowH <= maxY
            }
            if (visibleRows.isEmpty()) break
            val cardH = 46f * scale + visibleRows.size * rowH + pad
            val rect = RectF(bounds.left, y, bounds.right, y + cardH)
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, title, section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            visibleRows.forEachIndexed { idx, entry ->
                val textStart = rect.left + pad
                val circularArt = title.startsWith("TOP ARTISTS") || title.startsWith("NEW DISCOVERIES")
                if (customization.showArtwork) {
                    val thumb = RectF(textStart, cy, textStart + 34f * scale, cy + 34f * scale)
                    drawEntryArtwork(canvas, thumb, entry, bitmaps[entry.artworkUri], accent, bodyBold.color, scale, circularArt)
                }
                val labelLeft = if (customization.showArtwork) textStart + 44f * scale else textStart
                val metric = if (title == "MOST SKIPPED") "${entry.skips} skips"
                else "${formatMinutes(entry.listenedMs)} \u00B7 ${entry.plays}x"
                val metricW = muted.measureText(metric) + 12f * scale
                drawMultilineText(
                    canvas,
                    "${idx + 1}. ${entry.title}",
                    body,
                    labelLeft,
                    cy + 2f * scale,
                    (rect.right - pad - metricW - labelLeft).coerceAtLeast(60f * scale),
                    1
                )
                drawMultilineText(canvas, metric, muted, rect.right - pad - metricW + 6f * scale, cy + 4f * scale, metricW, 1)
                cy += rowH
            }
            y = rect.bottom + 12f * scale
        }

        val habitsParts = buildList {
            if (RecapStatSection.HABITS_TIMELINE in stats || RecapStatSection.STREAKS in stats) {
                add("Streak ${recap.currentStreakDays}d (best ${recap.longestStreakDays}d)")
            }
            if (RecapStatSection.HABITS_TIMELINE in stats || RecapStatSection.PEAK_HOURS in stats) {
                val hourText = recap.mostActiveHour?.let { String.format(Locale.ROOT, "%02d:00", it) } ?: "\u2014"
                val dayText = recap.mostActiveDay?.getDisplayName(TextStyle.SHORT, Locale.getDefault()) ?: "\u2014"
                add("Peak $dayText $hourText")
            }
            if (RecapStatSection.HABITS_TIMELINE in stats || RecapStatSection.SOURCE_MIX in stats) {
                add("Off ${formatMinutes(recap.offlineListeningMs)} / On ${formatMinutes(recap.onlineListeningMs)}")
            }
            if (RecapStatSection.DAILY_TRENDS in stats && recap.timeline.isNotEmpty()) {
                add("${recap.timeline.size} active days")
            }
            if (RecapStatSection.MONTHLY_TRENDS in stats && recap.timeline.isNotEmpty()) {
                val months = recap.timeline.mapTo(mutableSetOf()) { java.time.YearMonth.from(it.day) }.size
                add("$months active months")
            }
        }
        if (habitsParts.isNotEmpty() && hasSpace(92f * scale)) {
            val rect = RectF(bounds.left, y, bounds.right, (y + 98f * scale).coerceAtMost(maxY))
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "HABITS & TRENDS", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            drawMultilineText(
                canvas,
                habitsParts.joinToString(" \u00B7 "),
                muted, rect.left + pad, cy, width - 2 * pad, 2
            )
            y = rect.bottom + 12f * scale
        }

        val showLanguages = RecapStatSection.LANGUAGES_GENRES in stats || RecapStatSection.LANGUAGES in stats
        val showGenres = RecapStatSection.LANGUAGES_GENRES in stats || RecapStatSection.GENRES in stats
        val mixParts = listOfNotNull(
            recap.topLanguages.take(3).takeIf { showLanguages && it.isNotEmpty() }?.joinToString(", ") { it.label },
            recap.topGenres.take(3).takeIf { showGenres && it.isNotEmpty() }?.joinToString(", ") { it.label }
        )
        if (mixParts.isNotEmpty() && hasSpace(88f * scale)) {
            val rect = RectF(bounds.left, y, bounds.right, (y + 92f * scale).coerceAtMost(maxY))
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "LANGUAGES & GENRES", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            drawMultilineText(canvas, mixParts.joinToString(" \u00B7 "), muted, rect.left + pad, cy, width - 2 * pad, 2)
        }
    }

    private fun drawCard(canvas: Canvas, rect: RectF, fillColor: Int, strokeColor: Int, radius: Float) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        canvas.drawRoundRect(rect, radius, radius, fill)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(rect, radius, radius, stroke)
    }

    private fun drawEntryArtwork(
        canvas: Canvas,
        rect: RectF,
        entry: RecapRankedEntry,
        bmp: Bitmap?,
        accent: Int,
        ink: Int,
        scale: Float,
        circular: Boolean
    ) {
        if (bmp != null && !bmp.isRecycled) {
            val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = Matrix().apply {
                setRectToRect(
                    RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat()),
                    rect,
                    Matrix.ScaleToFit.FILL
                )
            }
            shader.setLocalMatrix(matrix)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
            if (circular) canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, paint)
            else canvas.drawRoundRect(rect, 12f * scale, 12f * scale, paint)
        } else {
            val fallbackFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(accent, 44) }
            if (circular) canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, fallbackFill)
            else canvas.drawRoundRect(rect, 12f * scale, 12f * scale, fallbackFill)
            val glyph = entry.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                textAlign = Paint.Align.CENTER
                textSize = rect.height() * 0.42f
                typeface = Typeface.DEFAULT_BOLD
            }
            val baseY = rect.centerY() - (p.descent() + p.ascent()) / 2f
            canvas.drawText(glyph, rect.centerX(), baseY, p)
        }
    }

    private fun drawMultilineText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        x: Float,
        y: Float,
        width: Float,
        maxLines: Int
    ): Float {
        if (text.isBlank() || width <= 4f) return 0f
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private fun formatMinutes(ms: Long): String {
        val totalMinutes = ms / 60_000L
        return if (totalMinutes >= 60) "${totalMinutes / 60}h ${totalMinutes % 60}m" else "${totalMinutes}m"
    }

    private inline fun <T> List<T>.takeWhileIndexed(predicate: (Int) -> Boolean): List<T> {
        val out = ArrayList<T>()
        for (i in indices) {
            if (!predicate(i)) break
            out.add(this[i])
        }
        return out
    }
}
