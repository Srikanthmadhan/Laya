package com.example.laya.ui.insights

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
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
    MINIMAL("Minimal", "Monochrome editorial typography & clean numbers"),
    ALBUM_MOSAIC("Album Mosaic", "Album artwork grid framed around your stats"),
    ARTIST_SPOTLIGHT("Artist Spotlight", "Featured artist artwork & signature tracks"),
    LISTENING_PORTRAIT("Listening Portrait", "Daily timeline & rhythm portrait"),
    LANGUAGE_MIX("Language Mix", "Languages & genres weighted by listening time"),
    MIDNIGHT_GLASS("Midnight Glass", "Frosted dark cards with subtle tonal highlights")
}

enum class RecapAspectRatio(val label: String, val widthPx: Int, val heightPx: Int) {
    STORY_9_16("9:16 — Story", 1080, 1920),
    SQUARE_1_1("1:1 — Square", 1080, 1080),
    PORTRAIT_4_5("4:5 — Portrait", 1080, 1350),
    LANDSCAPE_16_9("16:9 — Landscape", 1920, 1080)
}

enum class RecapStatSection(val label: String) {
    OVERVIEW("Overview"),
    TOP_SONGS("Top songs"),
    TOP_ARTISTS("Top artists"),
    TOP_ALBUMS("Top albums"),
    LANGUAGES_GENRES("Languages & genres"),
    HABITS_TIMELINE("Listening habits & timeline"),
    REPLAYS_SKIPS("Replays & skips")
}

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
    val accentArgb: Long = 0xFF10B981L,
    val includedStats: Set<RecapStatSection> = RecapStatSection.entries.toSet(),
    val showArtwork: Boolean = true,
    val showBranding: Boolean = true
)

internal object RecapArtworkRenderer {

    suspend fun loadArtworkBitmaps(
        context: Context,
        recap: LayaRecapData,
        customization: RecapCustomization
    ): Map<String, Bitmap> {
        if (!customization.showArtwork) return emptyMap()
        val urls = buildList {
            recap.topAlbums.forEach { it.artworkUri?.let(::add) }
            recap.topArtists.forEach { it.artworkUri?.let(::add) }
            recap.topSongs.forEach { it.artworkUri?.let(::add) }
        }.distinct().take(12)
        if (urls.isEmpty()) return emptyMap()

        val tileSizePx = 320
        val loader = context.imageLoader
        return coroutineScope {
            urls.map { url ->
                async(Dispatchers.IO) {
                    try {
                        val request = ImageRequest.Builder(context)
                            .data(url)
                            .size(tileSizePx)
                            .allowHardware(false)
                            .networkCachePolicy(CachePolicy.ENABLED)
                            .build()
                        val result = loader.execute(request) as? SuccessResult ?: return@async null
                        url to result.drawable.toBitmap(tileSizePx, tileSizePx, Bitmap.Config.ARGB_8888)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Graceful fallback: missing artwork will render styled monogram tile.
                        null
                    }
                }
            }.awaitAll().filterNotNull().toMap(linkedMapOf())
        }
    }

