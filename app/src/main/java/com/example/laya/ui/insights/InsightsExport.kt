package com.example.laya.ui.insights

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.laya.data.repository.InsightsSelection
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.UnifiedInsightsReport
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale

internal enum class AnalyticsFormat(val label: String, val mime: String, val extension: String) {
    HTML("Visual report", "text/html", "html"),
    JSON("JSON", "application/json", "json"),
    CSV("CSV", "text/csv", "csv")
}

internal enum class AnalyticsSection(val label: String) {
    OVERVIEW("Overview"),
    TRACKS("Songs"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    GENRES("Genres"),
    LANGUAGES("Languages"),
    DAILY("Daily listening"),
    RECOMMENDATIONS("Recommendations")
}

internal data class AnalyticsExportOptions(
    val source: InsightsSourceFilter,
    val start: LocalDate,
    val end: LocalDate,
    val selection: InsightsSelection = InsightsSelection(),
    val sections: Set<AnalyticsSection> = AnalyticsSection.entries.toSet(),
    val format: AnalyticsFormat = AnalyticsFormat.HTML,
    val includeArtwork: Boolean = true,
    val fetchArtwork: Boolean = false
)

@Serializable
internal data class AnalyticsExportRow(
    val section: String,
    val name: String,
    val detail: String = "",
    val listenedMs: Long? = null,
    val plays: Int? = null,
    val artwork: String? = null
)

@Serializable
internal data class AnalyticsExportDocument(
    val title: String = "Laya Listening Analytics",
    val source: String,
    val from: String,
    val through: String,
    val filters: Map<String, String>,
    val rows: List<AnalyticsExportRow>
)

internal object InsightsExports {
    private const val MAX_ARTWORK = 150
    private val json = Json { prettyPrint = true }

    suspend fun artwork(
        context: Context,
        report: UnifiedInsightsReport,
        options: AnalyticsExportOptions
    ): Map<String, String> {
        if (!options.includeArtwork || options.format == AnalyticsFormat.CSV) return emptyMap()
        val sources = buildList {
            if (AnalyticsSection.TRACKS in options.sections) addAll(report.topTracks)
            if (AnalyticsSection.ARTISTS in options.sections) addAll(report.topArtists)
            if (AnalyticsSection.ALBUMS in options.sections) addAll(report.topAlbums)
        }.mapNotNull { it.artworkUri }.distinct().take(MAX_ARTWORK)
        val pictures = linkedMapOf<String, String>()
        for (source in sources) {
            try {
                val result = context.imageLoader.execute(
                    ImageRequest.Builder(context)
                        .data(source).size(160).allowHardware(false)
                        .networkCachePolicy(if (options.fetchArtwork && source.startsWith("https://")) {
                            CachePolicy.ENABLED
                        } else CachePolicy.DISABLED)
                        .build()
                ) as? SuccessResult ?: continue
                val bitmap = result.drawable.toBitmap(160, 160)
                val bytes = ByteArrayOutputStream()
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) {
                    pictures[source] = "data:image/png;base64," +
                        Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Missing artwork leaves the listening data intact.
            }
        }
        return pictures
    }

    fun document(
        report: UnifiedInsightsReport,
        options: AnalyticsExportOptions,
        images: Map<String, String> = emptyMap()
    ): AnalyticsExportDocument {
        val rows = buildList {
            fun metric(section: AnalyticsSection, name: String, value: String) {
                add(AnalyticsExportRow(section.label, name, value))
            }
            if (AnalyticsSection.OVERVIEW in options.sections) {
                add(AnalyticsExportRow("Overview", "Total listening", listenedMs = report.totalListeningMs, plays = report.totalPlays))
                add(AnalyticsExportRow("Overview", "Offline", listenedMs = report.offlineListeningMs))
                add(AnalyticsExportRow("Overview", "Online", listenedMs = report.onlineListeningMs))
                metric(AnalyticsSection.OVERVIEW, "Unique songs", report.uniqueTracks.toString())
                metric(AnalyticsSection.OVERVIEW, "Unique artists", report.uniqueArtists.toString())
                metric(AnalyticsSection.OVERVIEW, "Unique albums", report.uniqueAlbums.toString())
                metric(AnalyticsSection.OVERVIEW, "Current streak", "${report.currentStreakDays} days")
                metric(AnalyticsSection.OVERVIEW, "New songs", report.firstTimeTracks.toString())
                metric(AnalyticsSection.OVERVIEW, "New artists", report.newArtists.size.toString())
                metric(AnalyticsSection.OVERVIEW, "Frequently replayed songs", report.repeatedTracks.toString())
                metric(AnalyticsSection.OVERVIEW, "Longest streak", "${report.longestStreakDays} days")
                metric(AnalyticsSection.OVERVIEW, "Completion rate", percent(report.completionRate))
                metric(AnalyticsSection.OVERVIEW, "Skip rate", percent(report.skipRate))
                add(AnalyticsExportRow("Overview", "Streamed", listenedMs = report.transportSplit.streamedMs))
                add(AnalyticsExportRow("Overview", "Local", listenedMs = report.transportSplit.localMs))
                add(AnalyticsExportRow("Overview", "Downloaded", listenedMs = report.transportSplit.downloadedMs))
                if (report.transportSplit.unknownMs > 0) add(AnalyticsExportRow("Overview", "Unknown transport", listenedMs = report.transportSplit.unknownMs))
            }
            for ((section, ranked) in listOf(
                AnalyticsSection.TRACKS to report.topTracks,
                AnalyticsSection.ARTISTS to report.topArtists,
                AnalyticsSection.ALBUMS to report.topAlbums
            )) {
                if (section !in options.sections) continue
                ranked.forEach { item ->
                    add(AnalyticsExportRow(section.label, item.title, item.subtitle, item.listenedMs,
                        item.plays, item.artworkUri?.let(images::get)))
                }
            }
            if (AnalyticsSection.GENRES in options.sections) report.knownGenres.entries.sortedByDescending { it.value }
                .forEach { add(AnalyticsExportRow("Genres", it.key, listenedMs = it.value)) }
            if (AnalyticsSection.LANGUAGES in options.sections) report.knownLanguages.entries.sortedByDescending { it.value }
                .forEach { add(AnalyticsExportRow("Languages", it.key, listenedMs = it.value)) }
            if (AnalyticsSection.DAILY in options.sections) report.dailyTrend.forEach {
                add(AnalyticsExportRow("Daily listening", it.day.toString(), "Offline: ${minutes(it.offlineMs)}; Online: ${minutes(it.onlineMs)}", it.totalMs, it.plays))
            }
            if (AnalyticsSection.RECOMMENDATIONS in options.sections) {
                val rec = report.recommendationSummary
                metric(AnalyticsSection.RECOMMENDATIONS, "Impressions", rec.impressions.toString())
                metric(AnalyticsSection.RECOMMENDATIONS, "Accepted plays", rec.acceptedPlays.toString())
                metric(AnalyticsSection.RECOMMENDATIONS, "Completions", rec.completions.toString())
                metric(AnalyticsSection.RECOMMENDATIONS, "Skips", rec.skips.toString())
                metric(AnalyticsSection.RECOMMENDATIONS, "Acceptance rate", percent(rec.acceptanceRate))
            }
        }
        val selection = options.selection
        return AnalyticsExportDocument(
            source = report.filter.label, from = report.startDay.toString(), through = report.endDay.toString(),
            filters = mapOf("Song" to selection.song, "Artist" to selection.artist, "Album" to selection.album,
                "Genre" to selection.genre, "Language" to selection.language).filterValues(String::isNotBlank),
            rows = rows
        )
    }

