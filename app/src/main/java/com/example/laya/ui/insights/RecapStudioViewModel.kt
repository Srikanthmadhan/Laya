package com.example.laya.ui.insights

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.repository.InsightsSourceFilter
import com.example.laya.data.repository.LayaRecapData
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.data.repository.RecapFilter
import com.example.laya.data.repository.RecapPlaylistScope
import com.example.laya.data.repository.RecapTimeRange
import com.example.laya.data.repository.calculateLayaRecap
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
class RecapStudioViewModel @Inject constructor(
    private val insightsDao: InsightsDao,
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val onlineLibrary: OnlineLibraryRepository,
    private val database: LayaDatabase,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    private val _filter = MutableStateFlow(RecapFilter())
    val filter = _filter.asStateFlow()

    private val _customization = MutableStateFlow(RecapCustomization())
    val customization = _customization.asStateFlow()

    private val _recap = MutableStateFlow<LayaRecapData?>(null)
    val recap = _recap.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading = _loading.asStateFlow()

    private val _exporting = MutableStateFlow(false)
    val exporting = _exporting.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage = _statusMessage.asStateFlow()

    private var computeJob: Job? = null
    private val _pageIndex = MutableStateFlow(0)
    val pageIndex = _pageIndex.asStateFlow()

    fun selectPage(index: Int) { _pageIndex.value = index.coerceAtLeast(0) }

    init {
        recompute()
    }

    private var initialized = false
    fun initializeSource(initialSource: InsightsSourceFilter, dates: Pair<LocalDate, LocalDate>? = null) {
        if (initialized) return
        initialized = true
        updateFilter { filter ->
            if (dates == null) filter.copy(source = initialSource)
            else filter.copy(source = initialSource, range = com.example.laya.data.repository.RecapTimeRange.CUSTOM,
                customStart = dates.first, customEnd = dates.second)
        }
    }

    fun updateFilter(transform: (RecapFilter) -> RecapFilter) {
        _filter.value = transform(_filter.value)
        _pageIndex.value = 0
        recompute()
    }

    fun clearSelectionFilters() {
        updateFilter {
            it.copy(
                selectedSongKeys = emptySet(),
                selectedArtists = emptySet(),
                selectedAlbums = emptySet(),
                selectedPlaylistIds = emptySet(),
                selectedLanguages = emptySet(),
                selectedGenres = emptySet()
            )
        }
    }

    fun updateCustomization(transform: (RecapCustomization) -> RecapCustomization) {
        _customization.value = transform(_customization.value)
    }

    fun dismissStatus() {
        _statusMessage.value = null
    }

    fun recompute() {
        val activeFilter = _filter.value
        computeJob?.cancel()
        computeJob = viewModelScope.launch {
            _loading.value = true
            try {
                val computed = withContext(Dispatchers.IO) {
                    val offlineEvents = insightsDao.getAllEventsInRange(0L, System.currentTimeMillis())
                    val onlineHours = database.onlineActivityDao().observeHours("0000-01-01", "9999-12-31").first()
                    val lib = onlineLibrary.settingsSnapshot()
                    val localSongs = offlineEvents.map { it.songKey }.distinct().chunked(500).flatMap { songDao.getSongsByKeys(it) }.map { it.toDomain() }
                    val onlineSongs = lib.songs(lib.tracks.keys.toList())
                    val allSongsByKey = (localSongs + onlineSongs).associateBy(Song::stableSongKey)

                    val localPlaylists = playlistDao.getAllPlaylists().first().map { entity ->
                        RecapPlaylistScope(
                            id = "local:${entity.id}",
                            name = entity.name,
                            isOnline = false,
                            songKeys = playlistDao.getPlaylistSongKeys(entity.id).toSet()
                        )
                    }
                    val remotePlaylists = lib.playlists.map { pl ->
                        RecapPlaylistScope(
                            id = "online:${pl.id}",
                            name = pl.name,
                            isOnline = true,
                            songKeys = pl.keys.toSet()
                        )
                    }

                    withContext(Dispatchers.Default) {
                        calculateLayaRecap(
                            filter = activeFilter,
                            offlineEvents = offlineEvents,
                            onlineHours = onlineHours,
                            legacyOnlineListening = lib.listening,
                            songsByKey = allSongsByKey,
                            playlists = localPlaylists + remotePlaylists,
                            today = LocalDate.now(),
                            zone = ZoneId.systemDefault()
                        )
                    }
                }
                _recap.value = computed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _statusMessage.value = "Could not load recap telemetry."
            } finally {
                if (_filter.value == activeFilter) _loading.value = false
            }
        }
    }

    private fun selectedPage(data: LayaRecapData, style: RecapCustomization): RecapPage {
        val pages = recapPages(data, style)
        return pages[_pageIndex.value.coerceIn(pages.indices)]
    }

    private suspend fun render(data: LayaRecapData, style: RecapCustomization, page: RecapPage): android.graphics.Bitmap {
        val artworks = RecapArtworkRenderer.loadArtworkBitmaps(context, data, style, page)
        return RecapArtworkRenderer.renderPageBitmap(data, style, page, artworks)
    }

    fun savePngToGallery(allPages: Boolean = false) {
        val data = _recap.value ?: return
        if (_exporting.value || _loading.value) return
        val style = _customization.value
        val pages = if (allPages) recapPages(data, style) else listOf(selectedPage(data, style))
        _exporting.value = true
        viewModelScope.launch {
            var saved = 0
            try {
                withContext(Dispatchers.IO) {
                    val stamp = System.currentTimeMillis()
                    for ((index, page) in pages.withIndex()) {
                        val bitmap = render(data, style, page)
                        try {
                            RecapArtworkRenderer.exportToMediaStore(context, bitmap, "laya-recap-$stamp-${index + 1}.png")
                            saved++
                        } finally { bitmap.recycle() }
                    }
                }
                _statusMessage.value = if (saved == 1) "Saved PNG to Pictures/Laya Recaps." else "Saved $saved recap pages to Pictures/Laya Recaps."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _statusMessage.value = "Saved $saved of ${pages.size} pages. Export failed." }
            finally { _exporting.value = false }
        }
    }

    fun exportPngToUri(uri: Uri) {
        val data = _recap.value ?: return
        if (_exporting.value || _loading.value) return
        val style = _customization.value
        val page = selectedPage(data, style)
        _exporting.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bitmap = render(data, style, page)
                    try {
                        context.contentResolver.openOutputStream(uri, "wt")?.use {
                            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                        } ?: error("Output stream unavailable")
                    } finally { bitmap.recycle() }
                }
                _statusMessage.value = "Recap PNG exported."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _statusMessage.value = "Failed to export Recap PNG." }
            finally { _exporting.value = false }
        }
    }

    fun sharePng(onShareUri: (Uri) -> Unit) {
        val data = _recap.value ?: return
        if (_exporting.value || _loading.value) return
        val style = _customization.value
        val page = selectedPage(data, style)
        _exporting.value = true
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val bitmap = render(data, style, page)
                    try {
                        RecapArtworkRenderer.writeShareCachePng(context, bitmap, "laya-recap-${System.currentTimeMillis()}.png")
                    } finally { bitmap.recycle() }
                }
                onShareUri(uri)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _statusMessage.value = "Could not prepare Recap PNG for sharing." }
            finally { _exporting.value = false }
        }
    }
}
