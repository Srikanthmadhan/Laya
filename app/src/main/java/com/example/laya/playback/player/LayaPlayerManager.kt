package com.example.laya.playback.player

import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.EqualizerManager
import com.example.laya.playback.audiofx.SoundStudioManager
import com.example.laya.playback.service.LayaPlaybackService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Singleton
class LayaPlayerManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    val queueManager: PlaybackQueueManager,
    val equalizerManager: EqualizerManager,
    val soundStudioManager: SoundStudioManager,
    val sleepTimerManager: SleepTimerManager,
    private val musicRepository: MusicRepository,
    private val onlineLibrary: OnlineLibraryRepository,
    private val onlineRepository: LayaMusicRepository,
    private val preferenceManager: PreferenceManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState = _connectionState.asStateFlow()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val playbackRequests = AtomicLong()
    private val commands = Channel<suspend (MediaController) -> Unit>(Channel.UNLIMITED)
    private val handler = Handler(Looper.getMainLooper())

    private var mediaController: MediaController? = null

    val currentSong: StateFlow<Song?> = queueManager.currentSong

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition = _bufferedPosition.asStateFlow()
    val confirmedBitrates = onlineRepository.confirmedBitrates

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    val repeatMode: StateFlow<RepeatMode> = queueManager.repeatMode
    val isShuffle: StateFlow<Boolean> = queueManager.isShuffle

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            _isBuffering.value = player.playbackState == Player.STATE_BUFFERING
            _currentPositionMs.value = player.currentPosition.coerceAtLeast(0L)
            _bufferedPosition.value = player.bufferedPosition.coerceAtLeast(0L)
            _durationMs.value = player.duration.coerceAtLeast(0L)
            _isPlaying.value = player.isPlaying
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_IS_LOADING_CHANGED)) {
                handler.removeCallbacks(positionUpdateRunnable)
                if (player.isPlaying || player.isLoading) handler.post(positionUpdateRunnable)
            }
        }
    }

    private val positionUpdateRunnable = object : Runnable {
        override fun run() {
            mediaController?.let { controller ->
                if (controller.isPlaying || controller.isLoading) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    _currentPositionMs.value = pos
                    _bufferedPosition.value = controller.bufferedPosition.coerceAtLeast(0L)
                    val dur = controller.duration.coerceAtLeast(0L)
                    _durationMs.value = dur

                }
            }
            if (mediaController?.let { it.isPlaying || it.isLoading } == true) handler.postDelayed(this, 300L)
        }
    }

    init {
        scope.launch {
            for (command in commands) {
                connect()
                val ready = withTimeoutOrNull(10_000) {
                    connectionState.combine(queueManager.projectionReady) { state, projected ->
                        state == ConnectionState.FAILED || (state == ConnectionState.CONNECTED && projected)
                    }.first { it }
                }
                val controller = mediaController
                if (ready == true && controller != null) {
                    try {
                        command(controller)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.e("LayaPlayback", "Unable to apply playback command: ${failure.javaClass.simpleName}")
                        queueManager.reportFailure(PlaybackFailure.OTHER)
                    }
                } else {
                    if (ready == null && connectionState.value == ConnectionState.CONNECTING) disconnect()
                    queueManager.reportFailure(PlaybackFailure.CONNECTION)
                }
            }
        }

        // Observe speed from preferences
        scope.launch {
            preferenceManager.preferencesFlow.collect { prefs ->
                _playbackSpeed.value = prefs.playbackSpeed

            }
        }

        scope.launch {
            queueManager.activeSnapshot.map { it.currentItem?.queueItemId }.distinctUntilChanged().collect { id ->
                if (id != null) {
                    _currentPositionMs.value = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L
                    _bufferedPosition.value = mediaController?.bufferedPosition?.coerceAtLeast(0L) ?: 0L
                    _durationMs.value = mediaController?.duration?.coerceAtLeast(0L) ?: 0L
                }
            }
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        _connectionState.value = ConnectionState.CONNECTING
        val token = SessionToken(context, ComponentName(context, LayaPlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (mediaController === controller) {
                        disconnect()
                    }
                }
            })
            .buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture === future) {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    _connectionState.value = ConnectionState.CONNECTED
                    _isPlaying.value = controller.isPlaying
                    _currentPositionMs.value = controller.currentPosition.coerceAtLeast(0L)
                    _bufferedPosition.value = controller.bufferedPosition.coerceAtLeast(0L)
                    _durationMs.value = controller.duration.coerceAtLeast(0L)
                    if (controller.isPlaying) handler.post(positionUpdateRunnable)
                } catch (failure: Exception) {
                    disconnect()
                    _connectionState.value = ConnectionState.FAILED
                    Log.w("LayaPlayback", "Playback controller connection failed: ${failure.javaClass.simpleName}")
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        handler.removeCallbacks(positionUpdateRunnable)
        mediaController?.removeListener(playerListener)
        mediaController = null
        val future = controllerFuture
        controllerFuture = null
        if (future != null) MediaController.releaseFuture(future)
        _isPlaying.value = false
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    fun playSong(song: Song) {
        requestPlayback { queueManager.startTrack(song) }
    }

    fun playCollection(songs: List<Song>, title: String, startIndex: Int = 0, shuffle: Boolean? = null) {
        if (songs.isNotEmpty()) {
            requestPlayback { queueManager.startContext(songs, startIndex = startIndex, sourceTitle = title, shuffle = shuffle) }
        }
    }

    private fun requestPlayback(start: suspend () -> Unit) {
        val request = playbackRequests.incrementAndGet()
        commands.trySend { controller ->
            if (request != playbackRequests.get()) return@trySend
            controller.currentMediaItem?.let { queueManager.checkpointPosition(it.mediaId, controller.currentPosition) }
            start()
        }
    }

    fun startOnlineRadio(songs: List<Song>, title: String) {
        val request = playbackRequests.incrementAndGet()
        commands.trySend { controller ->
            if (request != playbackRequests.get()) return@trySend
            controller.currentMediaItem?.let { queueManager.checkpointPosition(it.mediaId, controller.currentPosition) }
            queueManager.startOnlineRadio(songs, title)
        }
    }

    fun resumeMode(online: Boolean) {
        commands.trySend { controller ->
            controller.currentMediaItem?.let { queueManager.checkpointPosition(it.mediaId, controller.currentPosition) }
            if (online) queueManager.resumeOnline() else queueManager.resumeOffline()
            val entry = queueManager.engine.snapshot.value.currentItem
            if (entry?.queueItemId == controller.currentMediaItem?.mediaId &&
                entry?.trackKey?.startsWith(LayaOnlineTrack.KEY_PREFIX) == online && !controller.playWhenReady
            ) {
                if (controller.playbackState == Player.STATE_ENDED) controller.seekTo(0)
                if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                controller.play()
            }
        }
    }

    fun pausePlayback() {
        commands.trySend { it.pause() }
    }

    fun togglePlayPause() {
        commands.trySend { controller ->
            if (controller.playWhenReady && controller.playbackState != Player.STATE_ENDED) {
                controller.pause()
            } else if (controller.currentMediaItem != null) {
                if (controller.playbackState == Player.STATE_ENDED) controller.seekTo(0L)
                if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                controller.play()
            }
        }
    }

    fun retryPlayback() {
        val entryId = mediaController?.currentMediaItem?.mediaId
        commands.trySend { controller ->
            val item = controller.currentMediaItem ?: return@trySend
            if (entryId != null && item.mediaId != entryId) return@trySend
            LayaDiagnostics.record(LayaDiagnostics.Event.RETRY_REQUESTED)
            queueManager.reportFailure(null)
            if (controller.playbackState == Player.STATE_IDLE) {
                val position = controller.currentPosition.coerceAtLeast(0L)
                controller.seekTo(controller.currentMediaItemIndex, position)
                controller.prepare()
            }
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val entryId = mediaController?.currentMediaItem?.mediaId ?: return
        commands.trySend { controller ->
            if (controller.currentMediaItem?.mediaId == entryId) controller.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    fun skipNext() {
        commands.trySend { controller ->
            val entryId = controller.currentMediaItem?.mediaId ?: return@trySend
            scope.launch { queueManager.skipNextManually(entryId) }
        }
    }

    fun skipPrevious() {
        commands.trySend { controller -> queueManager.withActiveQueue { it.skipPrevious(controller.currentPosition) } }
    }

    fun setPlaybackSpeed(speed: Float) {
        scope.launch { preferenceManager.setPlaybackSpeed(speed) }
    }

    fun toggleShuffle() = queueManager.toggleShuffle()

    fun cycleRepeatMode() = queueManager.cycleRepeatMode()

    suspend fun toggleLikeCurrent(): Boolean {
        val trackKey = queueManager.activeSnapshotKey() ?: return false
        return toggleLike(trackKey)
    }

    suspend fun toggleLike(trackKey: String): Boolean = try {
        val online = queueManager.onlineSong(trackKey)
        if (online != null) onlineLibrary.toggleFavourite(online)
        else musicRepository.toggleLike(trackKey)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w("LayaPlayback", "Could not save favourite: ${failure.javaClass.simpleName}")
        queueManager.reportFailure(PlaybackFailure.OTHER)
        false
    }

}
