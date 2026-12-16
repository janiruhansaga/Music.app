package com.example.story

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ultra-fast 9:16 vertical Canvas renderer (`540x960`) for Instagram Story & WhatsApp Status MP4 export.
 *
 * Keeps the user's photo bright, crisp, and full-frame (zero heavy full-screen dark veil),
 * and renders a single compact Instagram-style Music Sticker + optional Animated Lyrics
 * at the exact normalized `(x, y, scale)` coordinates chosen by dragging & pinching in the preview!
 */
object StoryCanvasRenderer {

    const val VIDEO_WIDTH = 540
    const val VIDEO_HEIGHT = 960

    // Tight edge-to-edge Song Card Only dimensions (multiples of 16 for universal H.264 MediaCodec support,
    // ZERO extra outer background around the card!)
    const val CARD_HORIZONTAL_WIDTH = 544
    const val CARD_HORIZONTAL_HEIGHT = 144
    const val CARD_SQUARE_WIDTH = 448
    const val CARD_SQUARE_HEIGHT = 544

    fun cardOnlyDimensionsFor(cardStyle: StoryCardStyle): Pair<Int, Int> {
        return if (cardStyle == StoryCardStyle.IG_ALBUM_CARD) {
            CARD_SQUARE_WIDTH to CARD_SQUARE_HEIGHT
        } else {
            CARD_HORIZONTAL_WIDTH to CARD_HORIZONTAL_HEIGHT
        }
    }

    fun createSolidBackdropBitmap(width: Int, height: Int, argb: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(argb)
        return bmp
    }

