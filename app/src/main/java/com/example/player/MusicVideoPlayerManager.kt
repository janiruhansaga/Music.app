package com.example.player

import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.data.remote.NewPipeStreamExtractor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Immutable
data class MusicVideoUiState(
    val isVideoModeEnabled: Boolean = false,
    val activeVideoId: String? = null,
    val isLoading: Boolean = false,
    val isReady: Boolean = false,
    val isBuffering: Boolean = false,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val qualityLabel: String? = null,
    val errorMessage: String? = null,
    val isSearchingOfficialMv: Boolean = false,
) {
    val aspectRatio: Float
        get() = if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.6f, 2.4f)
        } else {
            16f / 9f
        }
}

/**
 * Muted Companion Music Video ExoPlayer tightly synchronized with the main
 * [JHMusicPlaybackService] audio player — replicating YouTube Music's seamless
 * **Song | Video** experience:
 *
 * - Toggling between **Song** and **Video** never interrupts audio playback.
 * - Preserves 100% of audio DSP (Equalizer, Bass Boost, Slowed+Reverb, 8D Spatial Audio,
 *   playback speed, synced lyrics, and background audio).
 * - Automatically pauses video decoding when the player is collapsed or app is backgrounded
 *   to save battery and mobile data.
 * - Keeps lip-sync locked via playback speed matching + automatic drift correction.
 */
