package com.example.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.data.remote.NewPipeStreamExtractor
import com.example.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class EarbudDeckState(
    val side: EarbudChannelSide,
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1.0f,
    val isLooping: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class ConnectedAudioGear(
    val isStereoHeadsetConnected: Boolean = false,
    val deviceName: String? = null,
    val isBluetooth: Boolean = false,
)

@Immutable
data class DualEarbudUiState(
    val leftDeck: EarbudDeckState = EarbudDeckState(side = EarbudChannelSide.LEFT),
    val rightDeck: EarbudDeckState = EarbudDeckState(side = EarbudChannelSide.RIGHT),
    val audioGear: ConnectedAudioGear = ConnectedAudioGear(),
) {
    val isAnyPlaying: Boolean
        get() = leftDeck.isPlaying || rightDeck.isPlaying

    val hasAnyTrack: Boolean
        get() = leftDeck.track != null || rightDeck.track != null
}

/**
 * Dual-Deck Split Earbud / Neckband Audio Engine.
 *
 * Runs two independent Media3 ExoPlayer decks simultaneously — one panned 100% to the
 * Left channel and one panned 100% to the Right channel — so two different songs play
 * simultaneously through Left & Right Bluetooth earbuds, Bluetooth neckbands, or wired earphones.
 *
 * Key design choices:
 * - Both players disable automatic ExoPlayer audio focus stealing (`handleAudioFocus = false`)
 *   so starting the Right song never pauses the Left song (and vice versa).
 * - Automatically pauses the main single-track [PlaybackController] whenever a dual deck plays.
 * - Live [AudioDeviceCallback] detects Bluetooth earbuds/neckbands & wired headsets with zero permissions.
 * - Instant zero-rebuffer Left ⇄ Right channel swap.
 */
@OptIn(UnstableApi::class)
@Singleton
class DualEarbudPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheDataSourceFactory: CacheDataSource.Factory,
    private val streamExtractor: NewPipeStreamExtractor,
    private val playbackController: PlaybackController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow(DualEarbudUiState())
    val state: StateFlow<DualEarbudUiState> = _state.asStateFlow()

    private class DeckSlot(
        var player: ExoPlayer? = null,
        val panner: StereoChannelPannerAudioProcessor,
        var currentSide: EarbudChannelSide,
        var track: Track? = null,
        var volume: Float = 1.0f,
        var isLooping: Boolean = false,
        var errorMessage: String? = null,
    )

    private var leftSlot = DeckSlot(
        panner = StereoChannelPannerAudioProcessor(EarbudChannelSide.LEFT),
        currentSide = EarbudChannelSide.LEFT,
    )
    private var rightSlot = DeckSlot(
        panner = StereoChannelPannerAudioProcessor(EarbudChannelSide.RIGHT),
        currentSide = EarbudChannelSide.RIGHT,
    )

    private var progressTickerJob: Job? = null

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshConnectedAudioGear()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshConnectedAudioGear()
        }
    }

    init {
        refreshConnectedAudioGear()
        runCatching {
            audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
        }
    }

    fun refreshConnectedAudioGear() {
        val outputs = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())

        val btDevice = outputs.firstOrNull { info ->
            info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    info.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        val wiredDevice = outputs.firstOrNull { info ->
            info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                info.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

        val gear = when {
            btDevice != null -> ConnectedAudioGear(
                isStereoHeadsetConnected = true,
                deviceName = btDevice.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Bluetooth Earbuds / Neckband",
                isBluetooth = true,
            )
            wiredDevice != null -> ConnectedAudioGear(
                isStereoHeadsetConnected = true,
                deviceName = wiredDevice.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Wired Earphones",
                isBluetooth = false,
            )
            else -> ConnectedAudioGear(
                isStereoHeadsetConnected = false,
                deviceName = null,
                isBluetooth = false,
            )
        }

        _state.update { it.copy(audioGear = gear) }
    }

    fun loadTrack(
        side: EarbudChannelSide,
        track: Track,
        autoPlay: Boolean = true,
    ) {
        scope.launch {
            val slot = slotFor(side)
            slot.track = track
            slot.errorMessage = null

            if (!track.isLocal) {
                streamExtractor.clearFailedSources(track.id)
            }

            if (autoPlay) {
                playbackController.pausePlayback()
            }

            val player = ensurePlayer(slot)
            player.volume = slot.volume
            player.repeatMode = if (slot.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.setMediaItem(track.toDualMediaItem())
            player.prepare()
            if (autoPlay) {
                player.play()
            }
            ensureProgressTickerRunning()
            publishState()
        }
    }

    fun togglePlayPause(side: EarbudChannelSide) {
        scope.launch {
            val slot = slotFor(side)
            val player = slot.player ?: return@launch
            if (slot.track == null) return@launch
            if (player.isPlaying) {
                player.pause()
            } else {
                playbackController.pausePlayback()
                if (slot.errorMessage != null) {
                    slot.track?.takeIf { !it.isLocal }?.let { streamExtractor.invalidateCache(it.id) }
                    slot.errorMessage = null
                }
                if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                    }
                    player.prepare()
                }
                player.play()
                ensureProgressTickerRunning()
            }
            publishState()
        }
    }

    fun togglePlayPauseBoth() {
        scope.launch {
            val anyPlaying = _state.value.isAnyPlaying
            if (anyPlaying) {
                leftSlot.player?.pause()
                rightSlot.player?.pause()
            } else {
                playbackController.pausePlayback()
                listOf(leftSlot, rightSlot).forEach { slot ->
                    val player = slot.player
                    if (player != null && slot.track != null) {
                        if (player.playbackState == Player.STATE_ENDED) {
                            player.seekTo(0L)
                        }
                        if (player.playbackState == Player.STATE_IDLE) {
                            player.prepare()
                        }
                        player.play()
                    }
                }
                ensureProgressTickerRunning()
            }
            publishState()
        }
    }

    fun pauseAll() {
        scope.launch {
            leftSlot.player?.pause()
            rightSlot.player?.pause()
            publishState()
        }
    }

    fun seekTo(side: EarbudChannelSide, positionMs: Long) {
        scope.launch {
            val slot = slotFor(side)
            val clamped = positionMs.coerceAtLeast(0L)
            slot.player?.seekTo(clamped)
            publishState()
        }
    }

    fun setVolume(side: EarbudChannelSide, volume: Float) {
        scope.launch {
            val clamped = volume.coerceIn(0f, 1f)
            val slot = slotFor(side)
            slot.volume = clamped
            slot.player?.volume = clamped
            publishState()
        }
    }

    fun toggleLoop(side: EarbudChannelSide) {
        scope.launch {
            val slot = slotFor(side)
            slot.isLooping = !slot.isLooping
            slot.player?.repeatMode =
                if (slot.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            publishState()
        }
    }

    fun clearDeck(side: EarbudChannelSide) {
        scope.launch {
            val slot = slotFor(side)
            slot.player?.stop()
            slot.player?.clearMediaItems()
            slot.track = null
            slot.errorMessage = null
            publishState()
        }
    }

    /**
     * Instantly swaps the Left and Right earbuds with ZERO re-buffering by flipping
     * the live PCM channel router on both decks simultaneously!
     */
    fun swapLeftAndRight() {
        scope.launch {
            val oldLeft = leftSlot
            val oldRight = rightSlot
            leftSlot = oldRight
            rightSlot = oldLeft

            leftSlot.currentSide = EarbudChannelSide.LEFT
            leftSlot.panner.side = EarbudChannelSide.LEFT

            rightSlot.currentSide = EarbudChannelSide.RIGHT
            rightSlot.panner.side = EarbudChannelSide.RIGHT

            publishState()
        }
    }

    fun stopAndRelease() {
        scope.launch {
            progressTickerJob?.cancel()
            progressTickerJob = null
            leftSlot.player?.release()
            leftSlot.player = null
            leftSlot.track = null
            leftSlot.errorMessage = null

            rightSlot.player?.release()
            rightSlot.player = null
            rightSlot.track = null
            rightSlot.errorMessage = null

            publishState()
        }
    }

    private fun slotFor(side: EarbudChannelSide): DeckSlot =
        if (side == EarbudChannelSide.LEFT) leftSlot else rightSlot

    private fun ensurePlayer(slot: DeckSlot): ExoPlayer {
        slot.player?.let { return it }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(cacheDataSourceFactory)

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(slot.panner))
                    .build()
            }
        }

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            // Crucial: handleAudioFocus = false so Left and Right players play simultaneously!
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    publishState()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        slot.errorMessage = null
                    }
                    publishState()
                }

                override fun onPlayerError(error: PlaybackException) {
                    slot.errorMessage = error.cause?.message
                        ?: error.message
                        ?: "Could not play track. Tap Play to retry."
                    publishState()
                }
            },
        )

        slot.player = player
        return player
    }

    private fun ensureProgressTickerRunning() {
        if (progressTickerJob?.isActive == true) return
        progressTickerJob = scope.launch {
            while (isActive) {
                val leftActive = leftSlot.player?.let {
                    it.isPlaying || it.playbackState == Player.STATE_BUFFERING
                } == true
                val rightActive = rightSlot.player?.let {
                    it.isPlaying || it.playbackState == Player.STATE_BUFFERING
                } == true
                if (leftActive || rightActive) {
                    publishState()
                }
                delay(350L)
            }
        }
    }

    private fun publishState() {
        _state.update { prev ->
            prev.copy(
                leftDeck = buildDeckState(leftSlot),
                rightDeck = buildDeckState(rightSlot),
            )
        }
    }

    private fun buildDeckState(slot: DeckSlot): EarbudDeckState {
        val p = slot.player
        val duration = p?.duration?.takeIf { it > 0L } ?: slot.track?.durationMs ?: 0L
        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: 0L
        return EarbudDeckState(
            side = slot.currentSide,
            track = slot.track,
            isPlaying = p?.isPlaying == true,
            isBuffering = p?.playbackState == Player.STATE_BUFFERING,
            positionMs = pos.coerceAtMost(duration.takeIf { it > 0L } ?: Long.MAX_VALUE),
            durationMs = duration,
            volume = slot.volume,
            isLooping = slot.isLooping,
            errorMessage = slot.errorMessage,
        )
    }

    private fun Track.toDualMediaItem(): MediaItem {
        val normalizedArtwork = com.example.util.ArtworkUrlNormalizer.normalize(thumbnailUrl, maxDimension = 512)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album.ifBlank { null })
            .setArtworkUri(normalizedArtwork?.let { Uri.parse(it) })
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playbackUri)
            .setCustomCacheKey(if (isLocal) null else id)
            .setMediaMetadata(metadata)
            .build()
    }
}