    /**
     * Builds a 4x5 (20-float) color matrix for [effect] blended smoothly by [intensity] (0f..1f).
     * Shared between Jetpack Compose live preview and Canvas MP4 export for 1:1 WYSIWYG accuracy.
     */
    fun buildPhotoEffectColorMatrix(
        effect: StoryPhotoEffect,
        intensity: Float,
    ): FloatArray {
        val t = intensity.coerceIn(0f, 1f)
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        if (effect == StoryPhotoEffect.ORIGINAL || t <= 0.01f) return identity

        val target: FloatArray = when (effect) {
            StoryPhotoEffect.ORIGINAL -> identity
            StoryPhotoEffect.PARIS -> floatArrayOf(
                1.08f, 0.04f, 0.02f, 0f, 14f,
                0.02f, 1.05f, 0.03f, 0f, 12f,
                0.02f, 0.04f, 1.04f, 0f, 16f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.LOS_ANGELES -> floatArrayOf(
                1.18f, 0.08f, 0.00f, 0f, 10f,
                0.03f, 1.06f, 0.00f, 0f, 4f,
                0.00f, 0.00f, 0.86f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.TOKYO -> floatArrayOf(
                0.39f, 0.72f, 0.14f, 0f, -18f,
                0.39f, 0.72f, 0.14f, 0f, -18f,
                0.39f, 0.72f, 0.14f, 0f, -16f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.RIO -> floatArrayOf(
                1.28f, -0.09f, -0.06f, 0f, 6f,
                -0.06f, 1.18f, -0.06f, 0f, 2f,
                -0.05f, -0.06f, 1.16f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.MELBOURNE -> floatArrayOf(
                0.94f, 0.02f, 0.06f, 0f, 16f,
                0.02f, 0.99f, 0.05f, 0f, 16f,
                0.04f, 0.06f, 1.08f, 0f, 22f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.VINTAGE_90S -> floatArrayOf(
                1.05f, 0.18f, 0.06f, 0f, 12f,
                0.08f, 0.95f, 0.06f, 0f, 8f,
                0.02f, 0.08f, 0.78f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.CINEMA -> floatArrayOf(
                1.14f, 0.04f, -0.04f, 0f, -4f,
                -0.02f, 1.04f, 0.04f, 0f, -2f,
                -0.04f, 0.08f, 1.12f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.NEON -> floatArrayOf(
                1.20f, -0.04f, 0.14f, 0f, 4f,
                -0.06f, 0.96f, 0.12f, 0f, -6f,
                0.10f, 0.08f, 1.28f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f,
            )
            StoryPhotoEffect.DREAM_BLUR -> floatArrayOf(
                1.04f, 0.02f, 0.02f, 0f, 8f,
                0.02f, 1.03f, 0.02f, 0f, 8f,
                0.02f, 0.02f, 1.06f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        return FloatArray(20) { idx ->
            identity[idx] + (target[idx] - identity[idx]) * t
        }
    }

    class RenderSession(
        val width: Int,
        val height: Int,
        val backdropBitmap: Bitmap,
        val artworkBitmap: Bitmap?,
        val accentColor: Int,
        val trackTitle: String,
        val trackArtist: String,
    ) {
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val boldSans: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val normalSans: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val boldMono: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val normalSerif: Typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = boldSans
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(205, 255, 255, 255)
            typeface = normalSans
        }
        val tempRect = RectF()
        val tempPath = Path()
        val tempMatrix = Matrix()

        fun recycle() {
            runCatching { if (!backdropBitmap.isRecycled) backdropBitmap.recycle() }
        }
    }

    /**
     * Renders the static backdrop ONCE before the encoding loop starts.
     * Supports user photo resize/pan ([photoTransform]) AND Instagram-style photo effects ([photoEffect]).
     */
    fun createBackdropBitmap(
        width: Int,
        height: Int,
        backdropTheme: StoryBackdropTheme,
        blurredArtworkBitmap: Bitmap?,
        customBackgroundBitmap: Bitmap?,
        photoTransform: StoryTransform = StoryTransform(),
        photoEffect: StoryPhotoEffect = StoryPhotoEffect.ORIGINAL,
        photoEffectIntensity: Float = 0.85f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = width.toFloat()
        val h = height.toFloat()

        if (customBackgroundBitmap != null && !customBackgroundBitmap.isRecycled) {
            // Soft ambient gradient underneath so if user zooms photo OUT (<1.0x), edges look IG-clean!
            val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(backdropTheme.startArgb, backdropTheme.midArgb, backdropTheme.endArgb),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, ambientPaint)

            // Apply soft blur source if Dream Blur effect is selected
            val sourceBitmap = if (photoEffect == StoryPhotoEffect.DREAM_BLUR && photoEffectIntensity > 0.05f) {
                createSoftBlurBitmap(customBackgroundBitmap, photoEffectIntensity)
            } else {
                customBackgroundBitmap
            }

            val bmpW = sourceBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = sourceBitmap.height.toFloat().coerceAtLeast(1f)
            val baseScale = max(w / bmpW, h / bmpH)
            val userScale = photoTransform.photoScale.coerceIn(0.55f, 2.60f)
            val finalScale = baseScale * userScale
            val dx = (w - bmpW * finalScale) * 0.5f + (photoTransform.photoOffsetX * w)
            val dy = (h - bmpH * finalScale) * 0.5f + (photoTransform.photoOffsetY * h)
            val matrix = Matrix().apply {
                postScale(finalScale, finalScale)
                postTranslate(dx, dy)
            }

            val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (photoEffect != StoryPhotoEffect.ORIGINAL && photoEffectIntensity > 0.01f) {
                val cm = ColorMatrix(buildPhotoEffectColorMatrix(photoEffect, photoEffectIntensity))
                photoPaint.colorFilter = ColorMatrixColorFilter(cm)
            }
            canvas.drawBitmap(sourceBitmap, matrix, photoPaint)
            if (sourceBitmap !== customBackgroundBitmap) {
                runCatching { sourceBitmap.recycle() }
            }

            // Authentic IG lighting / glow / vignette / grain overlay
            drawPhotoEffectOverlay(canvas, w, h, photoEffect, photoEffectIntensity)

            // Subtle top/bottom edge vignette only so user's photo stays vivid and clear
            val lightVignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(
                        Color.argb(42, 0, 0, 0),
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        Color.argb(64, 0, 0, 0),
                    ),
                    floatArrayOf(0f, 0.18f, 0.80f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, lightVignette)
            return bmp
        }

        // Studio gradient + blurred album art when no custom photo is chosen
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                w * 0.25f,
                h,
                intArrayOf(backdropTheme.startArgb, backdropTheme.midArgb, backdropTheme.endArgb),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        if (backdropTheme == StoryBackdropTheme.ALBUM_GLOW && blurredArtworkBitmap != null && !blurredArtworkBitmap.isRecycled) {
            val bmpW = blurredArtworkBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = blurredArtworkBitmap.height.toFloat().coerceAtLeast(1f)
            val scale = max(w / bmpW, h / bmpH) * 1.04f
            val dx = (w - bmpW * scale) * 0.5f
            val dy = (h - bmpH * scale) * 0.5f
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(dx, dy)
            }
            canvas.drawBitmap(
                blurredArtworkBitmap,
                matrix,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 190 },
            )
            val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(
                        Color.argb(135, 6, 8, 16),
                        Color.argb(75, 8, 10, 18),
                        Color.argb(175, 5, 6, 12),
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, scrim)
        }

        val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.28f,
                h * 0.24f,
                w * 0.65f,
                intArrayOf(applyAlpha(backdropTheme.accentArgb, 0.24f), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(w * 0.28f, h * 0.24f, w * 0.65f, orb1)

        return bmp
    }

    fun renderFrame(
        canvas: Canvas,
        session: RenderSession,
        elapsedMs: Long,
        clipDurationMs: Long,
        cardStyle: StoryCardStyle,
        transform: StoryTransform,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
    ) {
        val w = session.width.toFloat()
        val h = session.height.toFloat()

        // 1. Blit pre-rendered backdrop
        canvas.drawBitmap(session.backdropBitmap, 0f, 0f, session.bitmapPaint)

        // 2. Single compact draggable/scalable Instagram Music Sticker
        val stickerCx = transform.stickerX.coerceIn(0.12f, 0.88f) * w
        val stickerCy = transform.stickerY.coerceIn(0.08f, 0.92f) * h
        val stickerScale = transform.stickerScale.coerceIn(0.55f, 1.65f)

        canvas.save()
        canvas.translate(stickerCx, stickerCy)
        canvas.scale(stickerScale, stickerScale)
        drawUnifiedMusicSticker(
            canvas = canvas,
            session = session,
            canvasWidth = w,
            elapsedMs = elapsedMs,
            cardStyle = cardStyle,
        )
        canvas.restore()

        // 3. Optional Animated Lyrics at user's dragged/scaled position
        if (showLyrics && lyricLines.isNotEmpty()) {
            val lyricsCx = transform.lyricsX.coerceIn(0.14f, 0.86f) * w
            val lyricsCy = transform.lyricsY.coerceIn(0.10f, 0.90f) * h
            val lyricsScale = transform.lyricsScale.coerceIn(0.60f, 1.60f)

            canvas.save()
            canvas.translate(lyricsCx, lyricsCy)
            canvas.scale(lyricsScale, lyricsScale)
            drawAnimatedLyrics(
                canvas = canvas,
                session = session,
                maxTextW = (w * 0.80f).toInt(),
                elapsedMs = elapsedMs,
                clipDurationMs = clipDurationMs,
                animation = lyricAnimation,
                lines = lyricLines,
            )
            canvas.restore()
        }
    }

    private fun createSoftBlurBitmap(source: Bitmap, intensity: Float): Bitmap {
        val divisor = (4f + intensity.coerceIn(0f, 1f) * 14f).toInt().coerceIn(4, 18)
        val smallW = (source.width / divisor).coerceAtLeast(24)
        val smallH = (source.height / divisor).coerceAtLeast(24)
        val tiny = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        val blurred = Bitmap.createScaledBitmap(tiny, source.width.coerceAtLeast(1), source.height.coerceAtLeast(1), true)
        if (tiny !== blurred && tiny !== source) {
            runCatching { tiny.recycle() }
        }
        return blurred
    }

    private fun drawPhotoEffectOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        effect: StoryPhotoEffect,
        intensity: Float,
    ) {
        val t = intensity.coerceIn(0f, 1f)
        if (effect == StoryPhotoEffect.ORIGINAL || t <= 0.01f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        when (effect) {
            StoryPhotoEffect.PARIS -> {
                paint.shader = RadialGradient(
                    w * 0.50f,
                    h * 0.25f,
                    w * 0.95f,
                    intArrayOf(Color.argb((54 * t).toInt(), 255, 232, 245), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.LOS_ANGELES -> {
                paint.shader = RadialGradient(
                    w * 0.14f,
                    h * 0.12f,
                    w * 1.15f,
                    intArrayOf(
                        Color.argb((98 * t).toInt(), 255, 198, 92),
                        Color.argb((26 * t).toInt(), 255, 140, 60),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.TOKYO -> {
                paint.shader = RadialGradient(
                    w * 0.50f,
                    h * 0.48f,
                    max(w, h) * 0.68f,
                    intArrayOf(Color.TRANSPARENT, Color.argb((120 * t).toInt(), 0, 0, 0)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.RIO -> {
                paint.shader = LinearGradient(
                    0f,
                    0f,
                    w,
                    h,
                    intArrayOf(
                        Color.argb((38 * t).toInt(), 255, 92, 138),
                        Color.TRANSPARENT,
                        Color.argb((42 * t).toInt(), 255, 184, 72),
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.MELBOURNE -> {
                paint.shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(
                        Color.argb((44 * t).toInt(), 186, 230, 253),
                        Color.argb((24 * t).toInt(), 233, 213, 255),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.VINTAGE_90S -> {
                // Warm retro vignette + subtle corner light leak
                paint.shader = RadialGradient(
                    w * 0.50f,
                    h * 0.50f,
                    max(w, h) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.argb((95 * t).toInt(), 46, 24, 10)),
                    floatArrayOf(0.50f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)

                val leak = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        w * 0.42f,
                        h * 0.35f,
                        intArrayOf(Color.argb((84 * t).toInt(), 255, 138, 66), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w, h, leak)
            }

            StoryPhotoEffect.CINEMA -> {
                paint.shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(
                        Color.argb((44 * t).toInt(), 251, 146, 60),
                        Color.TRANSPARENT,
                        Color.argb((66 * t).toInt(), 13, 148, 136),
                    ),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.NEON -> {
                val mag = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.15f,
                        h * 0.18f,
                        w * 0.92f,
                        intArrayOf(Color.argb((82 * t).toInt(), 232, 121, 249), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w, h, mag)
                val cyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.88f,
                        h * 0.82f,
                        w * 0.92f,
                        intArrayOf(Color.argb((82 * t).toInt(), 34, 211, 238), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w, h, cyan)
            }

            StoryPhotoEffect.DREAM_BLUR -> {
                paint.shader = RadialGradient(
                    w * 0.50f,
                    h * 0.45f,
                    max(w, h) * 0.72f,
                    intArrayOf(Color.argb((26 * t).toInt(), 255, 255, 255), Color.argb((68 * t).toInt(), 10, 8, 22)),
                    floatArrayOf(0.35f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            StoryPhotoEffect.ORIGINAL -> Unit
        }
    }

    /**
     * Renders ONLY the Song Card filling 100% edge-to-edge of the video frame with ZERO outer
     * background around the card!
     */
    fun renderCardOnlyFrame(
        canvas: Canvas,
        session: RenderSession,
        elapsedMs: Long,
        cardStyle: StoryCardStyle,
    ) {
        val w = session.width.toFloat()
        val h = session.height.toFloat()
        drawEdgeToEdgeSongCard(
            canvas = canvas,
            session = session,
            width = w,
            height = h,
            elapsedMs = elapsedMs,
            cardStyle = cardStyle,
            roundedCorners = false,
        )
    }

    /**
     * Renders a crisp 2x high-resolution Song Card PNG tightly cropped to ONLY the card itself
     * (ZERO extra outer background or empty margin) with transparent rounded corners.
     */
    fun renderTransparentCardPngBitmap(
        artworkBitmap: Bitmap?,
        accentColor: Int,
        trackTitle: String,
        trackArtist: String,
        cardStyle: StoryCardStyle,
    ): Bitmap {
        val (baseW, baseH) = cardOnlyDimensionsFor(cardStyle)
        val outW = baseW * 2
        val outH = baseH * 2
        val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val dummyBackdrop = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val session = RenderSession(
            width = baseW,
            height = baseH,
            backdropBitmap = dummyBackdrop,
            artworkBitmap = artworkBitmap,
            accentColor = accentColor,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
        )
        try {
            val canvas = Canvas(outBitmap)
            canvas.drawColor(Color.TRANSPARENT)
            canvas.save()
            canvas.scale(2f, 2f)
            drawEdgeToEdgeSongCard(
                canvas = canvas,
                session = session,
                width = baseW.toFloat(),
                height = baseH.toFloat(),
                elapsedMs = 450L,
                cardStyle = cardStyle,
                roundedCorners = true,
            )
            canvas.restore()
        } finally {
            session.recycle()
        }
        return outBitmap
    }

    private fun drawEdgeToEdgeSongCard(
        canvas: Canvas,
        session: RenderSession,
        width: Float,
        height: Float,
        elapsedMs: Long,
        cardStyle: StoryCardStyle,
        roundedCorners: Boolean,
    ) {
        val isSquare = cardStyle == StoryCardStyle.IG_ALBUM_CARD
        if (isSquare) {
            val corner = if (roundedCorners) 28f else 0f
            val rect = session.tempRect.apply { set(0f, 0f, width, height) }
            session.fillPaint.color = 0xFF14161E.toInt()
            if (roundedCorners) {
                canvas.drawRoundRect(rect, corner, corner, session.fillPaint)
                session.strokePaint.strokeWidth = 2f
                session.strokePaint.color = Color.argb(64, 255, 255, 255)
                canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, corner, corner, session.strokePaint)
            } else {
                canvas.drawRect(rect, session.fillPaint)
                session.strokePaint.strokeWidth = 2f
                session.strokePaint.color = Color.argb(48, 255, 255, 255)
                canvas.drawRect(1f, 1f, width - 1f, height - 1f, session.strokePaint)
            }

            val pad = 18f
            val artSize = width - pad * 2f
            drawRoundedBitmap(
                canvas,
                session,
                session.artworkBitmap,
                pad,
                pad,
                pad + artSize,
                pad + artSize,
                18f,
            )

            val textLeft = pad + 4f
            val maxTextW = (artSize - 46f).coerceAtLeast(80f)
            session.titlePaint.color = Color.WHITE
            session.titlePaint.textSize = 28f
            session.titlePaint.textAlign = Paint.Align.LEFT
            session.artistPaint.color = Color.argb(195, 255, 255, 255)
            session.artistPaint.textSize = 21f
            session.artistPaint.textAlign = Paint.Align.LEFT

            val baseY = pad + artSize + 44f
            canvas.drawText(ellipsize(session.trackTitle, session.titlePaint, maxTextW), textLeft, baseY, session.titlePaint)
            canvas.drawText(ellipsize(session.trackArtist, session.artistPaint, maxTextW), textLeft, baseY + 32f, session.artistPaint)

            drawAudioWaveformBars(
                canvas = canvas,
                session = session,
                startX = width - pad - 34f,
                centerY = baseY + 10f,
                barCount = 3,
                barWidth = 6f,
                gap = 5.5f,
                maxBarHeight = 28f,
                elapsedMs = elapsedMs,
            )
            return
        }

        // Horizontal Edge-to-Edge Song Card (IG_DARK, IG_LIGHT, IG_GLASS_MINI)
        val isLight = cardStyle == StoryCardStyle.IG_LIGHT
        val isMini = cardStyle == StoryCardStyle.IG_GLASS_MINI
        val bgColor = when (cardStyle) {
            StoryCardStyle.IG_LIGHT -> 0xFFFFFFFF.toInt()
            StoryCardStyle.IG_GLASS_MINI -> if (roundedCorners) Color.argb(226, 12, 14, 22) else 0xFF10131D.toInt()
            else -> 0xFF14161F.toInt()
        }
        val borderColor = if (isLight) Color.argb(34, 0, 0, 0) else Color.argb(66, 255, 255, 255)
        val titleColor = if (isLight) 0xFF111318.toInt() else Color.WHITE
        val artistColor = if (isLight) 0xFF525866.toInt() else Color.argb(200, 255, 255, 255)
        val cardCorner = when {
            !roundedCorners -> 0f
            isMini -> height * 0.5f
            else -> 26f
        }
        val artCorner = if (isMini) height * 0.5f else 18f

        val rect = session.tempRect.apply { set(0f, 0f, width, height) }
        session.fillPaint.color = bgColor
        if (roundedCorners) {
            canvas.drawRoundRect(rect, cardCorner, cardCorner, session.fillPaint)
            session.strokePaint.strokeWidth = 2f
            session.strokePaint.color = borderColor
            canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, cardCorner, cardCorner, session.strokePaint)
        } else {
            canvas.drawRect(rect, session.fillPaint)
            session.strokePaint.strokeWidth = 2f
            session.strokePaint.color = borderColor
            canvas.drawRect(1f, 1f, width - 1f, height - 1f, session.strokePaint)
        }

        val pad = 16f
        val artSize = height - pad * 2f
        drawRoundedBitmap(
            canvas,
            session,
            session.artworkBitmap,
            pad,
            pad,
            pad + artSize,
            pad + artSize,
            artCorner,
        )

        val textLeft = pad + artSize + 18f
        val eqReserve = 52f
        val maxTextW = (width - pad - eqReserve - textLeft).coerceAtLeast(80f)

        session.titlePaint.color = titleColor
        session.titlePaint.textSize = 28f
        session.titlePaint.textAlign = Paint.Align.LEFT
        session.artistPaint.color = artistColor
        session.artistPaint.textSize = 21f
        session.artistPaint.textAlign = Paint.Align.LEFT

        val titleY = height * 0.44f
        val artistY = height * 0.72f
        canvas.drawText(ellipsize(session.trackTitle, session.titlePaint, maxTextW), textLeft, titleY, session.titlePaint)
        canvas.drawText(ellipsize(session.trackArtist, session.artistPaint, maxTextW), textLeft, artistY, session.artistPaint)

        drawAudioWaveformBars(
            canvas = canvas,
            session = session,
            startX = width - pad - 36f,
            centerY = height * 0.5f,
            barCount = 3,
            barWidth = 6.5f,
            gap = 6f,
            maxBarHeight = 34f,
            elapsedMs = elapsedMs,
        )
    }

    /**
     * Draws ONE unified compact Instagram-style music sticker centered at `(0, 0)`.
     * Artwork + Song Name + Artist Name always stay together inside ONE clean piece!
     */
    private fun drawUnifiedMusicSticker(
        canvas: Canvas,
        session: RenderSession,
        canvasWidth: Float,
        elapsedMs: Long,
        cardStyle: StoryCardStyle,
    ) {
        when (cardStyle) {
            StoryCardStyle.IG_DARK -> drawInstagramHorizontalSticker(
                canvas = canvas,
                session = session,
                cardW = canvasWidth * 0.64f,
                cardH = 84f,
                bgColor = Color.argb(218, 18, 20, 28),
                borderColor = Color.argb(58, 255, 255, 255),
                titleColor = Color.WHITE,
                artistColor = Color.argb(190, 255, 255, 255),
                cornerRadius = 18f,
                artCornerRadius = 11f,
                elapsedMs = elapsedMs,
            )

            StoryCardStyle.IG_LIGHT -> drawInstagramHorizontalSticker(
                canvas = canvas,
                session = session,
                cardW = canvasWidth * 0.64f,
                cardH = 84f,
                bgColor = Color.argb(242, 255, 255, 255),
                borderColor = Color.argb(28, 0, 0, 0),
                titleColor = 0xFF111318.toInt(),
                artistColor = 0xFF525866.toInt(),
                cornerRadius = 18f,
                artCornerRadius = 11f,
                elapsedMs = elapsedMs,
            )

            StoryCardStyle.IG_ALBUM_CARD -> drawInstagramVerticalCoverSticker(
                canvas = canvas,
                session = session,
                cardW = canvasWidth * 0.44f,
                elapsedMs = elapsedMs,
            )

            StoryCardStyle.IG_GLASS_MINI -> drawInstagramHorizontalSticker(
                canvas = canvas,
                session = session,
                cardW = canvasWidth * 0.56f,
                cardH = 68f,
                bgColor = Color.argb(158, 12, 14, 22),
                borderColor = Color.argb(85, 255, 255, 255),
                titleColor = Color.WHITE,
                artistColor = Color.argb(200, 255, 255, 255),
                cornerRadius = 34f,
                artCornerRadius = 24f,
                elapsedMs = elapsedMs,
            )
        }
    }

    private fun drawInstagramHorizontalSticker(
        canvas: Canvas,
        session: RenderSession,
        cardW: Float,
        cardH: Float,
        bgColor: Int,
        borderColor: Int,
        titleColor: Int,
        artistColor: Int,
        cornerRadius: Float,
        artCornerRadius: Float,
        elapsedMs: Long,
    ) {
        val left = -cardW * 0.5f
        val top = -cardH * 0.5f
        val rect = session.tempRect.apply { set(left, top, left + cardW, top + cardH) }

        // Soft drop shadow pill behind sticker for floating depth
        session.fillPaint.color = Color.argb(55, 0, 0, 0)
        canvas.drawRoundRect(left, top + 4f, left + cardW, top + cardH + 4f, cornerRadius, cornerRadius, session.fillPaint)

        // Sticker body
        session.fillPaint.color = bgColor
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, session.fillPaint)

        session.strokePaint.strokeWidth = 1.2f
        session.strokePaint.color = borderColor
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, session.strokePaint)

        // Album artwork on the left
        val pad = if (cardH < 75f) 9f else 11f
        val artSize = cardH - pad * 2f
        val artLeft = left + pad
        val artTop = top + pad
        drawRoundedBitmap(
            canvas,
            session,
            session.artworkBitmap,
            artLeft,
            artTop,
            artLeft + artSize,
            artTop + artSize,
            artCornerRadius,
        )

        // Song title & artist inside the same single card
        val textLeft = artLeft + artSize + 12f
        val eqReserve = 34f
        val maxTextW = (left + cardW - pad - eqReserve - textLeft).coerceAtLeast(50f)

        session.titlePaint.color = titleColor
        session.titlePaint.textSize = if (cardH < 75f) 16.5f else 19f
        session.titlePaint.textAlign = Paint.Align.LEFT

        session.artistPaint.color = artistColor
        session.artistPaint.textSize = if (cardH < 75f) 13f else 14.5f
        session.artistPaint.textAlign = Paint.Align.LEFT

        val titleY = top + cardH * 0.44f
        val artistY = top + cardH * 0.72f
        canvas.drawText(ellipsize(session.trackTitle, session.titlePaint, maxTextW), textLeft, titleY, session.titlePaint)
        canvas.drawText(ellipsize(session.trackArtist, session.artistPaint, maxTextW), textLeft, artistY, session.artistPaint)

        // Tiny crisp 3-bar live audio meter on the right edge
        drawAudioWaveformBars(
            canvas = canvas,
            session = session,
            startX = left + cardW - pad - 24f,
            centerY = 0f,
            barCount = 3,
            barWidth = 4f,
            gap = 4f,
            maxBarHeight = if (cardH < 75f) 16f else 20f,
            elapsedMs = elapsedMs,
        )
    }

    /**
     * Compact Instagram Square Cover Card — ONE single rounded piece (Artwork + Title + Artist).
     */
    private fun drawInstagramVerticalCoverSticker(
        canvas: Canvas,
        session: RenderSession,
        cardW: Float,
        elapsedMs: Long,
    ) {
        val pad = 12f
        val artSize = cardW - pad * 2f
        val footerH = 62f
        val cardH = pad + artSize + footerH
        val left = -cardW * 0.5f
        val top = -cardH * 0.5f

        session.fillPaint.color = Color.argb(60, 0, 0, 0)
        canvas.drawRoundRect(left, top + 5f, left + cardW, top + cardH + 5f, 20f, 20f, session.fillPaint)

        session.fillPaint.color = Color.argb(228, 20, 22, 30)
        canvas.drawRoundRect(left, top, left + cardW, top + cardH, 20f, 20f, session.fillPaint)

        session.strokePaint.strokeWidth = 1.2f
        session.strokePaint.color = Color.argb(60, 255, 255, 255)
        canvas.drawRoundRect(left, top, left + cardW, top + cardH, 20f, 20f, session.strokePaint)

        val artLeft = left + pad
        val artTop = top + pad
        drawRoundedBitmap(
            canvas,
            session,
            session.artworkBitmap,
            artLeft,
            artTop,
            artLeft + artSize,
            artTop + artSize,
            13f,
        )

        val textLeft = artLeft + 2f
        val maxTextW = (artSize - 32f).coerceAtLeast(50f)
        session.titlePaint.color = Color.WHITE
        session.titlePaint.textSize = 17.5f
        session.titlePaint.textAlign = Paint.Align.LEFT
        session.artistPaint.color = Color.argb(190, 255, 255, 255)
        session.artistPaint.textSize = 13.5f
        session.artistPaint.textAlign = Paint.Align.LEFT

        val baseY = artTop + artSize + 24f
        canvas.drawText(ellipsize(session.trackTitle, session.titlePaint, maxTextW), textLeft, baseY, session.titlePaint)
        canvas.drawText(ellipsize(session.trackArtist, session.artistPaint, maxTextW), textLeft, baseY + 20f, session.artistPaint)

        drawAudioWaveformBars(
            canvas = canvas,
            session = session,
            startX = left + cardW - pad - 22f,
            centerY = baseY + 6f,
            barCount = 3,
            barWidth = 3.8f,
            gap = 3.8f,
            maxBarHeight = 16f,
            elapsedMs = elapsedMs,
        )
    }

    /**
     * Renders active animated lyrics centered at local `(0, 0)`.
     */
    private fun drawAnimatedLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        elapsedMs: Long,
        clipDurationMs: Long,
        animation: StoryLyricAnimation,
        lines: List<StoryTimedLine>,
    ) {
        if (lines.isEmpty()) return
        if (elapsedMs < lines.first().offsetMs) {
            // Line 0 hasn't started yet — show a subtle upcoming preview so lyrics never jump ahead of audio
            drawCenteredMultilineText(
                canvas,
                session,
                lines.first().text,
                0f,
                16f,
                maxTextW,
                21f,
                Color.argb(120, 255, 255, 255),
                session.normalSans,
                dropAccentColor = Color.argb(90, 0, 0, 0),
            )
            return
        }
        var activeIdx = 0
        for (i in lines.indices) {
            if (lines[i].offsetMs <= elapsedMs) activeIdx = i else break
        }
        val activeLine = lines[activeIdx]
        val lineStart = activeLine.offsetMs
        val lineEnd = (lines.getOrNull(activeIdx + 1)?.offsetMs ?: clipDurationMs)
            .coerceAtLeast(lineStart + 900L)
        val lineProgress = ((elapsedMs - lineStart).toFloat() / (lineEnd - lineStart).toFloat()).coerceIn(0f, 1f)

        when (animation) {
            StoryLyricAnimation.KINETIC_SLIDE -> drawKineticSlideLyrics(
                canvas, session, maxTextW, lines, activeIdx, lineProgress,
            )
            StoryLyricAnimation.KARAOKE_GLOW -> drawKaraokeGlowLyrics(
                canvas, session, maxTextW, activeLine.text, lines.getOrNull(activeIdx + 1)?.text, lineProgress,
            )
            StoryLyricAnimation.TYPEWRITER -> drawTypewriterLyrics(
                canvas, session, maxTextW, activeLine.text, lineProgress, elapsedMs,
            )
            StoryLyricAnimation.NEON_POP -> drawNeonPopLyrics(
                canvas, session, maxTextW, activeLine.text, lineProgress,
            )
            StoryLyricAnimation.MINIMAL_FADE -> drawMinimalEditorialLyrics(
                canvas, session, maxTextW, activeLine.text, lineProgress,
            )
        }
    }

    private fun drawKineticSlideLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        lines: List<StoryTimedLine>,
        activeIdx: Int,
        lineProgress: Float,
    ) {
        val enterEase = 1f - (1f - min(1f, lineProgress * 3.8f)).pow(3)
        val slideY = (1f - enterEase) * 26f
        val alpha = (enterEase * 255).toInt().coerceIn(0, 255)

        lines.getOrNull(activeIdx - 1)?.let { prev ->
            drawCenteredMultilineText(
                canvas, session, prev.text, 0f, -72f - enterEase * 6f,
                maxTextW, 19f, Color.argb(110, 255, 255, 255), session.normalSans,
                dropAccentColor = Color.argb(90, 0, 0, 0),
            )
        }

        drawCenteredMultilineText(
            canvas, session, lines[activeIdx].text, 0f, slideY,
            maxTextW, 30f, Color.argb(alpha, 255, 255, 255), session.boldSans,
            dropAccentColor = Color.argb((alpha * 0.65f).toInt(), 0, 0, 0),
        )

        lines.getOrNull(activeIdx + 1)?.let { next ->
            drawCenteredMultilineText(
                canvas, session, next.text, 0f, 74f,
                maxTextW, 19f, Color.argb(120, 255, 255, 255), session.normalSans,
                dropAccentColor = Color.argb(90, 0, 0, 0),
            )
        }
    }

    private fun drawKaraokeGlowLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        text: String,
        nextText: String?,
        lineProgress: Float,
    ) {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return

        val highlightedWordCount = (words.size * (lineProgress * 1.15f)).toInt().coerceIn(1, words.size)
        val tp = session.textPaint.apply {
            textSize = 30f
            typeface = session.boldSans
            textAlign = Paint.Align.LEFT
        }

        val rows = mutableListOf<MutableList<Pair<String, Boolean>>>()
        var currentRow = mutableListOf<Pair<String, Boolean>>()
        var currentRowWidth = 0f
        val spaceW = tp.measureText(" ")

        words.forEachIndexed { idx, word ->
            val wordW = tp.measureText(word)
            val isLit = idx < highlightedWordCount
            if (currentRow.isNotEmpty() && currentRowWidth + spaceW + wordW > maxTextW) {
                rows += currentRow
                currentRow = mutableListOf()
                currentRowWidth = 0f
            }
            if (currentRow.isNotEmpty()) currentRowWidth += spaceW
            currentRow += (word to isLit)
            currentRowWidth += wordW
        }
        if (currentRow.isNotEmpty()) rows += currentRow

        val lineHeight = 40f
        val totalH = rows.size * lineHeight
        var y = -totalH * 0.5f + 28f

        rows.forEach { row ->
            val rowStr = row.joinToString(" ") { it.first }
            val rowW = tp.measureText(rowStr)
            var x = -rowW * 0.5f
            row.forEach { (word, isLit) ->
                tp.color = if (isLit) Color.argb(145, 0, 0, 0) else Color.argb(75, 0, 0, 0)
                canvas.drawText(word, x, y + 2f, tp)
                tp.color = if (isLit) Color.WHITE else Color.argb(135, 255, 255, 255)
                canvas.drawText(word, x, y, tp)
                x += tp.measureText(word) + spaceW
            }
            y += lineHeight
        }

        val barW = maxTextW * 0.42f
        val barLeft = -barW * 0.5f
        val barY = totalH * 0.5f + 12f
        session.fillPaint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(barLeft, barY, barLeft + barW, barY + 4f, 2f, 2f, session.fillPaint)
        canvas.drawRoundRect(barLeft, barY, barLeft + barW * lineProgress, barY + 4f, 2f, 2f, session.accentPaint)

        if (!nextText.isNullOrBlank()) {
            drawCenteredMultilineText(
                canvas, session, nextText, 0f, barY + 34f,
                maxTextW, 18f, Color.argb(115, 255, 255, 255), session.normalSans,
                dropAccentColor = Color.argb(95, 0, 0, 0),
            )
        }
    }

    private fun drawTypewriterLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
        elapsedMs: Long,
    ) {
        val revealFrac = (lineProgress / 0.68f).coerceIn(0f, 1f)
        val charsToShow = (text.length * revealFrac).toInt().coerceIn(1, text.length.coerceAtLeast(1))
        val cursorVisible = ((elapsedMs / 360L) % 2L) == 0L
        val display = text.take(charsToShow) + if (cursorVisible) "▍" else ""

        val pillW = maxTextW.toFloat()
        val pillH = 116f
        session.fillPaint.color = Color.argb(150, 8, 10, 18)
        canvas.drawRoundRect(-pillW * 0.5f, -pillH * 0.5f, pillW * 0.5f, pillH * 0.5f, 18f, 18f, session.fillPaint)
        session.strokePaint.strokeWidth = 1.4f
        session.strokePaint.color = applyAlpha(session.accentColor, 0.65f)
        canvas.drawRoundRect(-pillW * 0.5f, -pillH * 0.5f, pillW * 0.5f, pillH * 0.5f, 18f, 18f, session.strokePaint)

        drawCenteredMultilineText(
            canvas, session, display, 0f, 0f,
            maxTextW - 24, 24f, Color.WHITE, session.boldMono,
        )
    }

    private fun drawNeonPopLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
    ) {
        val t = min(1f, lineProgress * 4.5f)
        val popScale = if (t < 0.65f) 0.78f + (t / 0.65f) * 0.30f else 1.08f - ((t - 0.65f) / 0.35f) * 0.08f
        val alpha = (min(1f, lineProgress * 5f) * 255).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.scale(popScale, popScale)
        drawCenteredMultilineText(
            canvas, session, text, 0f, 0f,
            maxTextW, 33f, Color.argb(alpha, 255, 255, 255), session.boldSans,
            dropAccentColor = applyAlpha(session.accentColor, (alpha / 255f) * 0.90f),
        )
        canvas.restore()
    }

    private fun drawMinimalEditorialLyrics(
        canvas: Canvas,
        session: RenderSession,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
    ) {
        val fadeIn = min(1f, lineProgress * 3.5f)
        val fadeOut = if (lineProgress > 0.85f) (1f - (lineProgress - 0.85f) / 0.15f).coerceIn(0f, 1f) else 1f
        val alpha = (fadeIn * fadeOut * 255).toInt().coerceIn(0, 255)

        session.strokePaint.strokeWidth = 2.2f
        session.strokePaint.color = applyAlpha(session.accentColor, (alpha / 255f) * 0.90f)
        canvas.drawLine(-32f, -64f, 32f, -64f, session.strokePaint)
        canvas.drawLine(-32f, 64f, 32f, 64f, session.strokePaint)

        drawCenteredMultilineText(
            canvas, session, text, 0f, 0f,
            maxTextW, 27f, Color.argb(alpha, 255, 255, 255), session.normalSerif,
            dropAccentColor = Color.argb((alpha * 0.55f).toInt(), 0, 0, 0),
        )
    }

    private fun drawCenteredMultilineText(
        canvas: Canvas,
        session: RenderSession,
        text: String,
        centerX: Float,
        centerY: Float,
        maxWidth: Int,
        textSize: Float,
        color: Int,
        typeface: Typeface,
        dropAccentColor: Int = Color.TRANSPARENT,
    ) {
        val safeW = maxWidth.coerceAtLeast(80)
        val tp = session.textPaint.apply {
            this.textSize = textSize
            this.typeface = typeface
            this.textAlign = Paint.Align.LEFT
        }

        if (dropAccentColor != Color.TRANSPARENT) {
            tp.color = dropAccentColor
            val glowLayout = StaticLayout.Builder.obtain(text, 0, text.length, tp, safeW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(6f, 1.0f)
                .setIncludePad(false)
                .setMaxLines(4)
                .build()
            canvas.save()
            canvas.translate(centerX - safeW * 0.5f, centerY - glowLayout.height * 0.5f + 2f)
            glowLayout.draw(canvas)
            canvas.restore()
        }

        tp.color = color
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, safeW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1.0f)
            .setIncludePad(false)
            .setMaxLines(4)
            .build()
        canvas.save()
        canvas.translate(centerX - safeW * 0.5f, centerY - layout.height * 0.5f)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawAudioWaveformBars(
        canvas: Canvas,
        session: RenderSession,
        startX: Float,
        centerY: Float,
        barCount: Int,
        barWidth: Float,
        gap: Float,
        maxBarHeight: Float,
        elapsedMs: Long,
    ) {
        val phase = elapsedMs / 155f
        for (i in 0 until barCount) {
            val wave = (sin(phase + i * 0.95f) * 0.5f + 0.5f) * 0.72f +
                (cos(phase * 1.4f - i * 0.55f) * 0.5f + 0.5f) * 0.28f
            val h = (maxBarHeight * (0.30f + wave * 0.70f)).coerceAtLeast(4f)
            val x = startX + i * (barWidth + gap)
            canvas.drawRoundRect(
                x,
                centerY - h * 0.5f,
                x + barWidth,
                centerY + h * 0.5f,
                barWidth * 0.5f,
                barWidth * 0.5f,
                session.accentPaint,
            )
        }
    }

    private fun drawRoundedBitmap(
        canvas: Canvas,
        session: RenderSession,
        bitmap: Bitmap?,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
    ) {
        val rect = session.tempRect.apply { set(left, top, right, bottom) }
        session.tempPath.reset()
        session.tempPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(session.tempPath)
        if (bitmap != null && !bitmap.isRecycled) {
            val scale = max(rect.width() / bitmap.width.coerceAtLeast(1), rect.height() / bitmap.height.coerceAtLeast(1))
            val dx = rect.left + (rect.width() - bitmap.width * scale) * 0.5f
            val dy = rect.top + (rect.height() - bitmap.height * scale) * 0.5f
            session.tempMatrix.reset()
            session.tempMatrix.postScale(scale, scale)
            session.tempMatrix.postTranslate(dx, dy)
            canvas.drawBitmap(bitmap, session.tempMatrix, session.bitmapPaint)
        } else {
            canvas.drawRect(rect, session.accentPaint)
        }
        canvas.restore()
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun applyAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255).toInt()
        return Color.argb(a, Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}