@OptIn(UnstableApi::class)
@Singleton
class MusicVideoPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val streamExtractor: NewPipeStreamExtractor,
) {
    private val _state = MutableStateFlow(MusicVideoUiState())
    val state: StateFlow<MusicVideoUiState> = _state.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var attachedTextureView: TextureView? = null
    private var loadedVideoId: String? = null
    private var pendingSeekPositionMs: Long = 0L
    private var lastDriftCorrectionElapsedMs: Long = 0L
    private var lastSpeedApplied: Float = 1.0f

    fun setVideoModeEnabled(enabled: Boolean) {
        _state.update {
            it.copy(
                isVideoModeEnabled = enabled,
                errorMessage = if (enabled) it.errorMessage else null,
            )
        }
        if (!enabled) {
            pauseVideoOnly()
        }
    }

    fun setSearchingOfficialMv(searching: Boolean) {
        _state.update { it.copy(isSearchingOfficialMv = searching) }
    }

    fun attachTextureView(textureView: TextureView?) {
        if (attachedTextureView === textureView) return
        attachedTextureView?.let { prev ->
            runCatching { exoPlayer?.clearVideoTextureView(prev) }
        }
        attachedTextureView = textureView
        if (textureView != null) {
            ensurePlayer().setVideoTextureView(textureView)
        }
    }

    fun detachTextureView(textureView: TextureView) {
        if (attachedTextureView === textureView) {
            runCatching { exoPlayer?.clearVideoTextureView(textureView) }
            attachedTextureView = null
        }
    }

    /**
     * Synchronizes video stream, play/pause state, speed, and timeline position with
     * the main audio player whenever the player UI is visible and Video mode is active.
     */
    fun syncWithAudioPlayback(
        videoId: String?,
        isLocalTrack: Boolean,
        audioPositionMs: Long,
        audioIsPlaying: Boolean,
        audioPlaybackSpeed: Float,
        isSurfaceVisible: Boolean,
    ) {
        val videoMode = _state.value.isVideoModeEnabled
        if (!videoMode || !isSurfaceVisible || videoId.isNullOrBlank() || isLocalTrack) {
            pauseVideoOnly()
            return
        }

        val player = ensurePlayer()

        // 1) Load new video stream if track changed
        if (loadedVideoId != videoId) {
            loadedVideoId = videoId
            pendingSeekPositionMs = audioPositionMs.coerceAtLeast(0L)
            lastDriftCorrectionElapsedMs = 0L
            _state.update {
                it.copy(
                    activeVideoId = videoId,
                    isLoading = true,
                    isReady = false,
                    isBuffering = true,
                    qualityLabel = null,
                    errorMessage = null,
                )
            }
            val mediaItem = MediaItem.Builder()
                .setMediaId("video_$videoId")
                .setUri("jhmusic://ytvideo/$videoId")
                .build()
            player.setMediaItem(mediaItem, pendingSeekPositionMs)
            player.prepare()
        }

        // 2) Match audio playback speed (including Slowed+Reverb / custom speed!)
        val safeSpeed = audioPlaybackSpeed.coerceIn(0.5f, 2.0f)
        if (abs(safeSpeed - lastSpeedApplied) > 0.01f) {
            lastSpeedApplied = safeSpeed
            player.setPlaybackParameters(PlaybackParameters(safeSpeed, 1.0f))
        }

        // 3) Sync play/pause state
        if (audioIsPlaying) {
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            if (!player.playWhenReady) {
                // Snap close to audio position right before resuming
                val targetPos = audioPositionMs.coerceAtLeast(0L)
                if (abs(player.currentPosition - targetPos) > 400L) {
                    player.seekTo(targetPos)
                }
                player.play()
            }
        } else {
            if (player.playWhenReady || player.isPlaying) {
                player.pause()
            }
        }

        // 4) Gentle drift correction while playing so video stays lip-synced with audio
        if (audioIsPlaying && player.playbackState == Player.STATE_READY) {
            val driftMs = abs(player.currentPosition - audioPositionMs)
            val nowMs = System.currentTimeMillis()
            if (driftMs > 480L && (nowMs - lastDriftCorrectionElapsedMs) > 1_600L) {
                lastDriftCorrectionElapsedMs = nowMs
                player.seekTo(audioPositionMs.coerceAtLeast(0L))
            }
        }
    }

    fun onAudioSeeked(newPositionMs: Long) {
        val player = exoPlayer ?: return
        if (!_state.value.isVideoModeEnabled || loadedVideoId == null) return
        val clamped = newPositionMs.coerceAtLeast(0L)
        pendingSeekPositionMs = clamped
        lastDriftCorrectionElapsedMs = System.currentTimeMillis()
        player.seekTo(clamped)
    }

    fun retryCurrentVideo(audioPositionMs: Long, audioIsPlaying: Boolean) {
        val videoId = loadedVideoId ?: _state.value.activeVideoId ?: return
        streamExtractor.invalidateVideoCache(videoId)
        loadedVideoId = null
        _state.update { it.copy(errorMessage = null, isLoading = true, isBuffering = true) }
        syncWithAudioPlayback(
            videoId = videoId,
            isLocalTrack = false,
            audioPositionMs = audioPositionMs,
            audioIsPlaying = audioIsPlaying,
            audioPlaybackSpeed = lastSpeedApplied,
            isSurfaceVisible = true,
        )
    }

    fun pauseVideoOnly() {
        exoPlayer?.let { p ->
            if (p.playWhenReady || p.isPlaying) {
                p.pause()
            }
        }
    }

    fun release() {
        attachedTextureView?.let { tv ->
            runCatching { exoPlayer?.clearVideoTextureView(tv) }
        }
        attachedTextureView = null
        exoPlayer?.release()
        exoPlayer = null
        loadedVideoId = null
        _state.update {
            it.copy(
                activeVideoId = null,
                isLoading = false,
                isReady = false,
                isBuffering = false,
            )
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val videoDataSourceFactory = JHMusicDataSourceFactory.createVideoDataSourceFactory(
            context = context,
            okHttpClient = okHttpClient,
            streamExtractor = streamExtractor,
        )

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(videoDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            // Muted & handleAudioFocus = false: audio is strictly owned by JHMusicPlaybackService!
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            .build()

        player.volume = 0f

        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> {
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    isReady = true,
                                    isBuffering = false,
                                    errorMessage = null,
                                )
                            }
                        }
                        Player.STATE_BUFFERING -> {
                            _state.update {
                                it.copy(
                                    isBuffering = true,
                                    isLoading = !it.isReady,
                                )
                            }
                        }
                        Player.STATE_ENDED -> {
                            _state.update { it.copy(isBuffering = false) }
                        }
                        else -> Unit
                    }
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val label = when {
                            videoSize.height >= 1080 -> "1080p HD"
                            videoSize.height >= 720 -> "720p HD"
                            videoSize.height >= 480 -> "480p"
                            else -> "${videoSize.height}p"
                        }
                        _state.update {
                            it.copy(
                                videoWidth = videoSize.width,
                                videoHeight = videoSize.height,
                                qualityLabel = label,
                            )
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isReady = false,
                            isBuffering = false,
                            errorMessage = "Music video unavailable for this track. Tap Official MV or Retry.",
                        )
                    }
                }
            },
        )

        attachedTextureView?.let { player.setVideoTextureView(it) }
        exoPlayer = player
        return player
    }
}
