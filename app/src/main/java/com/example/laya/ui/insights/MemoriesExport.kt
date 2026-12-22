package com.example.laya.ui.insights

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.laya.R
import com.example.laya.data.repository.UnifiedInsightsReport
import kotlinx.coroutines.CancellationException
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal object MemoriesExport {
    private const val CELL = 200
    private const val GAP = 12
    private const val MARGIN = 48
    private const val TOP = 220
    private const val WIDTH = MARGIN * 2 + CELL * 7 + GAP * 6

    suspend fun write(context: Context, uri: Uri, month: YearMonth, report: UnifiedInsightsReport, artworkMode: Boolean = true) {
        val offset = month.atDay(1).dayOfWeek.value - 1
        val rows = (offset + month.lengthOfMonth() + 6) / 7
        val height = TOP + CELL * rows + GAP * (rows - 1) + MARGIN
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(16, 16, 16))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.WHITE
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textSize = 54f
            canvas.drawText("Laya Memories", MARGIN.toFloat(), 74f, paint)
            paint.textSize = 31f
            paint.color = Color.LTGRAY
            canvas.drawText("${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year} · ${report.filter.label}",
                MARGIN.toFloat(), 123f, paint)
            context.getDrawable(R.drawable.logo)?.let { logo ->
                logo.setBounds(WIDTH - MARGIN - 80, 35, WIDTH - MARGIN, 115)
                logo.draw(canvas)
            }
            paint.textSize = 27f
            paint.color = Color.LTGRAY
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { index, label ->
                canvas.drawText(label, (MARGIN + index * (CELL + GAP)).toFloat(), 194f, paint)
            }
            val covers = HashMap<String, Bitmap?>()
            val peak = report.calendarDays.values.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L
            for (day in 1..month.lengthOfMonth()) {
                val index = offset + day - 1
                val left = MARGIN + index % 7 * (CELL + GAP)
                val top = TOP + index / 7 * (CELL + GAP)
                val destination = Rect(left, top, left + CELL, top + CELL)
                val detail = report.calendarDays[month.atDay(day)]
                val artwork = detail?.artworkUri.takeIf { artworkMode }
                val cover = artwork?.let { source ->
                    if (covers.containsKey(source)) covers[source] else {
                        val result = try {
                            context.imageLoader.execute(ImageRequest.Builder(context).data(source).size(CELL)
                                .allowHardware(false).build()) as? SuccessResult
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        result?.drawable?.toBitmap(CELL, CELL).also { covers[source] = it }
                    }
                }
                paint.color = if (!artworkMode && (detail?.listenedMs ?: 0) > 0) {
                    val intensity = (detail!!.listenedMs.toDouble() / peak).coerceIn(0.0, 1.0)
                    val accent = if (report.filter == com.example.laya.data.repository.InsightsSourceFilter.ONLINE)
                        Color.rgb(145, 182, 220) else Color.WHITE
                    androidx.core.graphics.ColorUtils.blendARGB(Color.rgb(36, 36, 36), accent, (.15 + .85 * intensity).toFloat())
                } else Color.rgb(36, 36, 36)
                canvas.drawRect(destination, paint)
                if (cover != null) {
                    paint.color = Color.WHITE
                    canvas.drawBitmap(cover, null, destination, paint)
                }
                paint.color = Color.argb(190, 0, 0, 0)
                canvas.drawRoundRect(RectF(left + 8f, top + 8f, left + 60f, top + 51f), 10f, 10f, paint)
                paint.color = Color.WHITE
                paint.textSize = 29f
                canvas.drawText(day.toString(), left + 16f, top + 38f, paint)
            }
            context.contentResolver.openOutputStream(uri)?.use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Unable to encode calendar" }
            } ?: error("Unable to open calendar destination")
        } finally {
            bitmap.recycle()
        }
    }
}
