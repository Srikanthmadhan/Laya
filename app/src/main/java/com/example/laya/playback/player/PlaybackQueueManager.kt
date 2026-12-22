package com.example.laya.playback.player

import android.util.Log
import com.example.laya.data.remote.LayaOnlineTrack
import kotlinx.serialization.Serializable
import android.util.LruCache
import com.example.laya.data.local.db.LayaDatabase
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.local.db.dao.QueueDao
import com.example.laya.data.local.db.entity.OnlineStateEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.laya.data.local.db.entity.QueueItemEntity
import com.example.laya.data.local.db.entity.QueueStateEntity
import com.example.laya.data.local.preferences.RecommendationPreferences
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.data.repository.OnlineDiscovery
import com.example.laya.domain.model.Song
import com.example.laya.recommendation.ResonanceRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SavedQueueContext(
    val contextTrackKeys: List<String>,
    val onlineTracks: List<LayaOnlineTrack> = emptyList(),
    val anchor: String? = null,
    val rejected: Set<String> = emptySet()
)

@Serializable
private data class SavedOnlineQueue(
    val items: List<QueueItem>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val source: String,
    val originalOrder: List<String>,
    val contextKeys: List<String>,
    val tracks: List<LayaOnlineTrack>,
    val active: Boolean,
    val radio: Boolean = false,
    val anchor: String? = null,
    val rejected: Set<String> = emptySet()
)

