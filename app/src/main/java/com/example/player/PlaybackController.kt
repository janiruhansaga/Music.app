package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.HistoryDao
import com.example.data.local.ListeningSessionEntity
import com.example.data.local.ListeningStatsDao
import com.example.data.local.PlayHistoryEntity
import com.example.data.local.SongDao
import com.example.data.local.SongEntity
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.remote.NewPipeStreamExtractor
import com.example.data.remote.YouTubeMusicClient
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import com.example.widget.JHMusicWidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val playbackSpeed: Float = 1.0f,
    val autoplayEnabled: Boolean = true,
    val isLoadingAutoplay: Boolean = false,
    val autoplayStatusMessage: String? = null,
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Application-scoped controller wrapping Media3 [MediaController] connected to
 * [JHMusicPlaybackService]. Supports Smart Autoplay, Crossfade & Gapless Playback,
 * Shake-to-Skip, real-time Listening Stats tracking, Home Screen Widget sync,
 * Play Next, Playback Speed, Sleep Timer, Queue reordering, and Play History.
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val historyDao: HistoryDao,
    private val listeningStatsDao: ListeningStatsDao,
    private val youTubeMusicClient: YouTubeMusicClient,
    private val preferencesRepository: AppPreferencesRepository,
    private val streamExtractor: NewPipeStreamExtractor,
    private val shakeToSkipDetector: ShakeToSkipDetector,
    private val widgetUpdater: JHMusicWidgetUpdater,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ ->
        _state.update { it.copy(isBuffering = false, isLoadingAutoplay = false) }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)
    private val connectionMutex = Mutex()

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var mediaController: MediaController? = null
    private var lastRecordedHistoryId: String? = null
    private var lastAutoplaySeedId: String? = null
    private var activeAutoplaySeedId: String? = null
    private var pendingAutoSkipAfterFetch: Boolean = false
    private var queueSessionToken: Long = 0L
    private var autoplayRequestCounter: Long = 0L
    private var lastAutoRetriedTrackId: String? = null
    private var autoRetryCountForTrack: Int = 0
    private var autoplayJob: Job? = null
    private var sleepTimerJob: Job? = null
    private val recentSessionTracks = ArrayDeque<Track>()

    // Crossfade & Gapless state
    @Volatile private var crossfadeSeconds: Int = 0
    @Volatile private var gaplessPlaybackEnabled: Boolean = true
    private var crossfadeFadeInJob: Job? = null
    private var isCrossfadeFadingIn: Boolean = false
    private var crossfadeAdvancedForTrackId: String? = null

    // Shake-to-Skip state
    @Volatile private var shakeToSkipEnabled: Boolean = false
    @Volatile private var shakeSensitivity: Int = 2

    // Listening stats session accumulator (local Room JH Wrapped analytics)
    private var activeListeningTrack: Track? = null
    private var activeListeningAccumulatedMs: Long = 0L

    init {
        connectToService()
        startProgressTicker()
        observePlaybackPreferences()
    }

    private fun observePlaybackPreferences() {
        scope.launch {
            preferencesRepository.preferences.collect { prefs ->
                crossfadeSeconds = prefs.crossfadeSeconds
                gaplessPlaybackEnabled = prefs.gaplessPlaybackEnabled
                shakeToSkipEnabled = prefs.shakeToSkipEnabled
                shakeSensitivity = prefs.shakeSensitivity

                if (crossfadeSeconds <= 0) {
                    crossfadeFadeInJob?.cancel()
                    isCrossfadeFadingIn = false
                    runCatching {
                        mediaController?.takeIf { it.isConnected }?.volume = 1.0f
                    }
                }

                updateShakeDetectorState()

                val wasAutoplayEnabled = _state.value.autoplayEnabled
                _state.update { it.copy(autoplayEnabled = prefs.autoplayEnabled) }
                if (prefs.autoplayEnabled) {
                    if (!wasAutoplayEnabled) {
                        lastAutoplaySeedId = null
                    }
                    maybeAppendAutoplayTracks()
                }
            }
        }
    }

    private fun updateShakeDetectorState() {
        runCatching {
            if (shakeToSkipEnabled && _state.value.isPlaying) {
                shakeToSkipDetector.startListening(shakeSensitivity) {
                    scope.launch { skipNext() }
                }
                shakeToSkipDetector.updateSensitivity(shakeSensitivity)
            } else {
                shakeToSkipDetector.stopListening()
            }
        }
    }

    private fun flushListeningSession(minThresholdMs: Long = 5_000L) {
        val track = activeListeningTrack ?: return
        val accumulated = activeListeningAccumulatedMs
        activeListeningAccumulatedMs = 0L
        if (accumulated < minThresholdMs) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                listeningStatsDao.insertSession(
                    ListeningSessionEntity(
                        songId = track.id,
                        title = track.title,
                        artist = track.artist,
                        thumbnailUrl = track.thumbnailUrl,
                        listenedMs = accumulated,
                        playedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private fun startCrossfadeFadeIn(controller: MediaController) {
        val cfMs = crossfadeSeconds * 1_000L
        if (cfMs <= 0L) {
            controller.volume = 1.0f
            return
        }
        crossfadeFadeInJob?.cancel()
        isCrossfadeFadingIn = true
        val fadeInDurationMs = (cfMs / 2L).coerceIn(800L, 2_500L)
        crossfadeFadeInJob = scope.launch {
            val steps = 16
            val stepDelay = (fadeInDurationMs / steps).coerceAtLeast(40L)
            for (i in 1..steps) {
                if (!isActive) break
                val vol = 0.12f + (0.88f * i / steps)
                controller.volume = vol.coerceIn(0.12f, 1.0f)
                delay(stepDelay)
            }
            controller.volume = 1.0f
            isCrossfadeFadingIn = false
        }
    }

    private fun connectToService() {
        scope.launch {
            val controller = ensureConnected() ?: return@launch
            syncStateFromController(controller)
        }
    }

    private fun startProgressTicker() {
        scope.launch {
            while (isActive) {
                runCatching {
                    val controller = mediaController?.takeIf { it.isConnected }
                    if (controller != null && (controller.isPlaying || controller.playbackState == Player.STATE_BUFFERING)) {
                        val pos = controller.currentPosition.coerceAtLeast(0L)
                        val currentTrack = _state.value.currentTrack
                        val dur = controller.duration.takeIf { it > 0L }
                            ?: currentTrack?.durationMs
                            ?: 0L
                        _state.update {
                            it.copy(
                                positionMs = pos,
                                durationMs = dur,
                                isPlaying = controller.isPlaying,
                                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                            )
                        }

                        // Track real listening duration for JH Wrapped
                        if (controller.isPlaying && currentTrack != null) {
                            if (activeListeningTrack?.id != currentTrack.id) {
                                flushListeningSession()
                                activeListeningTrack = currentTrack
                            }
                            activeListeningAccumulatedMs += 250L
                            if (activeListeningAccumulatedMs >= 15_000L) {
                                flushListeningSession(minThresholdMs = 5_000L)
                            }
                        }

                        // Smooth DJ-style Crossfade ramp-out near track end
                        val cfMs = crossfadeSeconds * 1_000L
                        if (controller.isPlaying &&
                            cfMs > 0L &&
                            dur > (cfMs * 2L + 2_000L) &&
                            controller.hasNextMediaItem() &&
                            controller.repeatMode != Player.REPEAT_MODE_ONE
                        ) {
                            val remainingMs = (dur - pos).coerceAtLeast(0L)
                            if (remainingMs in 1L..cfMs) {
                                crossfadeFadeInJob?.cancel()
                                isCrossfadeFadingIn = false
                                val frac = (remainingMs.toFloat() / cfMs.toFloat()).coerceIn(0.08f, 1.0f)
                                controller.volume = frac
                                if (remainingMs <= 350L && crossfadeAdvancedForTrackId != currentTrack?.id) {
                                    crossfadeAdvancedForTrackId = currentTrack?.id
                                    controller.seekToNextMediaItem()
                                    startCrossfadeFadeIn(controller)
                                }
                            } else if (!isCrossfadeFadingIn && controller.volume < 0.99f) {
                                controller.volume = 1.0f
                            }
                        } else if (cfMs <= 0L && controller.volume < 0.99f) {
                            controller.volume = 1.0f
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncStateFromController(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            runCatching {
                flushListeningSession()
                crossfadeAdvancedForTrackId = null
                if (_state.value.sleepTimerEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    mediaController?.pause()
                    cancelSleepTimer()
                    return
                }

                val controller = mediaController?.takeIf { it.isConnected }
                if (controller != null) {
                    if (crossfadeSeconds > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        startCrossfadeFadeIn(controller)
                    } else {
                        crossfadeFadeInJob?.cancel()
                        isCrossfadeFadingIn = false
                        controller.volume = 1.0f
                        if (!gaplessPlaybackEnabled &&
                            crossfadeSeconds <= 0 &&
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            controller.isPlaying
                        ) {
                            // Brief non-gapless inter-track breath when user explicitly disabled Gapless
                            scope.launch {
                                runCatching {
                                    controller.pause()
                                    delay(350L)
                                    controller.play()
                                }
                            }
                        }
                    }
                }

                if (controller != null) {
                    syncStateFromController(controller)
                }

                mediaItem?.toTrackOrNull()?.let { track ->
                    activeListeningTrack = track
                    recordPlayHistory(track)
                    maybeAppendAutoplayTracks()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            runCatching {
                if (playbackState == Player.STATE_READY) {
                    autoRetryCountForTrack = 0
                    lastAutoRetriedTrackId = null
                }
                if (playbackState == Player.STATE_ENDED) {
                    flushListeningSession()
                    if (_state.value.sleepTimerEndOfTrack) {
                        cancelSleepTimer()
                    } else {
                        val controller = mediaController?.takeIf { it.isConnected }
                        if (controller != null && controller.repeatMode != Player.REPEAT_MODE_ONE) {
                            syncStateFromController(controller)
                            if (controller.hasNextMediaItem()) {
                                controller.seekToNextMediaItem()
                                controller.prepare()
                                controller.play()
                            } else if (_state.value.autoplayEnabled) {
                                maybeAppendAutoplayTracks(forceAutoSkip = true)
                            }
                        }
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            runCatching {
                val failedTrack = _state.value.currentTrack
                val controller = mediaController?.takeIf { it.isConnected }
                if (failedTrack != null && !failedTrack.isLocal) {
                    streamExtractor.markLastSourceFailed(failedTrack.id)

                    // Automatically failover up to 2 times to alternate extraction clients on 403/source error
                    val attempts = if (lastAutoRetriedTrackId == failedTrack.id) autoRetryCountForTrack else 0
                    if (controller != null && attempts < 2) {
                        lastAutoRetriedTrackId = failedTrack.id
                        autoRetryCountForTrack = attempts + 1
                        val resumePositionMs = controller.currentPosition.coerceAtLeast(0L)
                        _state.update { it.copy(isBuffering = true, errorMessage = null) }
                        scope.launch {
                            runCatching {
                                controller.seekTo(resumePositionMs)
                                controller.prepare()
                                controller.play()
                            }
                        }
                        return
                    }
                }
                _state.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        errorMessage = error.cause?.message ?: error.message ?: "Unable to play this track. Tap play to retry.",
                    )
                }
            }
        }
    }

    private fun syncStateFromController(player: Player) {
        runCatching {
            val queue = buildList {
                for (i in 0 until player.mediaItemCount) {
                    player.getMediaItemAt(i).toTrackOrNull()?.let { add(it) }
                }
            }
            val currentIndex = player.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
            val currentTrack = queue.getOrNull(currentIndex)
            val duration = player.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L

            if (!player.isPlaying) {
                flushListeningSession()
            }

            _state.update { prev ->
                prev.copy(
                    currentTrack = currentTrack,
                    queue = queue,
                    currentIndex = currentIndex,
                    isPlaying = player.isPlaying,
                    isBuffering = player.playbackState == Player.STATE_BUFFERING,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = duration,
                    shuffleEnabled = player.shuffleModeEnabled,
                    repeatMode = player.repeatMode,
                    playbackSpeed = player.playbackParameters.speed,
                    errorMessage = if (player.playbackState == Player.STATE_READY) null else prev.errorMessage,
                )
            }

            updateShakeDetectorState()
            widgetUpdater.updatePlayback(currentTrack, player.isPlaying)
        }
    }

    fun playTrack(track: Track, contextQueue: List<Track> = listOf(track)) {
        scope.launch {
            val (normalizedQueue, clickedIdx) = withContext(Dispatchers.Default) {
                runCatching {
                    val rawQueue = if (contextQueue.any { it.id == track.id }) {
                        contextQueue
                    } else {
                        listOf(track) + contextQueue
                    }
                    val idx = rawQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                    // Preserve tracks up to the tapped song, and filter out duplicate re-uploads
                    // from everything queued after it so Up Next never repeats the same song.
                    val beforeAndCurrent = rawQueue.subList(0, idx + 1)
                    val afterRaw = if (idx + 1 < rawQueue.size) {
                        rawQueue.subList(idx + 1, rawQueue.size)
                    } else {
                        emptyList()
                    }
                    val deduplicatedAfter = SongDeduplicator.filterUniqueCandidates(
                        candidates = afterRaw,
                        existing = beforeAndCurrent,
                    )
                    (beforeAndCurrent + deduplicatedAfter) to idx
                }.getOrElse { listOf(track) to 0 }
            }
            playQueue(normalizedQueue, clickedIdx)
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        queueSessionToken++
        autoplayRequestCounter++
        autoplayJob?.cancel()
        autoplayJob = null
        lastAutoplaySeedId = null
        activeAutoplaySeedId = null
        pendingAutoSkipAfterFetch = false
        lastAutoRetriedTrackId = null
        autoRetryCountForTrack = 0
        // Cap the active queue window sent across Android Binder IPC to prevent TransactionTooLargeException
        val clampedInputIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val windowStart = if (tracks.size > MAX_ACTIVE_QUEUE_SIZE) {
            (clampedInputIdx - 10).coerceIn(0, tracks.size - MAX_ACTIVE_QUEUE_SIZE)
        } else {
            0
        }
        val windowEnd = (windowStart + MAX_ACTIVE_QUEUE_SIZE).coerceAtMost(tracks.size)
        val boundedTracks = tracks.subList(windowStart, windowEnd)
        val boundedStartIndex = (clampedInputIdx - windowStart).coerceIn(0, boundedTracks.lastIndex)

        boundedTracks.getOrNull(boundedStartIndex)?.takeIf { !it.isLocal }?.let {
            streamExtractor.clearFailedSources(it.id)
        }
        scope.launch {
            runCatching {
                val controller = ensureConnected() ?: return@launch
                val items = boundedTracks.map { it.toMediaItem() }
                val safeIndex = boundedStartIndex.coerceIn(0, items.lastIndex)
                _state.update {
                    it.copy(
                        currentTrack = boundedTracks[safeIndex],
                        queue = boundedTracks,
                        currentIndex = safeIndex,
                        errorMessage = null,
                        isBuffering = true,
                        isLoadingAutoplay = false,
                        autoplayStatusMessage = null,
                    )
                }
                controller.setMediaItems(items, safeIndex, 0L)
                controller.prepare()
                controller.play()
                recordPlayHistory(boundedTracks[safeIndex])
                syncStateFromController(controller)
                if (_state.value.queue.isEmpty()) {
                    _state.update {
                        it.copy(
                            currentTrack = boundedTracks[safeIndex],
                            queue = boundedTracks,
                            currentIndex = safeIndex,
                        )
                    }
                }
                maybeAppendAutoplayTracks()
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isBuffering = false,
                        errorMessage = err.message ?: "Unable to start playback. Tap to retry.",
                    )
                }
            }
        }
    }

    /**
     * Inserts a track immediately after the currently playing song ("Play Next").
     */
    fun playNext(track: Track) {
        scope.launch {
            runCatching {
                val controller = ensureConnected() ?: return@launch
                if (controller.mediaItemCount == 0) {
                    playTrack(track)
                } else {
                    val insertIndex = (controller.currentMediaItemIndex + 1)
                        .coerceIn(0, controller.mediaItemCount)
                    controller.addMediaItem(insertIndex, track.toMediaItem())
                    syncStateFromController(controller)
                }
            }
        }
    }

    fun addToQueue(track: Track) {
        scope.launch {
            runCatching {
                val controller = ensureConnected() ?: return@launch
                if (controller.mediaItemCount == 0) {
                    playTrack(track)
                } else {
                    controller.addMediaItem(track.toMediaItem())
                    syncStateFromController(controller)
                }
            }
        }
    }

    fun playQueueIndex(index: Int) {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (index in 0 until controller.mediaItemCount) {
                controller.seekToDefaultPosition(index)
                controller.play()
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            val count = controller.mediaItemCount
            if (fromIndex in 0 until count && toIndex in 0 until count && fromIndex != toIndex) {
                controller.moveMediaItem(fromIndex, toIndex)
                syncStateFromController(controller)
            }
        }
    }

    fun removeQueueItem(index: Int) {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (index in 0 until controller.mediaItemCount) {
                controller.removeMediaItem(index)
                syncStateFromController(controller)
            }
        }
    }

    fun togglePlayPause() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (controller.isPlaying) {
                controller.pause()
            } else {
                val hadError = _state.value.errorMessage != null
                if (hadError) {
                    _state.value.currentTrack?.takeIf { !it.isLocal }?.let {
                        streamExtractor.invalidateCache(it.id)
                    }
                    _state.update { it.copy(errorMessage = null, isBuffering = true) }
                }
                if (hadError || controller.playbackState == Player.STATE_IDLE || controller.playbackState == Player.STATE_ENDED) {
                    controller.prepare()
                }
                controller.play()
            }
        }
    }

    fun pausePlayback() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (controller.isPlaying || controller.playWhenReady) {
                controller.pause()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            val clamped = positionMs.coerceAtLeast(0L)
            controller.seekTo(clamped)
            _state.update { it.copy(positionMs = clamped) }
        }
    }

    fun skipNext() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
                controller.prepare()
                controller.play()
            } else if (_state.value.autoplayEnabled) {
                maybeAppendAutoplayTracks(forceAutoSkip = true)
            }
        }
    }

    fun skipPrevious() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            if (controller.currentPosition > 3_500L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
                controller.play()
            } else {
                controller.seekTo(0L)
            }
        }
    }

    fun toggleShuffle() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            controller.shuffleModeEnabled = !controller.shuffleModeEnabled
            syncStateFromController(controller)
        }
    }

    fun cycleRepeatMode() {
        runCatching {
            val controller = mediaController?.takeIf { it.isConnected } ?: return
            controller.repeatMode = when (controller.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            syncStateFromController(controller)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        runCatching {
            val clamped = speed.coerceIn(0.5f, 2.0f)
            mediaController?.takeIf { it.isConnected }?.setPlaybackParameters(PlaybackParameters(clamped, 1.0f))
            _state.update { it.copy(playbackSpeed = clamped) }
        }
    }

    fun setPlaybackParameters(speed: Float, pitch: Float) {
        runCatching {
            val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
            val clampedPitch = pitch.coerceIn(0.5f, 2.0f)
            mediaController?.takeIf { it.isConnected }?.setPlaybackParameters(PlaybackParameters(clampedSpeed, clampedPitch))
            _state.update { it.copy(playbackSpeed = clampedSpeed) }
        }
    }

    // MARK: - Sleep Timer

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        val totalMs = minutes * 60_000L
        _state.update {
            it.copy(
                sleepTimerRemainingMs = totalMs,
                sleepTimerEndOfTrack = false,
            )
        }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1_000L)
                remaining = (remaining - 1_000L).coerceAtLeast(0L)
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                mediaController?.pause()
                _state.update { it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false) }
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        _state.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepTimerEndOfTrack = true,
            )
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        _state.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepTimerEndOfTrack = false,
            )
        }
    }

    // MARK: - Smart Autoplay (Endless Radio)

    /**
     * Ensures Up Next songs are populated for the current track.
     * When [force] is true (e.g. user taps "Load Similar Songs" / Refresh in the Up Next tab),
     * clears any previous seed cache and fetches a fresh batch of similar songs immediately.
     */
    fun refreshAutoplayQueue(force: Boolean = false) {
        if (force) {
            lastAutoplaySeedId = null
            maybeAppendAutoplayTracks(forceAutoSkip = false, forceRefresh = true)
        } else if (_state.value.autoplayEnabled) {
            maybeAppendAutoplayTracks(forceAutoSkip = false, forceRefresh = false)
        }
    }

    private fun maybeAppendAutoplayTracks(
        forceAutoSkip: Boolean = false,
        forceRefresh: Boolean = false,
    ) {
        val currentState = _state.value
        if (!currentState.autoplayEnabled && !forceRefresh) return

        val connectedController = mediaController?.takeIf { it.isConnected }
        if (connectedController != null &&
            connectedController.mediaItemCount > 0 &&
            currentState.queue.size != connectedController.mediaItemCount
        ) {
            syncStateFromController(connectedController)
        }

        val liveState = _state.value
        val queue = liveState.queue
        if (queue.isEmpty()) return

        val safeCurrentIdx = liveState.currentIndex.coerceIn(0, queue.lastIndex)
        val remainingCount = (queue.lastIndex - safeCurrentIdx).coerceAtLeast(0)
        // Proactively keep at least 3 upcoming songs ready in Up Next
        if (!forceAutoSkip && !forceRefresh && remainingCount >= 3) return

        // Prefer the last online track in the queue as the radio seed; fall back to current/last track (including local)
        val seedTrack = queue.lastOrNull { !it.isLocal }
            ?: queue.getOrNull(safeCurrentIdx)
            ?: queue.lastOrNull()
            ?: return

        // If a fetch for this exact seed is already running, do NOT cancel and restart it;
        // just remember whether we should auto-advance when it finishes.
        if (autoplayJob?.isActive == true && activeAutoplaySeedId == seedTrack.id && !forceRefresh) {
            if (forceAutoSkip) {
                pendingAutoSkipAfterFetch = true
            }
            return
        }

        if (!forceAutoSkip && !forceRefresh && seedTrack.id == lastAutoplaySeedId) return

        val sessionToken = queueSessionToken
        val requestToken = ++autoplayRequestCounter
        activeAutoplaySeedId = seedTrack.id
        if (forceAutoSkip) {
            pendingAutoSkipAfterFetch = true
        }

        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            _state.update { it.copy(isLoadingAutoplay = true, autoplayStatusMessage = null) }
            try {
                val referenceTracks = buildList {
                    addAll(_state.value.queue)
                    addAll(recentSessionTracks)
                }.distinctBy { it.id }

                val collected = mutableListOf<Track>()

                // 1) Primary wave: Parallel Radio / Android Music / YouTube Mix / Watch-Next / NewPipe related
                if (!seedTrack.isLocal) {
                    val primaryRelated = withTimeoutOrNull(14_000L) {
                        runCatching {
                            youTubeMusicClient.getRelatedTracks(seedTrack.id)
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                    collected += safeFilterUnique(
                        candidates = primaryRelated,
                        existing = referenceTracks,
                    )
                }

                // 2) Second-hop wave: Keep Up Next varied if primary returned only a few tracks
                if (collected.size < 6 && collected.isNotEmpty()) {
                    val secondSeed = collected.firstOrNull { !it.isLocal }
                    if (secondSeed != null) {
                        val secondHop = withTimeoutOrNull(10_000L) {
                            runCatching {
                                youTubeMusicClient.getRelatedTracks(secondSeed.id)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                        collected += safeFilterUnique(
                            candidates = secondHop,
                            existing = referenceTracks + collected,
                        )
                    }
                }

                // 3) Artist similarity fallback (works across YouTube Music + regular YouTube Sinhala/indie uploads)
                if (collected.size < 5) {
                    val cleanArtist = seedTrack.artist
                        .replace(" - Topic", "", ignoreCase = true)
                        .replace("VEVO", "", ignoreCase = true)
                        .replace("Official", "", ignoreCase = true)
                        .trim()
                    val isUsefulArtist = cleanArtist.length >= 2 &&
                        !cleanArtist.equals("Unknown Artist", ignoreCase = true) &&
                        !cleanArtist.equals("Local Audio", ignoreCase = true) &&
                        !cleanArtist.equals("YouTube", ignoreCase = true)
                    if (isUsefulArtist) {
                        val artistCandidates = withTimeoutOrNull(9_000L) {
                            runCatching {
                                youTubeMusicClient.search("$cleanArtist songs", SearchFilter.ALL)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                        collected += safeFilterUnique(
                            candidates = artistCandidates,
                            existing = referenceTracks + collected,
                        )
                    }
                }

                // 4) Song-title keyword fallback (essential for local files & fan/indie channel uploads)
                if (collected.size < 4) {
                    val cleanTitle = seedTrack.title
                        .replace(TITLE_BRACKET_CLEANUP_REGEX, " ")
                        .substringBefore("|")
                        .replace(WHITESPACE_REGEX, " ")
                        .trim()
                    if (cleanTitle.length >= 3) {
                        val titleCandidates = withTimeoutOrNull(9_000L) {
                            runCatching {
                                youTubeMusicClient.search("$cleanTitle song", SearchFilter.ALL)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                        collected += safeFilterUnique(
                            candidates = titleCandidates,
                            existing = referenceTracks + collected,
                        )
                    }
                }

                // 5) Guaranteed popular fallback so Up Next never stays blank when online
                if (collected.size < 3) {
                    val trendingCandidates = withTimeoutOrNull(9_000L) {
                        runCatching {
                            youTubeMusicClient.search("trending hit music songs", SearchFilter.ALL)
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                    collected += safeFilterUnique(
                        candidates = trendingCandidates,
                        existing = referenceTracks + collected,
                    )
                }

                // 6) Offline / Library fallback: if device is offline or all remote endpoints failed,
                // keep music playing using saved Favorites & Play History from Room.
                if (collected.isEmpty()) {
                    val offlineCandidates = withContext(Dispatchers.IO) {
                        buildList {
                            runCatching { songDao.getFavoritesSnapshot().map { it.toDomain() } }
                                .getOrDefault(emptyList())
                                .let { addAll(it) }
                            runCatching { historyDao.getRecentHistorySnapshot(30).map { it.song.toDomain() } }
                                .getOrDefault(emptyList())
                                .let { addAll(it) }
                        }.distinctBy { it.id }
                    }
                    collected += safeFilterUnique(
                        candidates = offlineCandidates,
                        existing = referenceTracks,
                    )
                }

                // Abort if the user switched to a brand-new queue while network requests were in-flight
                if (sessionToken != queueSessionToken) return@launch

                // Final deduplication pass against the live queue
                val finalReference = buildList {
                    addAll(_state.value.queue)
                    addAll(recentSessionTracks)
                }.distinctBy { it.id }

                val strictFresh = safeFilterUnique(
                    candidates = collected,
                    existing = finalReference,
                ).take(10)

                val freshTracks = if (strictFresh.isNotEmpty()) {
                    strictFresh
                } else {
                    val existingIds = _state.value.queue.mapTo(HashSet()) { it.id }
                    collected.filter { it.id !in existingIds }.distinctBy { it.id }.take(8)
                }

                if (freshTracks.isNotEmpty()) {
                    val activeController = ensureConnected()
                    if (activeController == null) {
                        if (forceRefresh || forceAutoSkip) {
                            _state.update {
                                it.copy(
                                    autoplayStatusMessage = "Player service is reconnecting. Tap Load Similar Songs again.",
                                )
                            }
                        }
                        return@launch
                    }
                    if (sessionToken != queueSessionToken) return@launch

                    // Trim old played items behind currentIndex so long Autoplay sessions never overflow Binder IPC
                    val liveCurrentIdx = activeController.currentMediaItemIndex
                    if (liveCurrentIdx > MAX_PLAYED_HISTORY_IN_QUEUE) {
                        val trimCount = liveCurrentIdx - MAX_PLAYED_HISTORY_IN_QUEUE
                        runCatching { activeController.removeMediaItems(0, trimCount) }
                    }
                    val beforeCount = activeController.mediaItemCount
                    val mediaItemsToAdd = freshTracks.map { it.toMediaItem() }
                    runCatching { activeController.addMediaItems(mediaItemsToAdd) }
                    syncStateFromController(activeController)

                    // Belt-and-suspenders fallback if batch add did not grow the timeline
                    if (activeController.mediaItemCount <= beforeCount) {
                        mediaItemsToAdd.forEach { item ->
                            runCatching { activeController.addMediaItem(item) }
                        }
                        syncStateFromController(activeController)
                    }

                    val didAppend = activeController.mediaItemCount > beforeCount
                    if (didAppend) {
                        // Mark seed as populated ONLY after items were verified in the MediaController queue
                        lastAutoplaySeedId = seedTrack.id
                        val shouldAdvance = forceAutoSkip ||
                            pendingAutoSkipAfterFetch ||
                            activeController.playbackState == Player.STATE_ENDED
                        if (shouldAdvance && beforeCount < activeController.mediaItemCount) {
                            pendingAutoSkipAfterFetch = false
                            activeController.seekToDefaultPosition(beforeCount)
                            activeController.prepare()
                            activeController.play()
                        }
                        _state.update { it.copy(autoplayStatusMessage = null) }
                    } else if (forceRefresh || forceAutoSkip) {
                        _state.update {
                            it.copy(
                                autoplayStatusMessage = "Couldn't add similar songs to the queue right now. Please tap Load Similar Songs again.",
                            )
                        }
                    }
                } else if (forceRefresh || forceAutoSkip) {
                    _state.update {
                        it.copy(
                            autoplayStatusMessage = "Couldn't load similar songs right now. Check your internet connection and tap Load Similar Songs.",
                        )
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (requestToken == autoplayRequestCounter && (forceRefresh || forceAutoSkip)) {
                    _state.update {
                        it.copy(
                            autoplayStatusMessage = "Couldn't load similar songs right now. Please try again.",
                        )
                    }
                }
            } finally {
                if (requestToken == autoplayRequestCounter) {
                    activeAutoplaySeedId = null
                    pendingAutoSkipAfterFetch = false
                    _state.update { it.copy(isLoadingAutoplay = false) }
                }
            }
        }
    }

    private fun safeFilterUnique(
        candidates: List<Track>,
        existing: Collection<Track>,
    ): List<Track> {
        if (candidates.isEmpty()) return emptyList()
        return runCatching {
            SongDeduplicator.filterUniqueCandidates(candidates = candidates, existing = existing)
        }.getOrElse {
            val existingIds = existing.mapTo(HashSet()) { it.id }
            candidates.filter { it.id !in existingIds }.distinctBy { it.id }
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private suspend fun ensureConnected(): MediaController? = connectionMutex.withLock {
        val existing = mediaController
        if (existing != null && existing.isConnected) {
            return@withLock existing
        }
        if (existing != null) {
            runCatching { existing.removeListener(playerListener) }
            runCatching { existing.release() }
            mediaController = null
        }
        return@withLock runCatching {
            val token = SessionToken(
                context,
                ComponentName(context, JHMusicPlaybackService::class.java),
            )
            val controller = MediaController.Builder(context, token).buildAsync().await()
            mediaController = controller
            controller.addListener(playerListener)
            controller
        }.getOrNull()
    }

    private fun recordPlayHistory(track: Track) {
        if (lastRecordedHistoryId == track.id) return
        lastRecordedHistoryId = track.id
        recentSessionTracks.removeAll { it.id == track.id }
        recentSessionTracks.addLast(track)
        while (recentSessionTracks.size > MAX_SESSION_DEDUP_HISTORY) {
            recentSessionTracks.removeFirst()
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val existing = songDao.getSongById(track.id)
                if (existing == null) {
                    songDao.insertIgnore(SongEntity.fromDomain(track))
                }
                historyDao.replaceSongHistory(track.id)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun Track.toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_ALBUM, album)
            putLong(EXTRA_DURATION_MS, durationMs)
            putBoolean(EXTRA_IS_LOCAL, isLocal)
            putString(EXTRA_LOCAL_URI, localUri)
            putString(EXTRA_THUMBNAIL, thumbnailUrl)
        }
        val normalizedArtwork = com.example.util.ArtworkUrlNormalizer.normalize(thumbnailUrl, maxDimension = 384)
        val artworkUri = normalizedArtwork?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album.ifBlank { null })
            .setArtworkUri(artworkUri)
            .setExtras(extras)
            .build()

        val requestMetadata = MediaItem.RequestMetadata.Builder()
            .setMediaUri(Uri.parse(playbackUri))
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playbackUri)
            .setCustomCacheKey(if (isLocal) null else id)
            .setRequestMetadata(requestMetadata)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrackOrNull(): Track? {
        val id = mediaId.ifBlank { return null }
        val meta = mediaMetadata
        val extras = meta.extras
        return Track(
            id = id,
            title = meta.title?.toString().orEmpty().ifBlank { "Unknown Track" },
            artist = meta.artist?.toString().orEmpty().ifBlank { "Unknown Artist" },
            album = extras?.getString(EXTRA_ALBUM) ?: meta.albumTitle?.toString().orEmpty(),
            durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            thumbnailUrl = extras?.getString(EXTRA_THUMBNAIL) ?: meta.artworkUri?.toString(),
            isLocal = extras?.getBoolean(EXTRA_IS_LOCAL, false) ?: false,
            localUri = extras?.getString(EXTRA_LOCAL_URI),
        )
    }

    companion object {
        private const val EXTRA_ALBUM = "jhmusic_album"
        private const val EXTRA_DURATION_MS = "jhmusic_duration_ms"
        private const val EXTRA_IS_LOCAL = "jhmusic_is_local"
        private const val EXTRA_LOCAL_URI = "jhmusic_local_uri"
        private const val EXTRA_THUMBNAIL = "jhmusic_thumbnail"
        private const val MAX_SESSION_DEDUP_HISTORY = 60
        private const val MAX_ACTIVE_QUEUE_SIZE = 50
        private const val MAX_PLAYED_HISTORY_IN_QUEUE = 15
        private val TITLE_BRACKET_CLEANUP_REGEX = Regex("""\([^)]*\)|\[[^\]]*\]""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
    }
}
