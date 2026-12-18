package com.example.laya.data.repository

import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.local.db.dao.TopArtistStat
import com.example.laya.data.local.db.dao.TopSongStat
import com.example.laya.domain.model.PlayEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

enum class InsightsRange {
    WEEK,
    MONTH,
    YEAR,
    ALL_TIME
}

data class DayHourHeatmap(
    // 7 days (Sun..Sat) x 24 hours -> count of plays
    val grid: Array<IntArray>
)

data class TasteEvolutionPeriod(
    val periodLabel: String,
    val topArtist: String,
    val topGenre: String,
    val playCount: Int
)

data class ComprehensiveInsights(
    val totalListeningMs: Long,
    val totalPlays: Int,
    val uniqueSongsCount: Int,
    val completionRate: Float,
    val skipRate: Float,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val topSongs: List<TopSongStat>,
    val topArtists: List<TopArtistStat>,
    val genreDistribution: Map<String, Int>,
    val dayHourHeatmap: DayHourHeatmap,
    val textInsights: List<String>,
    val evolutionTimeline: List<TasteEvolutionPeriod>
)

internal data class ListeningStreaks(val current: Int, val longest: Int)

internal fun listeningStreaks(days: Set<LocalDate>, today: LocalDate): ListeningStreaks {
    var previous: LocalDate? = null
    var consecutive = 0
    var longest = 0
    for (day in days.sorted()) {
        if (day.isAfter(today)) break
        consecutive = if (previous?.plusDays(1) == day) consecutive + 1 else 1
        longest = maxOf(longest, consecutive)
        previous = day
    }
    val active = previous?.let { ChronoUnit.DAYS.between(it, today) <= 1 } == true
    return ListeningStreaks(if (active) consecutive else 0, longest)
}

