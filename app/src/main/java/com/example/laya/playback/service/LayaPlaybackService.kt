package com.example.laya.playback.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.laya.data.remote.LayaMusicRepository
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.data.remote.StreamUnavailable
import com.example.laya.playback.player.QueueOrigin
import com.example.laya.recommendation.ResonanceRepository
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.example.laya.MainActivity
import com.example.laya.R
import com.example.laya.data.local.preferences.PreferenceManager
import com.example.laya.data.repository.ArtworkRepository
import com.example.laya.data.repository.MusicRepository
import com.example.laya.data.repository.OnlineLibraryRepository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.example.laya.playback.player.LayaDiagnostics
import com.example.laya.playback.player.LayaDiagnostics.Event
import com.example.laya.data.remote.ConnectionIssue
import com.example.laya.domain.model.Song
import com.example.laya.playback.audiofx.EqualizerManager
import com.example.laya.playback.audiofx.LayaAudioProcessor
import com.example.laya.playback.audiofx.SoundStudioManager
import com.example.laya.playback.download.LayaDownloadManager
import com.example.laya.playback.player.PlaybackFailure
import com.example.laya.playback.player.PlaybackQueueManager
import com.example.laya.playback.player.QueueItem
import com.example.laya.playback.player.SleepTimerManager
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException

import javax.inject.Inject

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@AndroidEntryPoint
class LayaPlaybackService : MediaLibraryService() {


    @Inject
    lateinit var musicRepository: MusicRepository

    @Inject
    lateinit var artworkRepository: ArtworkRepository

    @Inject
    lateinit var queueManager: PlaybackQueueManager

    @Inject
    lateinit var equalizerManager: EqualizerManager

    @Inject
    lateinit var audioProcessor: LayaAudioProcessor

    @Inject
    lateinit var soundStudioManager: SoundStudioManager

    @Inject
    lateinit var sleepTimer: SleepTimerManager

    @Inject
    lateinit var preferences: PreferenceManager

    @Inject
    lateinit var onlineRepository: LayaMusicRepository

    @Inject
    lateinit var onlineLibrary: OnlineLibraryRepository

    @Inject
    lateinit var downloadManager: LayaDownloadManager

    @Inject
    lateinit var resonanceRepository: ResonanceRepository

    private lateinit var meter: OnlinePlaybackMeter
    private lateinit var offlineMeter: OfflinePlaybackMeter
    private var prefetchJob: Job? = null
    private var prefetchedTransition: Pair<String, String>? = null