    fun encode(document: AnalyticsExportDocument, format: AnalyticsFormat): String = when (format) {
        AnalyticsFormat.JSON -> json.encodeToString(document)
        AnalyticsFormat.CSV -> buildString {
            appendLine("Source,From,Through,Filters,Section,Name,Detail,Listening milliseconds,Plays")
            document.rows.forEach {
                appendLine(listOf(document.source, document.from, document.through, document.filters.entries.joinToString(" | ") { (key, value) -> "$key: $value" }, it.section,
                    it.name, it.detail, it.listenedMs?.toString().orEmpty(), it.plays?.toString().orEmpty())
                    .joinToString(",", transform = ::csv))
            }
        }
        AnalyticsFormat.HTML -> html(document)
    }

    private fun html(document: AnalyticsExportDocument): String = buildString {
        append("<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Laya Listening Analytics</title>")
        append("<style>body{font:16px system-ui,sans-serif;background:#101114;color:#f2f3f5;margin:0;padding:32px}main{max-width:960px;margin:auto}h1{font-size:34px;letter-spacing:-1px;margin-bottom:8px}h2{margin-top:40px;color:#dce6ef}p{color:#aeb3bd}table{width:100%;border-collapse:collapse}td,th{padding:12px 8px;text-align:left;border-bottom:1px solid #30343b}th{color:#aeb3bd;font-size:13px}img{width:48px;height:48px;object-fit:cover;border-radius:6px;vertical-align:middle;margin-right:10px}.name{display:flex;align-items:center;gap:6px}.number{text-align:right;white-space:nowrap} @media(max-width:600px){body{padding:16px}td,th{padding:8px 4px}img{width:32px;height:32px}} @media print{body{background:white;color:black}h2,p,th{color:#333}}</style><main>")
        append("<h1>${escape(document.title)}</h1><p>${escape(document.source)} | ${escape(document.from)} through ${escape(document.through)}</p>")
        if (document.filters.isNotEmpty()) append("<p>${escape(document.filters.entries.joinToString(" | ") { "${it.key}: ${it.value}" })}</p>")
        for ((section, rows) in document.rows.groupBy { it.section }) {
            append("<h2>${escape(section)}</h2><table><thead><tr><th>Name</th><th>Details</th><th class=\"number\">Listening</th><th class=\"number\">Plays</th></tr></thead><tbody>")
            rows.forEach { row ->
                append("<tr><td><div class=\"name\">")
                row.artwork?.takeIf { it.startsWith("data:image/png;base64,") }?.let {
                    append("<img alt=\"Cover artwork\" src=\"${escape(it)}\">")
                }
                append("${escape(row.name)}</div></td><td>${escape(row.detail)}</td><td class=\"number\">${row.listenedMs?.let(::minutes).orEmpty()}</td><td class=\"number\">${row.plays?.toString().orEmpty()}</td></tr>")
            }
            append("</tbody></table>")
        }
        append("</main></html>")
    }

    private fun percent(value: Float?): String = value?.let { "%.1f%%".format(Locale.US, it * 100) } ?: "Unavailable"
    private fun minutes(ms: Long): String = "%.1f min".format(Locale.US, ms / 60000.0)
    private fun escape(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private fun csv(value: String): String {
        val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
        return "\"${safe.replace("\"", "\"\"")}\""
    }
}