data class QueueEntryUi(
    val queueItem: QueueItem,
    val song: Song
)

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlaybackQueueManager @Inject constructor(
    private val offlineEngine: QueueEngine,
    private val database: LayaDatabase,
    private val queueDao: QueueDao,
    private val insightsDao: InsightsDao,
    private val musicRepository: MusicRepository,
    private val onlineLibrary: OnlineLibraryRepository,
    private val onlineDiscovery: OnlineDiscovery,
    private val recommendationPreferences: RecommendationPreferences,
    private val resonanceRepository: ResonanceRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, failure ->
        Log.e("LayaQueue", "Queue operation failed: ${failure.javaClass.simpleName}")
        reportFailure(PlaybackFailure.OTHER)
    })
    private val saveRequests = Channel<Unit>(Channel.CONFLATED)
    private var onlineRadio = false
    private var autoplayPreference = false
    private var onlineHidden = emptySet<String>()
    private var explicitSkipEntry: String? = null
    private val onlineEngine = QueueEngine(
        scope = scope,
        dispatcher = Dispatchers.Main.immediate,
        autoplayProvider = object : SessionAutoplayProvider {
            override suspend fun provideSuggestions(request: AutoplayRequest): List<String> {
                val anchor = onlineSongs[request.anchorKey] ?: return emptyList()
                val session = request.sessionKeys.mapNotNull(onlineSongs::get)
                val upcoming = request.upcomingKeys.mapNotNull(onlineSongs::get)
                val excluded = request.excludedKeys.mapNotNull(onlineSongs::get)
                return onlineDiscovery.recommend(anchor, request.excludedKeys, request.count, session, upcoming, excluded,
                    objective = if (onlineRadio) com.example.laya.recommendation.RecommendationObjective.RADIO
                    else com.example.laya.recommendation.RecommendationObjective.AUTOPLAY)
                    .onEach(::rememberSong).map(Song::stableSongKey)
            }
        },
        onlineAutoplay = true,
        suggestionAllowed = { it !in onlineHidden && onlineSongs[it]?.isAvailable == true },
        recordingIdentity = { onlineSongs[it]?.let(onlineDiscovery::recording) }
    )
    private val activeEngine = MutableStateFlow(offlineEngine)
    val engine get() = activeEngine.value
    val activeSnapshot = activeEngine.flatMapLatest { it.snapshot }
    internal fun activeSnapshotKey(): String? = engine.snapshot.value.currentItem?.trackKey
    internal val onlineQueue = onlineEngine.snapshot
    internal val offlineQueue = offlineEngine.snapshot
    private val switching = Mutex()
    private var projection: QueueDiffListener? = null
    private val checkpoints = mutableMapOf<QueueEngine, Pair<String, Long>>()
    private var lastOnlineSave: SavedOnlineQueue? = null
    private var persistedSnapshot: QueueSnapshot? = null
    private val _projectionReady = MutableStateFlow(false)
    internal val projectionReady = _projectionReady.asStateFlow()
    private val _playbackFailure = MutableStateFlow<PlaybackFailure?>(null)
    val playbackFailure = _playbackFailure.asStateFlow()

    internal fun recordOfflinePlayback(event: PlayEventEntity, counted: Boolean) {
        scope.launch(Dispatchers.IO) {
            insightsDao.insertPlayEvent(event)
            if (counted) musicRepository.recordPlay(event.songKey)
        }
    }

    internal fun reportFailure(failure: PlaybackFailure?) {
        _playbackFailure.value = failure
    }

    internal fun setProjectionReady(ready: Boolean) {
        _projectionReady.value = ready
    }

    // Layer 1: NOW PLAYING
    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    // Layer 2: USER QUEUE
    private val _userQueue = MutableStateFlow<List<Song>>(emptyList())
    val userQueue: StateFlow<List<Song>> = _userQueue.asStateFlow()
    val priorityQueue: StateFlow<List<Song>> = _userQueue

    // Layer 3: CONTEXT QUEUE
    private val _contextQueue = MutableStateFlow<List<Song>>(emptyList())
    val contextQueue: StateFlow<List<Song>> = _contextQueue.asStateFlow()
    val baseQueue: StateFlow<List<Song>> = _contextQueue

    // Layer 4: AUTOPLAY QUEUE
    private val _autoplayQueue = MutableStateFlow<List<Song>>(emptyList())
    val autoplayQueue: StateFlow<List<Song>> = _autoplayQueue.asStateFlow()

    // History
    private val _history = MutableStateFlow<List<Song>>(emptyList())
    val history: StateFlow<List<Song>> = _history.asStateFlow()

    // UI-rich representations
    private val _userQueueEntries = MutableStateFlow<List<QueueEntryUi>>(emptyList())
    val userQueueEntries: StateFlow<List<QueueEntryUi>> = _userQueueEntries.asStateFlow()

    private val _contextQueueEntries = MutableStateFlow<List<QueueEntryUi>>(emptyList())
    val contextQueueEntries: StateFlow<List<QueueEntryUi>> = _contextQueueEntries.asStateFlow()

    private val _autoplayQueueEntries = MutableStateFlow<List<QueueEntryUi>>(emptyList())
    val autoplayQueueEntries: StateFlow<List<QueueEntryUi>> = _autoplayQueueEntries.asStateFlow()

    // Playback modes
    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _isAutoplayEnabled = MutableStateFlow(true)
    val isAutoplayEnabled: StateFlow<Boolean> = _isAutoplayEnabled.asStateFlow()

    private val _contextSourceTitle = MutableStateFlow("Album")
    val contextSourceTitle: StateFlow<String> = _contextSourceTitle.asStateFlow()

    // Cache of song details to avoid repeated DB calls
    private val songCache = LruCache<String, Song>(512)
    private val onlineSongs = mutableMapOf<String, Song>()

    private fun rememberSong(song: Song) {
        if (song.stableSongKey.startsWith(LayaOnlineTrack.KEY_PREFIX)) {
            onlineSongs[song.stableSongKey] = song
        } else {
            songCache.put(song.stableSongKey, song)
        }
    }

    internal fun onlineSong(key: String?): Song? = onlineSongs[key]

    internal suspend fun resolveQueueSongs(keys: List<String>): Map<String, Song> {
        val online = keys.mapNotNull { key -> onlineSongs[key]?.let { key to it } }.toMap()
        return musicRepository.getSongsByKeys(keys.filterNot(online::containsKey)) + online
    }

    private val restoreJob = scope.launch { restoreQueueFromDb() }

    init {
        scope.launch {
            restoreJob.join()
            onlineLibrary.catalogue.map { it.autoplayEnabled to it.hidden }.distinctUntilChanged().collect { (enabled, hidden) ->
                switching.withLock {
                    autoplayPreference = enabled
                    val newlyHidden = hidden - onlineHidden
                    val restored = onlineHidden - hidden
                    onlineHidden = hidden
                    onlineEngine.setAutoplayEnabled(enabled || onlineRadio)
                    newlyHidden.forEach { onlineEngine.excludeSuggestion(it) }
                    restored.forEach { onlineEngine.restoreSuggestion(it) }
                }
            }
        }
        scope.launch {
            restoreJob.join()
            activeSnapshot.combine(onlineLibrary.catalogue.map { it.favourites.toSet() }.distinctUntilChanged()) { state, favourites ->
                state to favourites
            }.collectLatest { (state, favourites) -> updateUiState(state, favourites) }
        }
        scope.launch {
            restoreJob.join()
            activeSnapshot.map { it.currentItem?.trackKey }.distinctUntilChanged().collectLatest { key ->
                _currentSong.value = key?.let { onlineSongs[it] ?: songCache.get(it) }
                val onlineSong = onlineSongs[key]
                if (onlineSong != null) {
                    onlineLibrary.catalogue.map { key in it.favourites }.distinctUntilChanged().collect { liked ->
                        _currentSong.value = onlineSong.copy(isLiked = liked)
                    }
                } else if (key != null) {
                    musicRepository.getSongByKey(key).collect { song ->
                        if (song != null) songCache.put(key, song)
                        _currentSong.value = song ?: songCache.get(key)
                    }
                }
            }
        }
        scope.launch {
            restoreJob.join()
            offlineEngine.snapshot.collect { saveRequests.trySend(Unit) }
        }
        scope.launch {
            restoreJob.join()
            onlineEngine.snapshot.collect { saveRequests.trySend(Unit) }
        }
        scope.launch {
            restoreJob.join()
            activeEngine.collect { saveRequests.trySend(Unit) }
        }
        scope.launch {
            for (request in saveRequests) {
                try {
                    persistOnlineQueue()
                    persistQueue()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.e("LayaQueue", "Unable to save playback state: ${failure.javaClass.simpleName}")
                }
            }
        }
    }

    internal suspend fun attachProjection(projection: QueueDiffListener) {
        restoreJob.join()
        switching.withLock {
            this.projection = projection
            val saved = checkpoints[engine]
            engine.attachProjection(projection, saved?.first, saved?.second ?: 0)
        }
    }

    internal fun detachProjection(projection: QueueDiffListener) {
        if (this.projection === projection) this.projection = null
        offlineEngine.detachProjection(projection)
        onlineEngine.detachProjection(projection)
    }

    internal fun checkpointPosition(entryId: String, positionMs: Long) {
        val target = when (entryId) {
            offlineEngine.snapshot.value.currentItem?.queueItemId -> offlineEngine
            onlineEngine.snapshot.value.currentItem?.queueItemId -> onlineEngine
            else -> return
        }
        checkpoints[target] = entryId to positionMs.coerceAtLeast(0L)
        saveRequests.trySend(Unit)
    }

    private suspend fun selectEngine(target: QueueEngine, resume: Boolean) {
        if (target === engine) return
        val currentProjection = projection
        if (currentProjection != null) engine.detachForSwitch(currentProjection)
        activeEngine.value = target
        if (currentProjection != null && projection === currentProjection) {
            val saved = checkpoints[target]
            target.attachProjection(currentProjection, saved?.first, saved?.second ?: 0,
                projectCurrent = resume, autoPlay = resume)
        }
    }

    internal suspend fun resumeOnline() {
        restoreJob.join()
        switching.withLock {
            if (onlineEngine.snapshot.value.currentItem != null) selectEngine(onlineEngine, resume = true)
        }
    }

    internal suspend fun resumeOffline() {
        restoreJob.join()
        switching.withLock {
            if (offlineEngine.snapshot.value.currentItem != null) selectEngine(offlineEngine, resume = true)
        }
    }

    internal suspend fun <T> withActiveQueue(command: suspend (QueueEngine) -> T): T {
        restoreJob.join()
        return switching.withLock { command(engine) }
    }

    private fun enqueue(command: suspend () -> Unit) = scope.launch {
        withActiveQueue { command() }
    }

    private fun retainQueuedOnlineMetadata() {
        val snapshot = onlineEngine.snapshot.value
        val activeKeys = snapshot.items.mapTo(mutableSetOf()) { it.trackKey }
        activeKeys.addAll(snapshot.contextTrackKeys)
        activeKeys.addAll(snapshot.rejectedTracks)
        snapshot.sessionAnchor?.let(activeKeys::add)
        onlineSongs.keys.retainAll(activeKeys)
    }

    private suspend fun updateUiState(snapshot: QueueSnapshot, favourites: Set<String>) {
        val keys = snapshot.items.map { it.trackKey }.distinct()
        val songs = keys.mapNotNull { key -> songCache.get(key)?.let { key to it } }.toMap()
        val loaded = resolveQueueSongs(keys.filterNot(songs::containsKey))
        loaded.forEach { (key, song) -> songCache.put(key, song) }
        fun resolveSong(key: String): Song {
            val song = songs[key] ?: loaded[key] ?: Song(title = "Unavailable track", artist = "", album = "")
            return if (song.isOnline) song.copy(isLiked = key in favourites) else song
        }

        val userEntries = snapshot.userQueue.map { QueueEntryUi(it, resolveSong(it.trackKey)) }
        val contextEntries = snapshot.contextQueue.map { QueueEntryUi(it, resolveSong(it.trackKey)) }
        val autoplayEntries = snapshot.autoplayQueue.map { QueueEntryUi(it, resolveSong(it.trackKey)) }
        val historySongs = snapshot.playedHistory
            .filter { it.queueItemId != snapshot.currentItem?.queueItemId }
            .map { resolveSong(it.trackKey) }
            .reversed()

        _userQueueEntries.value = userEntries
        _contextQueueEntries.value = contextEntries
        _autoplayQueueEntries.value = autoplayEntries

        _userQueue.value = userEntries.map { it.song }
        _contextQueue.value = contextEntries.map { it.song }
        _autoplayQueue.value = autoplayEntries.map { it.song }
        _history.value = historySongs

        _isShuffle.value = snapshot.isShuffle
        _repeatMode.value = snapshot.repeatMode
        _isAutoplayEnabled.value = snapshot.isAutoplay
        _contextSourceTitle.value = snapshot.contextSourceTitle
    }

    suspend fun startContext(
        songs: List<Song>,
        startIndex: Int = 0,
        sourceTitle: String = "Album",
        shuffle: Boolean? = null
    ) {
        val selected = songs.getOrNull(startIndex)?.takeIf { it.isAvailable } ?: return
        val target = engineFor(selected)
        val matching = songs.filter { engineFor(it) === target && it.isAvailable }
        val index = songs.take(startIndex).count { engineFor(it) === target && it.isAvailable }
            .coerceIn(0, (matching.size - 1).coerceAtLeast(0))
        restoreJob.join()
        switching.withLock {
            matching.forEach(::rememberSong)
            if (target === onlineEngine) {
                onlineRadio = false
                onlineEngine.setAutoplayEnabled(autoplayPreference)
            }
            selectEngine(target, resume = false)
            val resolvedShuffle = shuffle ?: target.snapshot.value.isShuffle
            target.setContext(matching.map { it.stableSongKey }, index, sourceTitle, shuffle = resolvedShuffle)
            if (target === onlineEngine) retainQueuedOnlineMetadata()
        }
    }

    internal fun markSessionEntryPlayed(queueItemId: String) {
        enqueue {
            engine.markEntryPlayed(queueItemId)
        }
    }

    suspend fun startTrack(song: Song) {
        restoreJob.join()
        switching.withLock {
            rememberSong(song)
            val target = engineFor(song)
            if (target === onlineEngine) {
                onlineRadio = false
                onlineEngine.setAutoplayEnabled(autoplayPreference)
            }
            selectEngine(target, resume = false)
            target.setSingleTrack(song.stableSongKey)
            if (target === onlineEngine) retainQueuedOnlineMetadata()
        }
        if (song.isAvailable) scope.launch(Dispatchers.IO) {
            resonanceRepository.recordExplicitFeedback(song, manualSelection = true)
        }
    }

    internal suspend fun startOnlineRadio(songs: List<Song>, title: String) {
        val tracks = songs.filter { engineFor(it) === onlineEngine }.distinctBy(Song::stableSongKey)
        if (tracks.isEmpty()) return
        restoreJob.join()
        switching.withLock {
            tracks.forEach(::rememberSong)
            onlineRadio = true
            selectEngine(onlineEngine, resume = false)
            onlineEngine.setAutoplayEnabled(true)
            onlineEngine.setContext(tracks.map(Song::stableSongKey), 0, title)
            retainQueuedOnlineMetadata()
        }
    }

    internal fun setOnlineAutoplay(enabled: Boolean) {
        enqueue {
            onlineRadio = false
            onlineLibrary.setAutoplay(enabled)
            autoplayPreference = enabled
            onlineEngine.setAutoplayEnabled(enabled)
            saveRequests.trySend(Unit)
        }
    }

    internal fun hideOnlineTrack(song: Song) {
        if (engineFor(song) !== onlineEngine) return
        enqueue {
            val key = song.stableSongKey
            onlineLibrary.setNotInterested(key, true, song)
            onlineHidden = onlineHidden + key
            onlineEngine.excludeSuggestion(key)
            resonanceRepository.recordExplicitFeedback(song, notInterested = true)
        }
    }

    internal fun addOnlinePlaylistToQueue(songs: List<Song>) {
        enqueue {
            songs.filter { engineFor(it) === onlineEngine }.distinctBy(Song::stableSongKey).forEach {
                rememberSong(it)
                onlineEngine.addToQueue(it.stableSongKey)
            }
        }
    }

    internal suspend fun skipNextManually(entryId: String) {
        val active = withActiveQueue { it }
        active.skipNext(allowed = {
            engine === active && active.snapshot.value.currentItem?.queueItemId == entryId
        }) { explicitSkipEntry = it }
    }

    internal fun consumeExplicitSkip(previousEntry: String?): Boolean {
        val skipped = previousEntry != null && explicitSkipEntry == previousEntry
        if (skipped) explicitSkipEntry = null
        return skipped
    }

    private fun engineFor(song: Song) =
        if (song.stableSongKey.startsWith(LayaOnlineTrack.KEY_PREFIX)) onlineEngine else offlineEngine

    fun playNext(song: Song) {
        enqueue {
            rememberSong(song)
            engineFor(song).playNext(song.stableSongKey)
        }
    }

    fun addToQueue(song: Song) {
        enqueue {
            rememberSong(song)
            engineFor(song).addToQueue(song.stableSongKey)
        }
    }

    fun jumpTo(queueItemId: String) {
        enqueue {
            engine.jumpTo(queueItemId)
        }
    }

    fun jumpToSong(song: Song) {
        val currentSnap = engine.snapshot.value
        val target = currentSnap.items.firstOrNull { it.trackKey == song.stableSongKey }
        target?.let { jumpTo(it.queueItemId) }
    }

    fun remove(queueItemId: String) {
        enqueue {
            engine.remove(queueItemId)
            if (engine === onlineEngine) retainQueuedOnlineMetadata()
        }
    }

    internal suspend fun queueSongWithUndo(song: Song, next: Boolean): (suspend () -> Boolean)? = withActiveQueue {
        if (!song.isAvailable) return@withActiveQueue null
        rememberSong(song)
        val target = engineFor(song)
        val entry = if (next) target.playNext(song.stableSongKey) else target.addToQueue(song.stableSongKey)
        if (target === onlineEngine) retainQueuedOnlineMetadata()
        suspend {
            withActiveQueue {
                val undone = target.undoInsertion(entry.queueItemId)
                if (target === onlineEngine) retainQueuedOnlineMetadata()
                undone
            }
        }
    }

    internal suspend fun removeUpcomingWithUndo(ids: Set<String>): (suspend () -> Boolean)? = withActiveQueue { target ->
        val removal = target.removeUpcoming(ids)
        if (target === onlineEngine) retainQueuedOnlineMetadata()
        if (removal.entries.isEmpty()) return@withActiveQueue null
        suspend {
            withActiveQueue {
                val undone = target.undoRemoval(removal)
                if (target === onlineEngine) retainQueuedOnlineMetadata()
                undone
            }
        }
    }

    internal fun reorderUpcoming(fromId: String, toId: String) {
        enqueue { engine.reorderUpcoming(fromId, toId) }
    }

    internal fun moveUpcoming(ids: Set<String>, next: Boolean) {
        enqueue { engine.moveUpcoming(ids, next) }
    }

    fun removePriority(index: Int) {
        val userEntries = _userQueueEntries.value
        if (index in userEntries.indices) {
            remove(userEntries[index].queueItem.queueItemId)
        }
    }

    fun removeBase(index: Int) {
        val contextEntries = _contextQueueEntries.value
        if (index in contextEntries.indices) {
            remove(contextEntries[index].queueItem.queueItemId)
        }
    }

    fun clearQueue() {
        enqueue {
            engine.clearUpcoming()
            if (engine === onlineEngine) retainQueuedOnlineMetadata()
        }
    }

    fun toggleShuffle() {
        enqueue {
            engine.toggleShuffle()
        }
    }

    fun cycleRepeatMode() {
        enqueue {
            engine.cycleRepeat()
        }
    }

    fun toggleAutoplay() {
        enqueue {
            if (engine === onlineEngine) {
                val enabled = !onlineEngine.snapshot.value.isAutoplay
                onlineRadio = false
                onlineLibrary.setAutoplay(enabled)
                autoplayPreference = enabled
                onlineEngine.setAutoplayEnabled(enabled)
                saveRequests.trySend(Unit)
            } else {
                engine.toggleAutoplay()
            }
        }
    }

    fun clearRecommendations() {
        enqueue { engine.clearRecommendations() }
    }

    fun refreshRecommendations() {
        enqueue { engine.refreshRecommendations() }
    }

    fun excludeRecommendation(song: Song, byArtist: Boolean) {
        enqueue {
            if (byArtist) {
                recommendationPreferences.excludeArtist(song.artist)
            } else {
                recommendationPreferences.excludeTrack(song.stableSongKey)
            }
            resonanceRepository.recordExplicitFeedback(song, notInterested = true)
            if (byArtist) engine.refreshRecommendations() else engine.excludeSuggestion(song.stableSongKey)
        }
    }

    val hiddenOfflineTracks = recommendationPreferences.excludedTrackKeys

    fun restoreOfflineRecommendation(song: Song) {
        if (engineFor(song) !== offlineEngine) return
        enqueue {
            recommendationPreferences.restoreTrack(song.stableSongKey)
            offlineEngine.restoreSuggestion(song.stableSongKey)
        }
    }

    fun reorderWithinSection(section: QueueOrigin, fromIndex: Int, toIndex: Int) {
        enqueue {
            engine.reorderWithinSection(section, fromIndex, toIndex)
        }
    }

    fun saveQueueAsPlaylist(): List<String> {
        return engine.getTracksForPlaylist().filterNot { it.startsWith(LayaOnlineTrack.KEY_PREFIX) }
    }

    internal suspend fun saveOnlineQueueAsPlaylist(): Boolean = withActiveQueue { active ->
        if (active !== onlineEngine) return@withActiveQueue false
        val songs = active.getTracksForPlaylist().mapNotNull(onlineSongs::get)
        if (songs.isEmpty()) return@withActiveQueue false
        onlineLibrary.savePlaylist("Saved queue", songs)
        true
    }

    private suspend fun persistQueue() {
        val state = offlineEngine.snapshot.value
        val saved = checkpoints[offlineEngine]?.takeIf { it.first == state.currentItem?.queueItemId }
        if (state == persistedSnapshot) {
            if (saved != null) queueDao.updatePosition(saved.first, saved.second)
            return
        }
        val originalOrder = state.originalContextOrder.withIndex().associate { (index, id) -> id to index }
        val entries = state.items.mapIndexed { index, item ->
            QueueItemEntity(item.queueItemId, item.trackKey, item.origin.name, index, originalOrder[item.queueItemId])
        }
        queueDao.persistQueue(
            entries,
            QueueStateEntity(
                currentIndex = state.currentIndex,
                positionMs = saved?.second ?: 0L,
                isShuffle = state.isShuffle,
                repeatMode = state.repeatMode.name,
                isAutoplay = state.isAutoplay,
                contextSourceTitle = state.contextSourceTitle,
                contextTrackKeys = Json.encodeToString(SavedQueueContext(state.contextTrackKeys,
                    anchor = state.sessionAnchor, rejected = state.rejectedTracks))
            )
        )
        persistedSnapshot = state
    }

    private suspend fun persistOnlineQueue() {
        val state = onlineEngine.snapshot.value
        val saved = checkpoints[onlineEngine]?.takeIf { it.first == state.currentItem?.queueItemId }
        val tracks = (state.items.map { it.trackKey } + state.contextTrackKeys + state.rejectedTracks +
            listOfNotNull(state.sessionAnchor))
            .distinct().mapNotNull(onlineSongs::get).map(LayaOnlineTrack::fromSong)
        val document = SavedOnlineQueue(state.items, state.currentIndex, saved?.second ?: 0,
            state.isShuffle, state.repeatMode, state.contextSourceTitle, state.originalContextOrder,
            state.contextTrackKeys, tracks, engine === onlineEngine, onlineRadio, state.sessionAnchor, state.rejectedTracks)
        if (document == lastOnlineSave || (lastOnlineSave == null && document.items.isEmpty())) return
        database.onlineStateDao().write(OnlineStateEntity("queue", Json.encodeToString(document)))
        lastOnlineSave = document
    }

    private suspend fun <T> readOnlineState(read: suspend () -> T): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w("LayaQueue", "Unable to read online playback state: ${failure.javaClass.simpleName}")
        null
    }

    private suspend fun restoreQueueFromDb() {
        try {
            val online = readOnlineState {
                database.onlineStateDao().read("queue")?.let { Json.decodeFromString<SavedOnlineQueue>(it) }
            }
            val settings = readOnlineState { onlineLibrary.settingsSnapshot() }
            autoplayPreference = settings?.autoplayEnabled == true
            onlineHidden = settings?.hidden.orEmpty()
            if (online != null) {
                online.tracks.mapNotNull { it.toSong() }.forEach(::rememberSong)
                onlineRadio = online.radio
                onlineEngine.restoreFromPersistence(online.items, online.index, online.shuffle,
                    online.repeat, autoplayPreference || onlineRadio, online.source, online.positionMs, online.originalOrder, online.contextKeys,
                    online.anchor, online.rejected)
                onlineEngine.snapshot.value.currentItem?.let {
                    checkpoints[onlineEngine] = it.queueItemId to online.positionMs
                }
                if (online.active) activeEngine.value = onlineEngine
                lastOnlineSave = online
            } else {
                onlineEngine.setAutoplayEnabled(autoplayPreference)
            }
            val (savedItems, savedState) = queueDao.readQueue()
            if (savedState == null) return
            val legacyContext = savedState.contextTrackKeys?.let { encoded ->
                try {
                    if (encoded.startsWith("{")) {
                        Json.decodeFromString<SavedQueueContext>(encoded).also { context ->
                            if (online == null) context.onlineTracks.mapNotNull { it.toSong() }.forEach(::rememberSong)
                        }
                    } else SavedQueueContext(Json.decodeFromString<List<String>>(encoded))
                } catch (_: SerializationException) { null }
            }
            val current = savedItems.getOrNull(savedState.currentIndex)
            val repeat = runCatching { RepeatMode.valueOf(savedState.repeatMode) }.getOrDefault(RepeatMode.OFF)
            for (target in listOf(offlineEngine, onlineEngine)) {
                if (target === onlineEngine && online != null) continue
                val matches = savedItems.filter {
                    it.trackKey.startsWith(LayaOnlineTrack.KEY_PREFIX) == (target === onlineEngine)
                }
                if (matches.isEmpty()) continue
                val index = matches.indexOfFirst { it.queueItemId == current?.queueItemId }
                val position = if (index >= 0) savedState.positionMs else 0L
                target.restoreFromPersistence(matches.map {
                    QueueItem(it.queueItemId, it.trackKey,
                        runCatching { QueueOrigin.valueOf(it.origin) }.getOrDefault(QueueOrigin.CONTEXT))
                }, index.takeIf { it >= 0 } ?: 0, savedState.isShuffle, repeat,
                    if (target === offlineEngine) savedState.isAutoplay else autoplayPreference, savedState.contextSourceTitle, position,
                    matches.filter { it.originalContextOrder != null }.sortedBy { it.originalContextOrder }.map { it.queueItemId },
                    legacyContext?.contextTrackKeys?.filter {
                        it.startsWith(LayaOnlineTrack.KEY_PREFIX) == (target === onlineEngine)
                    },
                    legacyContext?.anchor?.takeIf {
                        it.startsWith(LayaOnlineTrack.KEY_PREFIX) == (target === onlineEngine)
                    },
                    legacyContext?.rejected.orEmpty())
                target.snapshot.value.currentItem?.let { checkpoints[target] = it.queueItemId to position }
                if (target === onlineEngine && index >= 0) activeEngine.value = onlineEngine
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.e("LayaQueue", "Unable to restore playback state: ${failure.javaClass.simpleName}")
        }
    }
}