    fun renderBitmap(
        recap: LayaRecapData,
        customization: RecapCustomization,
        artworkBitmaps: Map<String, Bitmap>
    ): Bitmap {
        val w = customization.aspectRatio.widthPx
        val h = customization.aspectRatio.heightPx
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bg = customization.backgroundArgb.toInt()
        val accent = customization.accentArgb.toInt()
        val lightSurface = ColorUtils.calculateLuminance(bg) > 0.55
        val primaryInk = if (lightSurface) Color.rgb(18, 18, 22) else Color.rgb(245, 245, 247)
        val secondaryInk = if (lightSurface) Color.rgb(88, 88, 98) else Color.rgb(168, 172, 182)
        val cardFill = when (customization.template) {
            RecapTemplate.MIDNIGHT_GLASS -> ColorUtils.blendARGB(bg, primaryInk, 0.09f)
            else -> ColorUtils.blendARGB(bg, primaryInk, 0.06f)
        }
        val borderColor = ColorUtils.setAlphaComponent(primaryInk, if (customization.template == RecapTemplate.MIDNIGHT_GLASS) 46 else 26)

        drawBackground(canvas, w.toFloat(), h.toFloat(), bg, accent, customization.template)

        val scale = min(w, h) / 1080f
        val pad = 56f * scale
        val isLandscape = w > h

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = (if (isLandscape) 46f else 52f) * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 24f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val bodyBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 28f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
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
        val rangeLine = "${recap.startDay.format(dateFormatter)} — ${recap.endDay.format(dateFormatter)} · ${recap.filter.source.label}"
        val heading = when (customization.template) {
            RecapTemplate.ARTIST_SPOTLIGHT -> recap.topArtists.firstOrNull()?.title ?: "Laya Recap"
            RecapTemplate.ALBUM_MOSAIC -> "Album Mosaic"
            RecapTemplate.LISTENING_PORTRAIT -> "Listening Portrait"
            RecapTemplate.LANGUAGE_MIX -> "Language & Sound Mix"
            RecapTemplate.MIDNIGHT_GLASS -> "Midnight Recap"
            RecapTemplate.MINIMAL -> "Laya Recap"
        }

        if (customization.showBranding) {
            headerBottom += drawMultilineText(canvas, "LAYA RECAP · ${customization.template.label.uppercase(Locale.ROOT)}", sectionPaint, pad, headerBottom, w - 2 * pad, 1)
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
            drawVisualHero(canvas, leftRect, recap, customization, artworkBitmaps, cardFill, borderColor, accent, primaryInk, secondaryInk, scale)
            drawMetricsColumn(canvas, rightRect, recap, customization, artworkBitmaps, cardFill, borderColor, accent, bodyBoldPaint, bodyPaint, mutedPaint, sectionPaint, scale)
        } else {
            val heroHeight = when (customization.aspectRatio) {
                RecapAspectRatio.STORY_9_16 -> contentRect.height() * 0.30f
                RecapAspectRatio.PORTRAIT_4_5 -> contentRect.height() * 0.28f
                RecapAspectRatio.SQUARE_1_1 -> contentRect.height() * 0.26f
                RecapAspectRatio.LANDSCAPE_16_9 -> contentRect.height() * 0.30f
            }
            val heroRect = RectF(contentRect.left, contentRect.top, contentRect.right, contentRect.top + heroHeight)
            val bodyRect = RectF(contentRect.left, heroRect.bottom + 20f * scale, contentRect.right, contentRect.bottom)
            drawVisualHero(canvas, heroRect, recap, customization, artworkBitmaps, cardFill, borderColor, accent, primaryInk, secondaryInk, scale)
            drawMetricsColumn(canvas, bodyRect, recap, customization, artworkBitmaps, cardFill, borderColor, accent, bodyBoldPaint, bodyPaint, mutedPaint, sectionPaint, scale)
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
                    val artSize = min(inner.height(), inner.width() * 0.38f)
                    val artRect = RectF(inner.right - artSize, inner.centerY() - artSize / 2f, inner.right, inner.centerY() + artSize / 2f)
                    drawEntryArtwork(canvas, artRect, lead, bitmaps[lead.artworkUri], accent, primaryInk, scale, false)
                    drawHeroNumberSummary(
                        canvas,
                        RectF(inner.left, inner.top, artRect.left - 18f * scale, inner.bottom),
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

        if (RecapStatSection.OVERVIEW in customization.includedStats && hasSpace(100f * scale)) {
            val boxH = 112f * scale
            val rect = RectF(bounds.left, y, bounds.right, y + boxH)
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "OVERVIEW", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            drawMultilineText(
                canvas,
                "${formatMinutes(recap.totalListeningMs)} · ${recap.qualifiedPlayCount} plays · ${recap.uniqueSongs} songs · ${recap.uniqueArtists} artists",
                bodyBold, rect.left + pad, cy, width - 2 * pad, 2
            )
            y = rect.bottom + 14f * scale
        }

        val rankedLists = buildList {
            if (RecapStatSection.TOP_SONGS in customization.includedStats && recap.topSongs.isNotEmpty()) {
                add("TOP SONGS" to recap.topSongs.take(5))
            }
            if (RecapStatSection.TOP_ARTISTS in customization.includedStats && recap.topArtists.isNotEmpty()) {
                add("TOP ARTISTS" to recap.topArtists.take(4))
            }
            if (RecapStatSection.TOP_ALBUMS in customization.includedStats && recap.topAlbums.isNotEmpty()) {
                add("TOP ALBUMS" to recap.topAlbums.take(3))
            }
            if (RecapStatSection.REPLAYS_SKIPS in customization.includedStats && recap.mostReplayedTracks.isNotEmpty()) {
                add("MOST REPLAYED" to recap.mostReplayedTracks.take(3))
            }
        }

        for ((title, rows) in rankedLists) {
            val rowH = 44f * scale
            val visibleRows = rows.takeWhileIndexed { idx ->
                y + 52f * scale + (idx + 1) * rowH <= maxY
            }
            if (visibleRows.isEmpty()) break
            val cardH = 48f * scale + visibleRows.size * rowH + pad
            val rect = RectF(bounds.left, y, bounds.right, y + cardH)
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, title, section, rect.left + pad, cy, width - 2 * pad, 1) + 8f * scale
            visibleRows.forEachIndexed { idx, entry ->
                val textStart = rect.left + pad
                if (customization.showArtwork) {
                    val thumb = RectF(textStart, cy, textStart + 34f * scale, cy + 34f * scale)
                    drawEntryArtwork(canvas, thumb, entry, bitmaps[entry.artworkUri], accent, bodyBold.color, scale, title == "TOP ARTISTS")
                }
                val labelLeft = if (customization.showArtwork) textStart + 44f * scale else textStart
                val metric = "${formatMinutes(entry.listenedMs)} · ${entry.plays}x"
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
            y = rect.bottom + 14f * scale
        }

        if (RecapStatSection.HABITS_TIMELINE in customization.includedStats && hasSpace(96f * scale)) {
            val rect = RectF(bounds.left, y, bounds.right, (y + 104f * scale).coerceAtMost(maxY))
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "HABITS", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            val hourText = recap.mostActiveHour?.let { String.format(Locale.ROOT, "%02d:00", it) } ?: "—"
            val dayText = recap.mostActiveDay?.getDisplayName(TextStyle.SHORT, Locale.getDefault()) ?: "—"
            drawMultilineText(
                canvas,
                "Streak ${recap.currentStreakDays}d · Peak $dayText $hourText · Off ${formatMinutes(recap.offlineListeningMs)} / On ${formatMinutes(recap.onlineListeningMs)}",
                muted, rect.left + pad, cy, width - 2 * pad, 2
            )
            y = rect.bottom + 14f * scale
        }

        if (RecapStatSection.LANGUAGES_GENRES in customization.includedStats &&
            (recap.topLanguages.isNotEmpty() || recap.topGenres.isNotEmpty()) && hasSpace(88f * scale)
        ) {
            val rect = RectF(bounds.left, y, bounds.right, (y + 92f * scale).coerceAtMost(maxY))
            drawCard(canvas, rect, cardFill, borderColor, 18f * scale)
            var cy = rect.top + pad
            cy += drawMultilineText(canvas, "LANGUAGES & GENRES", section, rect.left + pad, cy, width - 2 * pad, 1) + 6f * scale
            val summary = listOfNotNull(
                recap.topLanguages.take(3).takeIf { it.isNotEmpty() }?.joinToString(", ") { it.label },
                recap.topGenres.take(3).takeIf { it.isNotEmpty() }?.joinToString(", ") { it.label }
            ).joinToString(" · ")
            drawMultilineText(canvas, summary, muted, rect.left + pad, cy, width - 2 * pad, 2)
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
            val scaled = Bitmap.createScaledBitmap(bmp, rect.width().toInt().coerceAtLeast(1), rect.height().toInt().coerceAtLeast(1), true)
            val shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = android.graphics.Matrix().apply { setTranslate(rect.left, rect.top) }
            shader.setLocalMatrix(matrix)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
            if (circular) canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, paint)
            else canvas.drawRoundRect(rect, 12f * scale, 12f * scale, paint)
            if (scaled !== bmp) scaled.recycle()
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
