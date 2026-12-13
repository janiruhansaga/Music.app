package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.R
import com.example.domain.model.Track
import com.example.security.SecureStorageFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates Home Screen Music Widget snapshots and updates across active playback
 * and live synced lyrics line transitions without interrupting the widget's winter snow animation.
 */
@Singleton
class JHMusicWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val prefs by lazy {
        SecureStorageFactory.createEncryptedPrefs(context, PREFS_NAME)
    }

    @Volatile
    private var cachedArtworkUrl: String? = null

    @Volatile
    private var cachedArtworkBitmap: Bitmap? = null

    @Volatile
    private var cachedAmbientBitmap: Bitmap? = null

    @Volatile
    private var lastTitle: String? = null

    @Volatile
    private var lastArtist: String? = null

    @Volatile
    private var lastIsPlaying: Boolean? = null

    @Volatile
    private var lastLyricLine: String? = null

    @Volatile
    private var hasPushedFullUpdate: Boolean = false

    fun updatePlayback(
        track: Track?,
        isPlaying: Boolean,
    ) {
        val title = track?.title?.ifBlank { null }
            ?: context.getString(R.string.widget_default_title)
        val artist = track?.artist?.ifBlank { null }
            ?: context.getString(R.string.widget_default_artist)
        val thumbUrl = track?.thumbnailUrl

        val trackChanged = title != lastTitle || artist != lastArtist || thumbUrl != cachedArtworkUrl
        if (!trackChanged && isPlaying == lastIsPlaying) return

        lastTitle = title
        lastArtist = artist
        lastIsPlaying = isPlaying

        if (trackChanged) {
            lastLyricLine = null
        }

        scope.launch {
            runCatching {
                prefs.edit()
                    .putString(KEY_TITLE, title)
                    .putString(KEY_ARTIST, artist)
                    .putString(KEY_THUMB, thumbUrl)
                    .putBoolean(KEY_IS_PLAYING, isPlaying)
                    .apply {
                        if (trackChanged) remove(KEY_LYRIC)
                    }
                    .apply()

                pushUpdateInternal(loadArtworkIfNeeded = trackChanged, thumbUrl = thumbUrl)
            }
        }
    }

    fun updateActiveLyric(lyricLine: String?) {
        val normalized = lyricLine?.trim()?.takeIf { it.isNotBlank() }
        if (normalized == lastLyricLine) return
        lastLyricLine = normalized
        scope.launch {
            runCatching {
                prefs.edit().putString(KEY_LYRIC, normalized).apply()
                if (hasPushedFullUpdate) {
                    pushLyricOnlyPartialUpdate(normalized)
                } else {
                    pushUpdateInternal(loadArtworkIfNeeded = false, thumbUrl = cachedArtworkUrl)
                }
            }
        }
    }

    fun refreshAllWidgets() {
        scope.launch {
            runCatching {
                val thumb = prefs.getString(KEY_THUMB, null)
                pushUpdateInternal(
                    loadArtworkIfNeeded = thumb != null && cachedArtworkBitmap?.isRecycled != false,
                    thumbUrl = thumb,
                )
            }
        }
    }

    private fun pushLyricOnlyPartialUpdate(lyricLine: String?) {
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(context) }.getOrNull() ?: return
        val component = ComponentName(context, JHMusicWidgetProvider::class.java)
        val widgetIds = runCatching { appWidgetManager.getAppWidgetIds(component) }.getOrNull() ?: return
        if (widgetIds.isEmpty()) return

        val displayLyric = lyricLine?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.widget_default_lyric)

        val partial = RemoteViews(context.packageName, R.layout.widget_jh_music).apply {
            setTextViewText(R.id.widget_lyric_line, displayLyric)
        }
        // Partial update keeps the ViewFlipper snowfall animation running seamlessly with zero stutter
        appWidgetManager.partiallyUpdateAppWidget(widgetIds, partial)
    }

    private suspend fun pushUpdateInternal(loadArtworkIfNeeded: Boolean, thumbUrl: String?) {
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(context) }.getOrNull() ?: return
        val component = ComponentName(context, JHMusicWidgetProvider::class.java)
        val widgetIds = runCatching { appWidgetManager.getAppWidgetIds(component) }.getOrNull() ?: return
        if (widgetIds.isEmpty()) return

        // Immediate update with current cached bitmap/text so Play/Pause & lyrics feel instant
        applyRemoteViews(appWidgetManager, widgetIds)

        if (loadArtworkIfNeeded && !thumbUrl.isNullOrBlank()) {
            val loaded = loadArtworkAndAmbient(thumbUrl)
            cachedArtworkUrl = thumbUrl
            cachedArtworkBitmap = loaded?.first
            cachedAmbientBitmap = loaded?.second
            val latestIds = runCatching { appWidgetManager.getAppWidgetIds(component) }.getOrNull() ?: return
            if (latestIds.isNotEmpty()) {
                applyRemoteViews(appWidgetManager, latestIds)
            }
        } else if (thumbUrl.isNullOrBlank()) {
            cachedArtworkUrl = null
            cachedArtworkBitmap = null
            cachedAmbientBitmap = null
        }
    }

    private fun applyRemoteViews(
        appWidgetManager: AppWidgetManager,
        widgetIds: IntArray,
    ) {
        val title = prefs.getString(KEY_TITLE, null) ?: context.getString(R.string.widget_default_title)
        val artist = prefs.getString(KEY_ARTIST, null) ?: context.getString(R.string.widget_default_artist)
        val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        val lyric = prefs.getString(KEY_LYRIC, null)
            ?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.widget_default_lyric)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            context,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val views = RemoteViews(context.packageName, R.layout.widget_jh_music).apply {
            setTextViewText(
                R.id.widget_status_badge,
                context.getString(
                    if (isPlaying) R.string.widget_status_playing else R.string.widget_status_idle,
                ),
            )
            setTextViewText(R.id.widget_title, title)
            setTextViewText(R.id.widget_artist, artist)
            setTextViewText(R.id.widget_lyric_line, lyric)
            setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )

            val art = cachedArtworkBitmap?.takeUnless { it.isRecycled }
            if (art != null) {
                setImageViewBitmap(R.id.widget_artwork, art)
            } else {
                setImageViewResource(R.id.widget_artwork, R.mipmap.ic_launcher)
            }

            val ambient = cachedAmbientBitmap?.takeUnless { it.isRecycled }
            if (ambient != null) {
                setImageViewBitmap(R.id.widget_ambient_backdrop, ambient)
            } else {
                setImageViewResource(R.id.widget_ambient_backdrop, android.R.color.transparent)
            }

            setOnClickPendingIntent(R.id.widget_root, openAppPending)
            setOnClickPendingIntent(
                R.id.widget_btn_prev,
                buildActionPendingIntent(JHMusicWidgetProvider.ACTION_PREV, 101),
            )
            setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                buildActionPendingIntent(JHMusicWidgetProvider.ACTION_PLAY_PAUSE, 102),
            )
            setOnClickPendingIntent(
                R.id.widget_btn_next,
                buildActionPendingIntent(JHMusicWidgetProvider.ACTION_NEXT, 103),
            )
        }

        appWidgetManager.updateAppWidget(widgetIds, views)
        hasPushedFullUpdate = true
    }

    private fun buildActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, JHMusicWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private suspend fun loadArtworkAndAmbient(url: String): Pair<Bitmap, Bitmap>? = runCatching {
        val loader = context.imageLoader
        val normalizedUrl = com.example.util.ArtworkUrlNormalizer.normalize(url, maxDimension = 384) ?: url
        val request = ImageRequest.Builder(context)
            .data(normalizedUrl)
            .transformations(com.example.util.SmartArtworkTrimTransformation)
            .size(384)
            .allowHardware(false)
            .build()
        val result = loader.execute(request) as? SuccessResult ?: return null
        val raw = result.drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
        val square = centerCropSquare(raw, 192)
        val roundedArt = roundCorners(square, 32f)
        val ambientBackdrop = createSoftAmbientGlow(square)
        roundedArt to ambientBackdrop
    }.getOrNull()

    /**
     * Produces a tiny (48x24) softly blurred, rounded mood backdrop derived from the song's
     * album cover so the winter aurora card subtly reflects each song's color palette
     * while adding minimal IPC weight (< 5 KB).
     */
    private fun createSoftAmbientGlow(source: Bitmap): Bitmap {
        val tiny = Bitmap.createScaledBitmap(source, 12, 6, true)
        val upscaled = Bitmap.createScaledBitmap(tiny, 64, 32, true)
        val output = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(upscaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(0f, 0f, 64f, 32f), 8f, 8f, paint)
        // Cool winter twilight veil so snow crystals always remain crisp and legible
        val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                64f,
                32f,
                Color.argb(120, 8, 19, 38),
                Color.argb(150, 14, 32, 60),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(RectF(0f, 0f, 64f, 32f), 8f, 8f, veilPaint)
        return output
    }

    private fun centerCropSquare(source: Bitmap, targetSize: Int): Bitmap {
        val srcW = source.width
        val srcH = source.height
        if (srcW <= 0 || srcH <= 0) return source
        val side = minOf(srcW, srcH)
        val startX = (srcW - side) / 2
        val startY = (srcH - side) / 2
        val cropped = Bitmap.createBitmap(source, startX, startY, side, side)
        return if (side == targetSize) cropped else Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
    }

    private fun roundCorners(source: Bitmap, radiusPx: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
            radiusPx,
            radiusPx,
            paint,
        )
        return output
    }

    companion object {
        private const val PREFS_NAME = "jh_music_widget_state"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_THUMB = "thumb"
        private const val KEY_IS_PLAYING = "is_playing"
        private const val KEY_LYRIC = "lyric"
    }
}
