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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class UnifiedInsightsViewModel @Inject constructor(
    private val insightsDao: InsightsDao,
    private val songDao: SongDao,
    private val onlineLibrary: OnlineLibraryRepository,
    private val resonanceDao: ResonanceDao,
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
    private var pendingExport: AnalyticsExportOptions? = null
    private val _exporting = MutableStateFlow(false)
    val exporting = _exporting.asStateFlow()

    init {
        refresh()
    }

    fun setFilter(next: InsightsSourceFilter) {
        _filter.value = next
        refresh()
    }

    fun setRange(next: UnifiedInsightsRange) {
        _range.value = next
        refresh()
    }

    fun dismissStatus() {
        _status.value = null
    }

    fun refresh() {
        val currentFilter = _filter.value
        val currentRange = _range.value
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                _report.value = withContext(Dispatchers.IO) { loadReport(currentFilter, currentRange) }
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
        options: AnalyticsExportOptions? = null
    ): UnifiedInsightsReport {
        val offlineEvents = insightsDao.getAllEventsInRange(0L, System.currentTimeMillis())
        val onlineHours = database.onlineActivityDao().observeHours("0000-01-01", "9999-12-31").first()
        val lib = onlineLibrary.settingsSnapshot()
        val resonanceEvents = resonanceDao.getAllEventsChronological()
        val localSongs = songDao.getAllLocalSongs().map { it.toDomain() }
        val onlineSongs = lib.songs(lib.tracks.keys.toList())
        val downloadedKeys = downloadManager.downloads.value.values
            .filter { it.status == com.example.laya.playback.download.OnlineDownloadStatus.COMPLETED }
            .mapTo(hashSetOf()) { it.catalogueKey }
        return calculateUnifiedInsights(
            filter = source,
            offlineEvents = offlineEvents,
            onlineHours = onlineHours,
            legacyOnlineListening = lib.listening,
            resonanceEvents = resonanceEvents,
            songsByKey = (localSongs + onlineSongs).associateBy(Song::stableSongKey),
            range = selectedRange,
            today = options?.end ?: LocalDate.now(),
            zone = ZoneId.systemDefault(),
            customStartDay = options?.start,
            selection = options?.selection ?: com.example.laya.data.repository.InsightsSelection(),
            rankLimit = if (options == null) 10 else Int.MAX_VALUE,
            downloadedTrackKeys = downloadedKeys
        )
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
                resonanceDao.clearEvents()
            }
            refresh()
            _status.value = "Listening history cleared."
        }
    }
}
