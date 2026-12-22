package com.example.laya.ui.insights

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.OnlineActivityDao
import com.example.laya.data.local.db.dao.ResonanceDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.data.repository.UnifiedInsightsRange
import com.example.laya.data.repository.UnifiedInsightsReport
import com.example.laya.data.repository.calculateUnifiedInsights
import com.example.laya.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class UnifiedInsightsViewModel @Inject constructor(
    private val insightsDao: InsightsDao,
    private val songDao: SongDao,
    private val onlineLibrary: OnlineLibraryRepository,
    private val catalogue: com.example.laya.data.remote.LayaMusicRepository,
    private val resonanceDao: ResonanceDao,
    private val resonanceRepository: com.example.laya.recommendation.ResonanceRepository,
    private val database: com.example.laya.data.local.db.LayaDatabase,
    private val downloadManager: com.example.laya.playback.download.LayaDownloadManager,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    private val _filter = MutableStateFlow(InsightsSourceFilter.BOTH)
    val filter = _filter.asStateFlow()

    private val _range = MutableStateFlow(UnifiedInsightsRange.MONTH)
    val range = _range.asStateFlow()

    private val _report = MutableStateFlow<UnifiedInsightsReport?>(null)
    val report = _report.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()
    private var refreshJob: Job? = null
    private val _calendarMonth = MutableStateFlow(YearMonth.now())
    val calendarMonth = _calendarMonth.asStateFlow()
    private val _calendar = MutableStateFlow<UnifiedInsightsReport?>(null)
    val calendar = _calendar.asStateFlow()
    private val _customDates = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    val customDates = _customDates.asStateFlow()
    private var calendarJob: Job? = null
    private var pendingCalendarExport: Triple<YearMonth, UnifiedInsightsReport, Boolean>? = null
    private var pendingExport: AnalyticsExportOptions? = null
    private val _exporting = MutableStateFlow(false)
    val exporting = _exporting.asStateFlow()

    private data class AnalyticsInputs(
        val offline: List<com.example.laya.data.local.db.entity.PlayEventEntity>,
        val online: List<com.example.laya.data.local.db.entity.OnlineHour>,
        val legacy: List<com.example.laya.data.repository.OnlineListening>,
        val resonance: List<com.example.laya.data.local.db.entity.ResonanceEventEntity>,
        val songs: Map<String, Song>,
        val downloads: Set<String>
    )
    private val inputMutex = Mutex()
    private var cachedInputs: AnalyticsInputs? = null

    init {
        refresh()
        refreshCalendar()
        viewModelScope.launch {
            database.invalidationTracker.createFlow("play_events", "online_hours", "online_state", "resonance_events", "songs",
                emitInitialState = false).debounce(1200).collect {
                inputMutex.withLock { cachedInputs = null }
                refresh(clear = false)
                refreshCalendar(clear = false)
            }
        }
    }

    fun setFilter(next: InsightsSourceFilter) {
        if (_filter.value == next) return
        _filter.value = next
        refresh()
        refreshCalendar()
    }

    fun setRange(next: UnifiedInsightsRange) {
        _range.value = next
        if (next != UnifiedInsightsRange.CUSTOM) _customDates.value = null
        refresh()
    }

    fun setCustomRange(start: LocalDate, end: LocalDate) {
        if (start > end || end > LocalDate.now()) return
        _customDates.value = start to end
        _range.value = UnifiedInsightsRange.CUSTOM
        refresh()
    }

    fun setCalendarMonth(month: YearMonth) {
        if (month > YearMonth.now()) return
        _calendarMonth.value = month
        refreshCalendar()
    }

    private fun refreshCalendar(clear: Boolean = true) {
        val source = _filter.value
        val month = _calendarMonth.value
        calendarJob?.cancel()
        if (clear) _calendar.value = null
        calendarJob = viewModelScope.launch {
            try {
                _calendar.value = withContext(Dispatchers.IO) {
                    loadReport(source, UnifiedInsightsRange.CUSTOM,
                        customDates = month.atDay(1) to minOf(month.atEndOfMonth(), LocalDate.now()),
                        includeCalendar = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _status.value = "Could not load listening calendar."
            }
        }
    }

    internal fun prepareCalendarExport(artworkMode: Boolean) {
        pendingCalendarExport = _calendar.value?.let { Triple(_calendarMonth.value, it, artworkMode) }
    }

    internal fun exportCalendar(uri: Uri?) {
        val (month, report, artworkMode) = pendingCalendarExport ?: return
        pendingCalendarExport = null
        if (uri == null || _exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { MemoriesExport.write(context, uri, month, report, artworkMode) }
                _status.value = "Laya Memories exported."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _status.value = "Could not export calendar."
            } finally {
                _exporting.value = false
            }
        }
    }

    fun dismissStatus() {
        _status.value = null
    }

    fun refresh() = refresh(clear = true)

    private fun refresh(clear: Boolean) {
        val currentFilter = _filter.value
        val currentRange = _range.value
        val dates = _customDates.value
        refreshJob?.cancel()
        if (clear) _report.value = null
        refreshJob = viewModelScope.launch {
            try {
                _report.value = withContext(Dispatchers.IO) { loadReport(currentFilter, currentRange, customDates = dates) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _status.value = "Could not load listening analytics."
            }
        }
    }

    private suspend fun loadReport(
        source: InsightsSourceFilter,
        selectedRange: UnifiedInsightsRange,
        options: AnalyticsExportOptions? = null,
        customDates: Pair<LocalDate, LocalDate>? = null,
        includeCalendar: Boolean = false
    ): UnifiedInsightsReport {
        val inputs = inputMutex.withLock {
            cachedInputs ?: run {
                val offline = insightsDao.getAllEventsInRange(0L, System.currentTimeMillis())
                val online = database.onlineActivityDao().observeHours("0000-01-01", "9999-12-31").first()
                val lib = onlineLibrary.settingsSnapshot()
                val resonance = resonanceDao.getAllEventsChronological()
                val localSongs = offline.map { it.songKey }.distinct().chunked(500).flatMap { songDao.getSongsByKeys(it) }.map { it.toDomain() }
                val onlineSongs = lib.songs(lib.tracks.keys.toList())
                val downloads = downloadManager.downloads.value.values
                    .filter { it.status == com.example.laya.playback.download.OnlineDownloadStatus.COMPLETED }
                    .mapTo(hashSetOf()) { it.catalogueKey }
                AnalyticsInputs(offline, online, lib.listening, resonance,
                    (localSongs + onlineSongs).associateBy(Song::stableSongKey), downloads)
                    .also { cachedInputs = it }
            }
        }
        val report = calculateUnifiedInsights(
            filter = source,
            offlineEvents = inputs.offline,
            onlineHours = inputs.online,
            legacyOnlineListening = inputs.legacy,
            resonanceEvents = inputs.resonance,
            songsByKey = inputs.songs,
            range = selectedRange,
            today = options?.end ?: customDates?.second ?: LocalDate.now(),
            zone = ZoneId.systemDefault(),
            customStartDay = options?.start ?: customDates?.first,
            selection = options?.selection ?: com.example.laya.data.repository.InsightsSelection(),
            rankLimit = Int.MAX_VALUE,
            downloadedTrackKeys = inputs.downloads,
            includeCalendar = includeCalendar
        )
        // A verified cached provider portrait is preferable to passing off an album cover as an artist image.
        val portraits = inputs.songs.values.mapNotNull { song ->
            song.catalogueArtistId?.let(catalogue::cachedArtist)
        }.distinctBy { it.id }.associate { com.example.laya.playback.player.catalogText(it.name) to it.artwork }
        return report.copy(topArtists = report.topArtists.map { artist ->
            artist.copy(artworkUri = portraits[artist.key])
        }, newArtists = report.newArtists.map { artist -> artist.copy(artworkUri = portraits[artist.key]) })

    }

    internal fun prepareExport(options: AnalyticsExportOptions) {
        pendingExport = options
    }

    internal fun exportHistory(uri: Uri?) {
        val options = pendingExport ?: return
        pendingExport = null
        if (uri == null || _exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val current = loadReport(options.source, UnifiedInsightsRange.ALL_TIME, options)
                    val artwork = InsightsExports.artwork(context, current, options)
                    val document = InsightsExports.document(current, options, artwork)
                    context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { out ->
                        out.write(InsightsExports.encode(document, options.format))
                    } ?: error("Unable to open output stream")
                }
                _status.value = "Listening analytics exported."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _status.value = "Failed to export listening analytics."
            } finally {
                _exporting.value = false
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                insightsDao.clearAllEvents()
                onlineLibrary.clearListeningHistory()
                resonanceRepository.clearListeningHistory()
                inputMutex.withLock { cachedInputs = null }
            }
            refresh()
            refreshCalendar()
            _status.value = "Listening history cleared."
        }
    }
}
