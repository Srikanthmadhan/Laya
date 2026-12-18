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

    init {
        recompute()
    }

    fun initializeSource(initialSource: InsightsSourceFilter) {
        if (_filter.value.source != initialSource) {
            updateFilter { it.copy(source = initialSource) }
        }
    }

    fun updateFilter(transform: (RecapFilter) -> RecapFilter) {
        _filter.value = transform(_filter.value)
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
                    val localSongs = songDao.getAllLocalSongs().map { it.toDomain() }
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
                _loading.value = false
            }
        }
    }

    fun savePngToGallery() {
        val current = _recap.value ?: return
        val style = _customization.value
        if (_exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bitmaps = RecapArtworkRenderer.loadArtworkBitmaps(context, current, style)
                    val rendered = try {
                        RecapArtworkRenderer.renderBitmap(current, style, bitmaps)
                    } finally {
                        bitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
                    }
                    try {
                        val fileName = "laya-recap-${style.template.name.lowercase()}-${System.currentTimeMillis()}.png"
                        RecapArtworkRenderer.exportToMediaStore(context, rendered, fileName)
                    } finally {
                        if (!rendered.isRecycled) rendered.recycle()
                    }
                }
                _statusMessage.value = "Saved PNG to Pictures/Laya Recaps."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _statusMessage.value = "Could not save Recap PNG."
            } finally {
                _exporting.value = false
            }
        }
    }

    fun exportPngToUri(uri: Uri) {
        val current = _recap.value ?: return
        val style = _customization.value
        if (_exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bitmaps = RecapArtworkRenderer.loadArtworkBitmaps(context, current, style)
                    val rendered = try {
                        RecapArtworkRenderer.renderBitmap(current, style, bitmaps)
                    } finally {
                        bitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
                    }
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            check(rendered.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
                        } ?: error("Output stream unavailable")
                    } finally {
                        if (!rendered.isRecycled) rendered.recycle()
                    }
                }
                _statusMessage.value = "Recap PNG exported."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _statusMessage.value = "Failed to export Recap PNG."
            } finally {
                _exporting.value = false
            }
        }
    }

    fun sharePng(onShareUri: (Uri) -> Unit) {
        val current = _recap.value ?: return
        val style = _customization.value
        if (_exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val bitmaps = RecapArtworkRenderer.loadArtworkBitmaps(context, current, style)
                    val rendered = try {
                        RecapArtworkRenderer.renderBitmap(current, style, bitmaps)
                    } finally {
                        bitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
                    }
                    try {
                        val fileName = "laya-recap-${System.currentTimeMillis()}.png"
                        RecapArtworkRenderer.writeShareCachePng(context, rendered, fileName)
                    } finally {
                        if (!rendered.isRecycled) rendered.recycle()
                    }
                }
                onShareUri(uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _statusMessage.value = "Could not prepare Recap PNG for sharing."
            } finally {
                _exporting.value = false
            }
        }
    }
}
