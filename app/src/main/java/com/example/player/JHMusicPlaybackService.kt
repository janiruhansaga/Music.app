package com.example.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.chat.ChatNotificationMonitor
import com.example.domain.model.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import javax.inject.Inject

/**
 * Background Media3 [MediaSessionService] providing:
 * - Uninterrupted background & lock-screen playback
 * - System media notification controls with bounded-size artwork & seekbar
 * - Bluetooth, headset button, and Android Auto / Wear media command handling
 * - Hardware Equalizer & BassBoost attached to ExoPlayer's active audioSessionId
 */
@AndroidEntryPoint
class JHMusicPlaybackService : MediaSessionService() {

    @Inject
    lateinit var cacheDataSourceFactory: CacheDataSource.Factory

    @Inject
    lateinit var audioEffectsController: AudioEffectsController

    @Inject
    lateinit var audioBeatAnalyzer: AudioBeatAnalyzer

    @Inject
    lateinit var spatialReverbAudioProcessor: SpatialReverbAudioProcessor

    @Inject
    lateinit var chatNotificationMonitor: ChatNotificationMonitor

    private var mediaSession: MediaSession? = null
    private var bitmapExecutor: ListeningExecutorService? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        runCatching { chatNotificationMonitor.ensureStarted() }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(cacheDataSourceFactory)

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(
                        arrayOf(
                            spatialReverbAudioProcessor.createAudioProcessor(),
                            audioBeatAnalyzer.createAudioProcessor(),
                        ),
                    )
                    .build()
            }
        }

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { audioEffectsController.attachToAudioSession(player.audioSessionId) }
        }
        player.addListener(
            object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                        runCatching { audioEffectsController.attachToAudioSession(audioSessionId) }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying) {
                        audioBeatAnalyzer.resetToSilence()
                    }
                }
            },
        )

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
        bitmapExecutor = executor
        val safeBitmapLoader = SafeMediaBitmapLoader(applicationContext, executor)

        val sessionCallback = object : MediaSession.Callback {
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val extras = item.mediaMetadata.extras
                        val isLocal = extras?.getBoolean("jhmusic_is_local", false) ?: false
                        val localUri = extras?.getString("jhmusic_local_uri")
                        val uri = item.requestMetadata.mediaUri
                            ?: when {
                                isLocal && !localUri.isNullOrBlank() -> Uri.parse(localUri)
                                item.mediaId.isNotBlank() -> Uri.parse("${Track.YT_SCHEME_PREFIX}${item.mediaId}")
                                else -> null
                            }
                        if (uri != null) {
                            item.buildUpon()
                                .setUri(uri)
                                .setCustomCacheKey(if (isLocal) null else item.mediaId.ifBlank { null })
                                .build()
                        } else {
                            item
                        }
                    }
                }.toMutableList()
                return Futures.immediateFuture(resolved)
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .setSessionActivity(sessionActivityPendingIntent)
            .setBitmapLoader(safeBitmapLoader)
            .build()
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        // Guard against ForegroundServiceStartNotAllowedException / RemoteServiceException on Android 12–16
        runCatching {
            super.onUpdateNotification(session, startInForegroundRequired)
        }.onFailure {
            if (startInForegroundRequired) {
                runCatching { super.onUpdateNotification(session, false) }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        runCatching { audioBeatAnalyzer.resetToSilence() }
        runCatching { audioEffectsController.release() }
        mediaSession?.run {
            runCatching { player.release() }
            runCatching { release() }
            mediaSession = null
        }
        runCatching { bitmapExecutor?.shutdownNow() }
        bitmapExecutor = null
        super.onDestroy()
    }

    /**
     * Bounded Media3 [BitmapLoader] that caps lock-screen/notification artwork to 320x320
     * (~400 KB) using Coil so oversized YouTube thumbnails can never trigger Binder
     * `TransactionTooLargeException`, `RemoteServiceException`, or `OutOfMemoryError`.
     */
    @OptIn(UnstableApi::class)
    private class SafeMediaBitmapLoader(
        private val appContext: Context,
        private val executor: ListeningExecutorService,
    ) : BitmapLoader {

        override fun supportsMimeType(mimeType: String): Boolean {
            return mimeType.startsWith("image/", ignoreCase = true)
        }

        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
            return executor.submit<Bitmap> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > MAX_NOTIFICATION_ART_PX ||
                    bounds.outHeight / sampleSize > MAX_NOTIFICATION_ART_PX
                ) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeByteArray(data, 0, data.size, opts)
                    ?: throw IllegalArgumentException("Could not decode media notification artwork")
            }
        }

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
            return executor.submit<Bitmap> {
                val request = ImageRequest.Builder(appContext)
                    .data(uri)
                    .size(MAX_NOTIFICATION_ART_PX)
                    .allowHardware(false)
                    .allowRgb565(true)
                    .build()
                val result = runBlocking { appContext.imageLoader.execute(request) } as? SuccessResult
                    ?: throw IllegalStateException("Artwork load failed for $uri")
                val bmp = result.drawable.toBitmap(config = Bitmap.Config.RGB_565)
                if (bmp.width > MAX_NOTIFICATION_ART_PX || bmp.height > MAX_NOTIFICATION_ART_PX) {
                    val scale = MAX_NOTIFICATION_ART_PX.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
                    val dstW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val dstH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
                } else {
                    bmp
                }
            }
        }

        companion object {
            private const val MAX_NOTIFICATION_ART_PX = 320
        }
    }
}