@Singleton
class InsightsRepository @Inject constructor(
    private val insightsDao: InsightsDao,
    private val songDao: SongDao
) {
    fun getAllHistory(): Flow<List<PlayEvent>> =
        insightsDao.getAllEventsFlow().map { list ->
            list.map {
                PlayEvent(
                    id = it.id,
                    songKey = it.songKey,
                    songTitle = it.songTitle,
                    artist = it.artist,
                    startTimeMs = it.startTimeMs,
                    listenedMs = it.listenedMs,
                    durationMs = it.durationMs,
                    isCompleted = it.isCompleted,
                    isSkipped = it.isSkipped,
                    isOnline = it.isOnline
                )
            }
        }.flowOn(Dispatchers.Default)

    suspend fun computeInsights(range: InsightsRange): ComprehensiveInsights = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val calendar = Calendar.getInstance()

        val startMs = when (range) {
            InsightsRange.WEEK -> {
                calendar.add(Calendar.DAY_OF_YEAR, -7)
                calendar.timeInMillis
            }
            InsightsRange.MONTH -> {
                calendar.add(Calendar.DAY_OF_YEAR, -30)
                calendar.timeInMillis
            }
            InsightsRange.YEAR -> {
                calendar.add(Calendar.DAY_OF_YEAR, -365)
                calendar.timeInMillis
            }
            InsightsRange.ALL_TIME -> 0L
        }

        val events = insightsDao.getEventsInRange(startMs, now)
        val totalListeningMs = events.sumOf { it.listenedMs }
        val totalPlays = events.size
        val uniqueSongsCount = events.map { it.songKey }.distinct().size

        val completedCount = events.count { it.isCompleted }
        val skippedCount = events.count { it.isSkipped }
        val completionRate = if (totalPlays > 0) completedCount.toFloat() / totalPlays else 0f
        val skipRate = if (totalPlays > 0) skippedCount.toFloat() / totalPlays else 0f

        val zone = ZoneId.systemDefault()
        val daysWithListening = events.mapTo(mutableSetOf()) {
            Instant.ofEpochMilli(it.startTimeMs).atZone(zone).toLocalDate()
        }
        val streaks = listeningStreaks(daysWithListening, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())

        // Top songs and artists
        val topSongs = events.groupBy { it.songKey }
            .map { (key, list) ->
                val first = list.first()
                TopSongStat(key, first.songTitle, first.artist, list.size)
            }
            .sortedByDescending { it.playCount }
            .take(10)

        val topArtists = events.groupBy { it.artist }
            .map { (artist, list) ->
                TopArtistStat(artist, list.size, list.sumOf { it.listenedMs })
            }
            .sortedByDescending { it.playCount }
            .take(10)

        // Day-hour heatmap (7 days x 24 hours)
        val heatmapGrid = Array(7) { IntArray(24) }
        val hourDistribution = IntArray(24)
        val dayDistribution = IntArray(7)

        for (e in events) {
            val cal = Calendar.getInstance().apply { timeInMillis = e.startTimeMs }
            val dayOfWeek = (cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
            val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
            heatmapGrid[dayOfWeek][hour]++
            hourDistribution[hour]++
            dayDistribution[dayOfWeek]++
        }

        // Genre distribution
        val songKeys = events.map { it.songKey }.distinct()
        val songsMap = songKeys.chunked(900)
            .flatMap { songDao.getSongsByKeys(it) }
            .associateBy { it.stableSongKey }
        val genreMap = mutableMapOf<String, Int>()
        for (e in events) {
            val genre = songsMap[e.songKey]?.genre ?: "Unknown"
            if (genre.isNotBlank() && genre != "Unknown") {
                genreMap[genre] = (genreMap[genre] ?: 0) + 1
            }
        }

        // Auto-generated text insights
        val textInsights = mutableListOf<String>()

        val peakHour = hourDistribution.indices.maxByOrNull { hourDistribution[it] } ?: 18
        val peakTimeStr = when (peakHour) {
            in 5..11 -> "mornings"
            in 12..16 -> "afternoons"
            in 17..21 -> "evenings"
            else -> "late nights"
        }
        val isWeekendPeak = (dayDistribution[0] + dayDistribution[6]) > (dayDistribution.sum() - (dayDistribution[0] + dayDistribution[6]))
        val dayPatternStr = if (isWeekendPeak) "on weekends" else "on weekdays"
        if (events.isNotEmpty()) {
            textInsights.add("You listen most $dayPatternStr in the $peakTimeStr.")
        }

        topArtists.firstOrNull()?.let {
            textInsights.add("Your top artist is ${it.artist} with ${it.playCount} plays.")
        }

        if (completionRate > 0.6f) {
            textInsights.add("You're a devoted listener with a ${(completionRate * 100).toInt()}% track completion rate.")
        } else if (skipRate > 0.4f) {
            textInsights.add("You frequently discover new tracks with a ${(skipRate * 100).toInt()}% skip rate.")
        }

        // Taste evolution timeline
        val evolutionList = mutableListOf<TasteEvolutionPeriod>()
        if (events.size >= 5) {
            val chronological = events.asReversed()
            repeat(3) { index ->
                val chunk = chronological.subList(index * events.size / 3, (index + 1) * events.size / 3)
                val chunkTopArtist = chunk.groupBy { it.artist }.maxByOrNull { it.value.size }?.key.orEmpty()
                val chunkTopGenre = chunk.mapNotNull { songsMap[it.songKey]?.genre }
                    .filter { it.isNotBlank() && it != "Unknown" }
                    .groupBy { it }.maxByOrNull { it.value.size }?.key ?: "Unknown"
                val label = when (index) {
                    0 -> "Earlier"
                    1 -> "Midway"
                    else -> "Recently"
                }
                evolutionList.add(
                    TasteEvolutionPeriod(label, chunkTopArtist, chunkTopGenre, chunk.size)
                )
            }
        }

        ComprehensiveInsights(
            totalListeningMs = totalListeningMs,
            totalPlays = totalPlays,
            uniqueSongsCount = uniqueSongsCount,
            completionRate = completionRate,
            skipRate = skipRate,
            currentStreakDays = streaks.current,
            longestStreakDays = streaks.longest,
            topSongs = topSongs,
            topArtists = topArtists,
            genreDistribution = genreMap,
            dayHourHeatmap = DayHourHeatmap(heatmapGrid),
            textInsights = textInsights,
            evolutionTimeline = evolutionList
        )
    }
}