    private var consecutiveOnlineFailures = 0
    private var streamingWakeMode = false
    private var pendingNetworkRecovery: Pair<String, PlaybackException>? = null
    private var recoveredEntry: String? = null
    private lateinit var projection: Media3QueueProjection
    private var playerListener: Player.Listener? = null
    private var checkpointJob: Job? = null
    private var terminalJob: Job? = null
    private var player: ExoPlayer? = null
    private var mediaLibrarySession: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, failure ->
        android.util.Log.e("LayaPlayback", "Playback operation failed: ${failure.javaClass.simpleName}")
        queueManager.reportFailure(PlaybackFailure.OTHER)
    })


    private val networkEvents = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = LayaDiagnostics.record(Event.NETWORK_CHANGED, code = 1)
        override fun onLost(network: Network) = LayaDiagnostics.record(Event.NETWORK_CHANGED, code = 0)
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                scope.launch { recoverAfterNetworkReturn() }
            }
        }
    }
    private var networkManager: ConnectivityManager? = null
    private var taskRemoved = false
    private var gaplessPlayback = true

    private suspend fun recoverAfterNetworkReturn() {
        val pending = pendingNetworkRecovery ?: return
        val currentPlayer = player ?: return
        queueManager.withActiveQueue { engine ->
            if (pendingNetworkRecovery != pending) return@withActiveQueue
            pendingNetworkRecovery = null
            val (entry, error) = pending
            if (engine.snapshot.value.currentItem?.queueItemId != entry || currentPlayer.currentMediaItem?.mediaId != entry ||
                currentPlayer.playerError !== error || !currentPlayer.playWhenReady
            ) return@withActiveQueue
            recoveredEntry = entry
            LayaDiagnostics.record(Event.RETRY_REQUESTED, ConnectionIssue.CONNECTION)
            queueManager.reportFailure(null)
            currentPlayer.prepare()
        }
    }

    private var isCurrentLiked: Boolean = false
    private var likeObservationJob: Job? = null

    private inner class LayaForwardingPlayer(player: Player) : ForwardingPlayer(player) {
        override fun getDuration(): Long {
            val measured = super.getDuration()
            return if (measured > 0L && measured != C.TIME_UNSET) {
                measured
            } else {
                currentMediaItem?.mediaMetadata?.extras?.getLong("durationMs")
                    ?.takeIf { it > 0L } ?: measured
            }
        }

        override fun seekToNext() = requestNext()
        override fun seekToNextMediaItem() = requestNext()
        override fun seekToPrevious() = requestPrevious()
        override fun seekToPreviousMediaItem() = requestPrevious()

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (!taskRemoved || !playWhenReady) super.setPlayWhenReady(playWhenReady)
        }

        override fun play() {
            if (taskRemoved) return
            if (playbackState == Player.STATE_IDLE &&
                currentMediaItem?.localConfiguration?.uri?.scheme == LayaOnlineTrack.SCHEME
            ) prepare()
            super.play()
        }
    }

    private fun requestNext() {
        val entryId = player?.currentMediaItem?.mediaId ?: return
        scope.launch { queueManager.skipNextManually(entryId) }
    }

    private fun requestPrevious() {
        scope.launch { queueManager.withActiveQueue { engine -> player?.let { engine.skipPrevious(it.currentPosition) } } }
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "laya_playback_channel"
        const val ACTION_TOGGLE_LIKE = "com.example.laya.ACTION_TOGGLE_LIKE"

        // Android Auto Browse IDs
        const val BROWSE_ROOT = "root"
        const val BROWSE_RECENT = "recent"
        const val BROWSE_LIBRARY = "library"
        const val BROWSE_PLAYLISTS = "playlists"
    }

    override fun onCreate() {
        super.onCreate()
        LayaDiagnostics.record(Event.SERVICE_STARTED)
        networkManager = getSystemService(ConnectivityManager::class.java)?.takeIf { manager ->
            runCatching { manager.registerDefaultNetworkCallback(networkEvents) }.isSuccess
        }
        createNotificationChannel()
        equalizerManager.suppressNativeEffects(true)
        soundStudioManager.startRouteMonitoring()
        meter = OnlinePlaybackMeter(onlineLibrary) { track, activeMs, totalMs, completed, skipped, failed, recommended, token ->
            scope.launch {
                resonanceRepository.recordPlaybackOutcome(
                    song = track,
                    activePlaybackMs = activeMs,
                    totalDurationMs = totalMs,
                    completed = completed,
                    skipped = skipped,
                    interrupted = false,
                    failed = failed,
                    recommended = recommended,
                    transport = if (downloadManager.localAudioFileForKey(track.stableSongKey) != null) "DOWNLOADED" else "STREAMED",
                    dedupeToken = token
                )
            }
        }
        offlineMeter = OfflinePlaybackMeter(queueManager::recordOfflinePlayback) { key, title, artist, activeMs, totalMs, completed, skipped, recommended, token ->
            scope.launch {
                val track = musicRepository.getSongByKeyDirect(key) ?: Song(
                    title = title,
                    artist = artist,
                    album = "",
                    durationMs = totalMs,
                    storedKey = key,
                    isOnline = false
                )
                resonanceRepository.recordPlaybackOutcome(
                    song = track,
                    activePlaybackMs = activeMs,
                    totalDurationMs = totalMs,
                    completed = completed,
                    skipped = skipped,
                    interrupted = false,
                    failed = false,
                    recommended = recommended,
                    transport = "LOCAL",
                    dedupeToken = token
                )
            }
        }

        // Configure default notification provider with channel ID, notification ID, and alpha-only small icon
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(NOTIFICATION_ID)
            .setChannelId(CHANNEL_ID)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_notification_small)
        setMediaNotificationProvider(notificationProvider)

        // Initialize single ExoPlayer instance
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(
            DataSource.Factory { OnlineDataSource(this, onlineRepository, downloadManager) }
        ).setLoadErrorHandlingPolicy(OnlineLoadErrorPolicy())
        val rendererFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val pcmSink = DefaultAudioSink.Builder(context)
                    // Media3's high-resolution float sink path bypasses user processors.
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(audioProcessor))
                    .setAudioTrackProvider { config, attributes, sessionId ->
                        DefaultAudioSink.AudioTrackProvider.DEFAULT
                            .getAudioTrack(config, attributes, sessionId)
                            .also(soundStudioManager::observeOutputTrack)
                    }
                    .build()
                return object : ForwardingAudioSink(pcmSink) {
                    override fun supportsFormat(format: Format): Boolean =
                        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

                    override fun getFormatSupport(format: Format): Int =
                        if (audioProcessor.requiresPcm && format.sampleMimeType != MimeTypes.AUDIO_RAW) {
                            AudioSink.SINK_FORMAT_UNSUPPORTED
                        } else {
                            super.getFormatSupport(format)
                        }

                    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
                        if (audioProcessor.requiresPcm) AudioOffloadSupport.DEFAULT_UNSUPPORTED
                        else super.getFormatOffloadSupport(format)
                }
            }
        }.setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(this, rendererFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player = exo
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                LayaDiagnostics.record(Event.AUDIO_DECODER_READY)
            }
        })

        val forwardingPlayer = LayaForwardingPlayer(exo)

        // Session Activity PendingIntent opens MainActivity
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val initialLikeButton = buildLikeCommandButton(false)

        mediaLibrarySession = MediaLibrarySession.Builder(this, forwardingPlayer, LibrarySessionCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .setCustomLayout(ImmutableList.of(initialLikeButton))
            .build()

        projection = Media3QueueProjection(exo) { entries ->
            val songs = queueManager.resolveQueueSongs(entries.map { it.trackKey })
            entries.map { toMediaItem(it, songs[it.trackKey] ?: downloadManager.downloadedSong(it.trackKey)) }
        }

        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerManager.bindAudioSession(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val queueItemId = mediaItem?.mediaId
                val completed = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                val previousEntry = meter.activeEntryId ?: offlineMeter.activeEntryId
                val skipped = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                    queueManager.consumeExplicitSkip(previousEntry)
                measurePlayback(exo, completed = completed, skipped = skipped)
                prefetchNext(exo)
                val tagKey = mediaItem?.localConfiguration?.tag as? String
                val online = mediaItem?.localConfiguration?.uri?.scheme == LayaOnlineTrack.SCHEME &&
                    (tagKey == null || downloadManager.localAudioFileForKey(tagKey) == null)
                if (streamingWakeMode != online) {
                    streamingWakeMode = online
                    exo.setWakeMode(if (online) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
                }
                if ((reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                    && sleepTimer.stopAtSongBoundary()
                ) exo.pause()
                observeFavorite(mediaItem?.localConfiguration?.tag as? String)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) {
                    if (queueItemId != null) {
                        scope.launch {
                            queueManager.withActiveQueue { engine ->
                                engine.onPlayerTransition(queueItemId) { exo.currentMediaItem?.mediaId == queueItemId }
                            }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING) {
                    LayaDiagnostics.record(Event.BUFFERING)
                    measurePlayback(exo)
                } else if (playbackState == Player.STATE_IDLE) {
                    measurePlayback(exo)
                }
                if (playbackState == Player.STATE_ENDED) {
                    measurePlayback(exo, completed = true)
                    if (sleepTimer.stopAtSongBoundary() || sleepTimer.stopAtQueueBoundary()) {
                        exo.pause()
                        return
                    }
                    val entryId = exo.currentMediaItem?.mediaId ?: return
                    terminalJob?.cancel()
                    val engine = queueManager.engine
                    terminalJob = scope.launch {
                        engine.onTerminalPlayback(entryId) {
                            queueManager.engine === engine && exo.playWhenReady && exo.playbackState == Player.STATE_ENDED &&
                                exo.currentMediaItem?.mediaId == entryId
                        }
                    }
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED
                    )
                ) {
                    savePosition(exo)
                    prefetchNext(exo)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                measurePlayback(exo)
                checkpointJob?.cancel()
                if (isPlaying) {
                    consecutiveOnlineFailures = 0
                    recoveredEntry = null
                    pendingNetworkRecovery = null
                    LayaDiagnostics.record(Event.PLAYBACK_STARTED)
                }
                if (isPlaying) {
                    checkpointJob = scope.launch {
                        while (isActive) {
                            delay(1_000)
                            savePosition(exo)
                            measurePlayback(exo)
                            prefetchNext(exo)
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val item = exo.currentMediaItem
                if (item != null && error.errorCode in setOf(
                        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                    )
                ) scope.launch {
                    queueManager.withActiveQueue { it.markUnavailable(item.mediaId) }
                }
                if (item?.localConfiguration?.uri?.scheme == LayaOnlineTrack.SCHEME) {
                    meter.markFailure(item.mediaId)
                    val streamFailure = generateSequence<Throwable>(error) { it.cause }
                        .take(8).filterIsInstance<StreamUnavailable>().firstOrNull()
                    val issue = streamFailure?.issue
                    LayaDiagnostics.record(Event.PLAYBACK_ERROR, issue, error.errorCode)
                    val unavailable = streamFailure?.retryable == false && issue !in setOf(
                        ConnectionIssue.TLS
                    )
                    scope.launch {
                        queueManager.withActiveQueue { engine ->
                            val current = engine.snapshot.value.currentItem
                            if (current?.queueItemId != item.mediaId ||
                                exo.currentMediaItem?.mediaId != item.mediaId || exo.playerError !== error
                            ) return@withActiveQueue
                            if (exo.playWhenReady) consecutiveOnlineFailures++
                            val skip = unavailable && current.origin == QueueOrigin.AUTOPLAY && exo.playWhenReady &&
                                onlineRepository.hasStreamingNetwork() && consecutiveOnlineFailures < 3
                            if (skip && engine.skipFailedEntry(item.mediaId) {
                                    exo.currentMediaItem?.mediaId == item.mediaId && exo.playerError === error
                                }
                            ) return@withActiveQueue
                            val network = networkManager
                            val validated = network?.getNetworkCapabilities(network.activeNetwork)
                                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                            val canRecover = streamFailure?.retryable == true &&
                                issue in setOf(ConnectionIssue.CONNECTION, ConnectionIssue.DNS, ConnectionIssue.TIMEOUT) &&
                                !validated && exo.playWhenReady && recoveredEntry != item.mediaId
                            if (canRecover) pendingNetworkRecovery = item.mediaId to error else exo.pause()
                            consecutiveOnlineFailures = 0
                            queueManager.reportFailure(when (issue) {
                                ConnectionIssue.TLS -> PlaybackFailure.STREAM_TLS
                                else -> if (unavailable) PlaybackFailure.UNAVAILABLE else PlaybackFailure.NETWORK
                            })
                        }
                    }
                    return
                }
                val failure = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackFailure.NETWORK
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> PlaybackFailure.UNAVAILABLE
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> PlaybackFailure.UNSUPPORTED
                    else -> PlaybackFailure.OTHER
                }
                LayaDiagnostics.record(Event.PLAYBACK_ERROR, code = error.errorCode)
                queueManager.reportFailure(failure)
            }
        }
        playerListener = listener
        exo.addListener(listener)
        equalizerManager.bindAudioSession(exo.audioSessionId)
        scope.launch {
            queueManager.attachProjection(projection)
            queueManager.setProjectionReady(true)
        }
        scope.launch {
            preferences.preferencesFlow.map { it.playbackSpeed }.distinctUntilChanged().collect { speed ->
                exo.playbackParameters = PlaybackParameters(speed, 1.0f)
            }
        }
        scope.launch {
            preferences.preferencesFlow.map { it.gaplessPlayback }.distinctUntilChanged().collect { enabled ->
                gaplessPlayback = enabled
                exo.preloadConfiguration = if (enabled) ExoPlayer.PreloadConfiguration(2_000_000L)
                    else ExoPlayer.PreloadConfiguration.DEFAULT
                if (enabled) prefetchNext(exo) else {
                    prefetchJob?.cancel()
                    prefetchedTransition = null
                }
            }
        }
        scope.launch {
            val saved = preferences.preferencesFlow.first()
            equalizerManager.restore(saved)
            if (saved.eqEnabled) {
                soundStudioManager.importLegacyEqualizer(equalizerManager.bands.value, saved.loudnessGainMb)
            }
        }
        scope.launch {
            var previous: Int? = null
            preferences.preferencesFlow.map(onlineRepository::requestedBitrate).distinctUntilChanged().collect { bitrate ->
                val changed = previous != null && previous != bitrate
                previous = bitrate
                if (changed) {
                    val entryId = exo.currentMediaItem?.mediaId
                    queueManager.withActiveQueue { engine ->
                        if (engine.snapshot.value.currentItem?.queueItemId == entryId &&
                            exo.currentMediaItem?.mediaId == entryId &&
                            exo.currentMediaItem?.localConfiguration?.uri?.scheme == LayaOnlineTrack.SCHEME &&
                            exo.playbackState in listOf(Player.STATE_BUFFERING, Player.STATE_READY)
                        ) {
                            val index = exo.currentMediaItemIndex
                            val position = exo.currentPosition
                            val playing = exo.playWhenReady
                            exo.stop()
                            exo.seekTo(index, position)
                            exo.prepare()
                            exo.playWhenReady = playing
                        }
                    }
                }
            }
        }
    }

    private fun measurePlayback(exo: ExoPlayer, completed: Boolean = false, skipped: Boolean = false) {
        val item = exo.currentMediaItem
        val activelyPlaying = exo.isPlaying && exo.playbackState == Player.STATE_READY
        if (activelyPlaying && item != null) {
            queueManager.markSessionEntryPlayed(item.mediaId)
        }
        val key = item?.localConfiguration?.tag as? String
        val track = queueManager.onlineSong(key) ?: key?.let(downloadManager::downloadedSong)
        val isLocalDownload = key != null && downloadManager.localAudioFileForKey(key) != null
        val bitrate = if (isLocalDownload) 0 else key?.removePrefix(LayaOnlineTrack.KEY_PREFIX)?.let(onlineRepository.confirmedBitrates.value::get)
        val recommended = item?.mediaMetadata?.extras?.getBoolean("autoplay") == true
        meter.sample(item?.mediaId?.takeIf { track != null }, track, activelyPlaying, bitrate,
            recommended = recommended, completed = completed, skipped = skipped)
        val offlineTrack = item?.takeIf { key != null && track == null &&
            !key.startsWith(LayaOnlineTrack.KEY_PREFIX) }
        offlineMeter.sample(offlineTrack, activelyPlaying, completed, skipped, recommended)
    }

    private fun prefetchNext(exo: ExoPlayer) {
        if (taskRemoved || !gaplessPlayback) return
        val current = exo.currentMediaItem
        val index = exo.nextMediaItemIndex
        val next = if (index != C.INDEX_UNSET) exo.getMediaItemAt(index) else null
        val key = next?.localConfiguration?.tag as? String
        val transition = if (current != null && next != null && current.mediaId != next.mediaId &&
            key?.startsWith(LayaOnlineTrack.KEY_PREFIX) == true
        ) current.mediaId to next.mediaId else null
        if (transition == prefetchedTransition) return
        prefetchJob?.cancel()
        prefetchedTransition = null
        if (!exo.isPlaying || transition == null || key == null ||
            downloadManager.localAudioFileForKey(key) != null ||
            exo.duration <= 0 || exo.duration - exo.currentPosition > 15_000
        ) return
        prefetchedTransition = transition
        prefetchJob = scope.launch {
            try {
                withTimeoutOrNull(5_000) { onlineRepository.prewarmStream(key) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The normal stream resolver still runs when the entry opens.
            }
        }
    }

    private fun savePosition(exo: ExoPlayer) {
        val entry = exo.currentMediaItem ?: return
        queueManager.checkpointPosition(entry.mediaId, exo.currentPosition)
    }

    private fun observeFavorite(trackKey: String?) {
        likeObservationJob?.cancel()
        isCurrentLiked = false
        updateLikeButton(false)
        if (trackKey == null) return
        queueManager.reportFailure(null)
        likeObservationJob = scope.launch {
            val favourite = if (trackKey.startsWith(LayaOnlineTrack.KEY_PREFIX)) {
                onlineLibrary.catalogue.map { trackKey in it.favourites }.distinctUntilChanged()
            } else musicRepository.isSongLiked(trackKey)
            favourite.collect { liked ->
                isCurrentLiked = liked
                updateLikeButton(liked)
            }
        }
    }

    private fun toMediaItem(item: QueueItem, song: Song?): MediaItem {
        val uri = if (song != null) {
            when {
                !song.isAvailable -> Uri.EMPTY
                song.isOnline && !song.streamUrl.isNullOrEmpty() -> Uri.parse(song.streamUrl)
                song.contentUri.isNotEmpty() -> Uri.parse(song.contentUri)
                song.path.isNotEmpty() -> Uri.parse(song.path)
                else -> Uri.EMPTY
            }
        } else {
            if (item.trackKey.startsWith("http://") || item.trackKey.startsWith("https://") || item.trackKey.startsWith("content://") || item.trackKey.startsWith("file://")) {
                Uri.parse(item.trackKey)
            } else {
                Uri.EMPTY
            }
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song?.title ?: "Unknown Track")
            .setArtist(song?.artist ?: "Unknown Artist")
            .setAlbumTitle(song?.album ?: "Unknown Album")
            .setIsPlayable(true)

        metadataBuilder.setExtras(Bundle().apply {
            putLong("durationMs", song?.durationMs ?: 0L)
            putBoolean("autoplay", item.origin == QueueOrigin.AUTOPLAY)
        })

        val localArtworkUri = downloadManager.localArtworkFileForKey(item.trackKey)?.let { java.io.File(it.absolutePath).toURI().toString() }
        val isMissing = song?.isOnline != true && artworkRepository.isArtworkMissing(item.trackKey)
        val resolvedArtUri = localArtworkUri ?: song?.artworkUri

        if (!isMissing && !resolvedArtUri.isNullOrEmpty()) {
            metadataBuilder.setArtworkUri(Uri.parse(resolvedArtUri))
        } else {
            // Provide placeholder PNG byte array instead of invalid/missing URI
            val placeholderBytes = artworkRepository.getPlaceholderArtworkBytes()
            metadataBuilder.setArtworkData(placeholderBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        return MediaItem.Builder()
            .setMediaId(item.queueItemId)
            .setTag(item.trackKey)
            .setUri(uri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun buildLikeCommandButton(isLiked: Boolean): CommandButton {
        val likeCommand = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)
        val iconRes = if (isLiked) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off
        return CommandButton.Builder()
            .setDisplayName(if (isLiked) "Favorited" else "Favorite")
            .setIconResId(iconRes)
            .setSessionCommand(likeCommand)
            .build()
    }

    private fun updateLikeButton(isLiked: Boolean) {
        val button = buildLikeCommandButton(isLiked)
        mediaLibrarySession?.setCustomLayout(ImmutableList.of(button))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (taskRemoved) return
        taskRemoved = true
        player?.let(::savePosition)
        pendingNetworkRecovery = null
        scope.cancel()
        queueManager.setProjectionReady(false)
        projection.close()
        queueManager.detachProjection(projection)
        player?.pause()
        player?.stop()
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private inner class LibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            if (controller.isTrusted || controller.packageName == packageName) {
                sessionCommands.add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
            }
            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .remove(Player.COMMAND_SET_MEDIA_ITEM)
                .remove(Player.COMMAND_SET_REPEAT_MODE)
                .remove(Player.COMMAND_SET_SHUFFLE_MODE)
                .remove(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
                .build()

            val likeBtn = buildLikeCommandButton(isCurrentLiked)

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands.build())
                .setAvailablePlayerCommands(playerCommands)
                .setCustomLayout(ImmutableList.of(likeBtn))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_TOGGLE_LIKE) {
                if (!controller.isTrusted && controller.packageName != packageName) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val targetKey = player?.currentMediaItem?.localConfiguration?.tag as? String
                if (targetKey != null) {
                    val online = queueManager.onlineSong(targetKey)
                    scope.launch {
                        if (online != null) onlineLibrary.toggleFavourite(online)
                        else musicRepository.toggleLike(targetKey)
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        // Android Auto Browse Tree
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            controller: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val rootItem = MediaItem.Builder()
                .setMediaId(BROWSE_ROOT)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setTitle("LAYA")
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            controller: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return when (parentId) {
                BROWSE_ROOT -> {
                    val items = ImmutableList.of(
                        createBrowsableItem(BROWSE_RECENT, "Recently Played"),
                        createBrowsableItem(BROWSE_LIBRARY, "All Songs"),
                        createBrowsableItem(BROWSE_PLAYLISTS, "Playlists")
                    )
                    Futures.immediateFuture(LibraryResult.ofItemList(items, params))
                }
                BROWSE_LIBRARY -> {
                    val future = SettableFuture<LibraryResult<ImmutableList<MediaItem>>>()
                    scope.launch {
                        val songs = musicRepository.getAllSongs().first()
                        val mediaItems = songs.map { song ->
                            MediaItem.Builder()
                                .setMediaId(song.stableSongKey)
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(song.title)
                                        .setArtist(song.artist)
                                        .setAlbumTitle(song.album)
                                        .setIsPlayable(true)
                                        .setIsBrowsable(false)
                                        .build()
                                )
                                .build()
                        }
                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(mediaItems), params))
                    }
                    future
                }
                else -> {
                    Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
                }
            }
        }
    }

    private fun createBrowsableItem(id: String, title: String): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LAYA Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Media controls for LAYA music player"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        LayaDiagnostics.record(Event.SERVICE_STOPPED)
        networkManager?.let { manager -> runCatching { manager.unregisterNetworkCallback(networkEvents) } }
        networkManager = null
        if (!taskRemoved) player?.let(::savePosition)
        meter.sample(null, null, playing = false, confirmedBitrate = null)
        offlineMeter.sample(null, playing = false)
        queueManager.setProjectionReady(false)
        projection.close()
        queueManager.detachProjection(projection)
        scope.cancel()
        playerListener?.let { player?.removeListener(it) }
        playerListener = null
        equalizerManager.release()
        soundStudioManager.stopRouteMonitoring()
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        player?.release()
        player = null
        super.onDestroy()
    }
}

private class SettableFuture<T> : com.google.common.util.concurrent.AbstractFuture<T>() {
    public override fun set(value: T): Boolean = super.set(value)
    public override fun setException(throwable: Throwable): Boolean = super.setException(throwable)
}
