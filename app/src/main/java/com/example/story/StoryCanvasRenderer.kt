package com.example.story

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import com.example.domain.model.Track
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * High-precision 9:16 vertical Canvas renderer used to draw every video frame
 * (`720x1280`) for Instagram Story & WhatsApp Status MP4 export.
 */
object StoryCanvasRenderer {

    const val VIDEO_WIDTH = 720
    const val VIDEO_HEIGHT = 1280

    fun renderFrame(
        canvas: Canvas,
        track: Track,
        elapsedMs: Long,
        clipDurationMs: Long,
        backdropTheme: StoryBackdropTheme,
        cardStyle: StoryCardStyle,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        artworkBitmap: Bitmap?,
        blurredArtworkBitmap: Bitmap?,
        customBackgroundBitmap: Bitmap?,
    ) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val progress = if (clipDurationMs > 0L) {
            (elapsedMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        // 1. Background layer (Custom photo OR blurred album glow OR studio aurora gradient)
        drawBackground(
            canvas = canvas,
            w = w,
            h = h,
            progress = progress,
            elapsedMs = elapsedMs,
            backdropTheme = backdropTheme,
            blurredArtworkBitmap = blurredArtworkBitmap,
            customBackgroundBitmap = customBackgroundBitmap,
        )

        // 2. Music sticker card layer
        drawMusicCard(
            canvas = canvas,
            w = w,
            h = h,
            track = track,
            elapsedMs = elapsedMs,
            progress = progress,
            accentColor = backdropTheme.accentArgb,
            cardStyle = cardStyle,
            artworkBitmap = artworkBitmap,
        )

        // 3. Animated Lyrics overlay layer
        if (showLyrics && lyricLines.isNotEmpty()) {
            drawAnimatedLyrics(
                canvas = canvas,
                w = w,
                h = h,
                elapsedMs = elapsedMs,
                clipDurationMs = clipDurationMs,
                accentColor = backdropTheme.accentArgb,
                cardStyle = cardStyle,
                animation = lyricAnimation,
                lines = lyricLines,
            )
        }

        // 4. Subtle JH Music Story watermark pill at the bottom
        drawBottomWatermark(canvas, w, h, backdropTheme.accentArgb)
    }

    private fun drawBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        progress: Float,
        elapsedMs: Long,
        backdropTheme: StoryBackdropTheme,
        blurredArtworkBitmap: Bitmap?,
        customBackgroundBitmap: Bitmap?,
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.shader = LinearGradient(
            0f,
            0f,
            w * 0.25f,
            h,
            intArrayOf(backdropTheme.startArgb, backdropTheme.midArgb, backdropTheme.endArgb),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val photoBitmap = customBackgroundBitmap
            ?: if (backdropTheme == StoryBackdropTheme.ALBUM_GLOW) blurredArtworkBitmap else null

        if (photoBitmap != null && !photoBitmap.isRecycled) {
            // Subtle Ken Burns zoom across clip duration
            val zoom = 1.02f + progress * 0.06f
            val bmpW = photoBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = photoBitmap.height.toFloat().coerceAtLeast(1f)
            val scale = max(w / bmpW, h / bmpH) * zoom
            val dx = (w - bmpW * scale) * 0.5f
            val dy = (h - bmpH * scale) * 0.5f

            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(dx, dy)
            }
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = if (customBackgroundBitmap != null) 255 else 195
            }
            canvas.drawBitmap(photoBitmap, matrix, bitmapPaint)

            // Cinematic top/bottom vignette scrim for crystal-clear lyrics legibility
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    intArrayOf(
                        Color.argb(155, 6, 8, 16),
                        Color.argb(85, 8, 10, 18),
                        Color.argb(125, 8, 10, 18),
                        Color.argb(215, 5, 6, 12),
                    ),
                    floatArrayOf(0f, 0.34f, 0.68f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, scrimPaint)
        }

        // Gentle breathing ambient light orbs
        val t = (elapsedMs % 8000L) / 8000f * (2f * PI.toFloat())
        val orb1X = w * (0.25f + 0.12f * cos(t))
        val orb1Y = h * (0.22f + 0.05f * sin(t))
        val orbPaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                orb1X,
                orb1Y,
                w * 0.65f,
                intArrayOf(
                    applyAlpha(backdropTheme.accentArgb, if (customBackgroundBitmap != null) 0.16f else 0.30f),
                    Color.TRANSPARENT,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(orb1X, orb1Y, w * 0.65f, orbPaint1)

        val orb2X = w * (0.78f - 0.10f * sin(t))
        val orb2Y = h * (0.78f + 0.04f * cos(t))
        val orbPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                orb2X,
                orb2Y,
                w * 0.58f,
                intArrayOf(
                    applyAlpha(backdropTheme.accentArgb, if (customBackgroundBitmap != null) 0.12f else 0.22f),
                    Color.TRANSPARENT,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(orb2X, orb2Y, w * 0.58f, orbPaint2)
    }

    private fun drawMusicCard(
        canvas: Canvas,
        w: Float,
        h: Float,
        track: Track,
        elapsedMs: Long,
        progress: Float,
        accentColor: Int,
        cardStyle: StoryCardStyle,
        artworkBitmap: Bitmap?,
    ) {
        when (cardStyle) {
            StoryCardStyle.GLASS_CARD -> drawGlassCardSticker(
                canvas, w, h, track, elapsedMs, progress, accentColor, artworkBitmap,
            )
            StoryCardStyle.VINYL_DISC -> drawVinylSticker(
                canvas, w, h, track, elapsedMs, accentColor, artworkBitmap,
            )
            StoryCardStyle.LYRICS_FOCUS -> drawTopHeaderBadge(
                canvas, w, h, track, elapsedMs, accentColor, artworkBitmap,
            )
            StoryCardStyle.MINIMAL_PILL -> drawMinimalBottomPill(
                canvas, w, h, track, elapsedMs, accentColor, artworkBitmap,
            )
        }
    }

    private fun drawGlassCardSticker(
        canvas: Canvas,
        w: Float,
        h: Float,
        track: Track,
        elapsedMs: Long,
        progress: Float,
        accentColor: Int,
        artworkBitmap: Bitmap?,
    ) {
        val cardW = w * 0.84f
        val cardH = 196f
        val left = (w - cardW) * 0.5f
        val top = h * 0.115f
        val rect = RectF(left, top, left + cardW, top + cardH)

        // Frosted dark glass fill
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 14, 16, 28)
        }
        canvas.drawRoundRect(rect, 34f, 34f, fillPaint)

        // Specular border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(72, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, 34f, 34f, borderPaint)

        // Artwork square
        val artSize = 132f
        val artLeft = left + 26f
        val artTop = top + (cardH - artSize) * 0.5f
        drawRoundedBitmap(
            canvas = canvas,
            bitmap = artworkBitmap,
            rect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize),
            radius = 22f,
            fallbackColor = accentColor,
        )

        // Title & Artist
        val textLeft = artLeft + artSize + 24f
        val textRight = rect.right - 26f
        val textMaxW = (textRight - textLeft).coerceAtLeast(80f)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 31f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 255, 255, 255)
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val titleText = ellipsize(track.title, titlePaint, textMaxW)
        val artistText = ellipsize(track.artist, artistPaint, textMaxW)
        canvas.drawText(titleText, textLeft, top + 72f, titlePaint)
        canvas.drawText(artistText, textLeft, top + 107f, artistPaint)

        // Mini waveform bars + progress bar
        drawAudioWaveformBars(
            canvas = canvas,
            startX = textLeft,
            centerY = top + 146f,
            barCount = 12,
            barWidth = 6f,
            gap = 7f,
            maxBarHeight = 24f,
            elapsedMs = elapsedMs,
            color = accentColor,
        )

        // Progress bar at card bottom
        val barTop = top + cardH - 14f
        val barLeft = left + 26f
        val barRight = rect.right - 26f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 255, 255) }
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + 5f), 4f, 4f, trackPaint)
        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val activeW = (barRight - barLeft) * progress
        canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + activeW, barTop + 5f), 4f, 4f, activePaint)
    }

    private fun drawVinylSticker(
        canvas: Canvas,
        w: Float,
        h: Float,
        track: Track,
        elapsedMs: Long,
        accentColor: Int,
        artworkBitmap: Bitmap?,
    ) {
        val cx = w * 0.5f
        val cy = h * 0.24f
        val outerR = 132f

        val angleDeg = (elapsedMs % 6000L) / 6000f * 360f
        canvas.save()
        canvas.rotate(angleDeg, cx, cy)

        // Outer vinyl disc
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                outerR,
                intArrayOf(0xFF222533.toInt(), 0xFF0B0C12.toInt(), 0xFF1A1D28.toInt()),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, outerR, discPaint)

        // Vinyl grooves
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(40, 255, 255, 255)
        }
        for (r in listOf(78f, 92f, 106f, 120f)) {
            canvas.drawCircle(cx, cy, r, groovePaint)
        }

        // Center circular album artwork
        val artR = 64f
        drawCircularBitmap(canvas, artworkBitmap, cx, cy, artR, accentColor)

        // Center spindle hole
        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0B10.toInt() }
        canvas.drawCircle(cx, cy, 10f, spindlePaint)
        canvas.restore()

        // Title & artist pill below vinyl
        val pillW = w * 0.74f
        val pillH = 82f
        val pillLeft = (w - pillW) * 0.5f
        val pillTop = cy + outerR + 24f
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(135, 12, 14, 24) }
        canvas.drawRoundRect(pillRect, 41f, 41f, pillPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 27f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(ellipsize(track.title, titlePaint, pillW - 44f), cx, pillTop + 36f, titlePaint)
        canvas.drawText(ellipsize(track.artist, artistPaint, pillW - 44f), cx, pillTop + 64f, artistPaint)
    }

    private fun drawTopHeaderBadge(
        canvas: Canvas,
        w: Float,
        h: Float,
        track: Track,
        elapsedMs: Long,
        accentColor: Int,
        artworkBitmap: Bitmap?,
    ) {
        val pillW = w * 0.78f
        val pillH = 92f
        val left = (w - pillW) * 0.5f
        val top = h * 0.085f
        val rect = RectF(left, top, left + pillW, top + pillH)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 12, 14, 24) }
        canvas.drawRoundRect(rect, 46f, 46f, bgPaint)

        val artSize = 66f
        val artLeft = left + 14f
        val artTop = top + (pillH - artSize) * 0.5f
        drawRoundedBitmap(
            canvas,
            artworkBitmap,
            RectF(artLeft, artTop, artLeft + artSize, artTop + artSize),
            radius = 33f,
            fallbackColor = accentColor,
        )

        val textLeft = artLeft + artSize + 18f
        val maxW = (rect.right - textLeft - 76f).coerceAtLeast(80f)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
            textSize = 20f
        }
        canvas.drawText(ellipsize(track.title, titlePaint, maxW), textLeft, top + 40f, titlePaint)
        canvas.drawText(ellipsize(track.artist, artistPaint, maxW), textLeft, top + 68f, artistPaint)

        drawAudioWaveformBars(
            canvas = canvas,
            startX = rect.right - 64f,
            centerY = top + pillH * 0.5f,
            barCount = 4,
            barWidth = 6f,
            gap = 6f,
            maxBarHeight = 26f,
            elapsedMs = elapsedMs,
            color = accentColor,
        )
    }

    private fun drawMinimalBottomPill(
        canvas: Canvas,
        w: Float,
        h: Float,
        track: Track,
        elapsedMs: Long,
        accentColor: Int,
        artworkBitmap: Bitmap?,
    ) {
        val pillW = w * 0.80f
        val pillH = 92f
        val left = (w - pillW) * 0.5f
        val top = h * 0.815f
        val rect = RectF(left, top, left + pillW, top + pillH)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(165, 10, 12, 20) }
        canvas.drawRoundRect(rect, 26f, 26f, bgPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(65, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, 26f, 26f, borderPaint)

        val artSize = 64f
        val artLeft = left + 14f
        val artTop = top + (pillH - artSize) * 0.5f
        drawRoundedBitmap(
            canvas,
            artworkBitmap,
            RectF(artLeft, artTop, artLeft + artSize, artTop + artSize),
            radius = 16f,
            fallbackColor = accentColor,
        )

        val textLeft = artLeft + artSize + 18f
        val maxW = (rect.right - textLeft - 72f).coerceAtLeast(80f)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
            textSize = 20f
        }
        canvas.drawText(ellipsize(track.title, titlePaint, maxW), textLeft, top + 40f, titlePaint)
        canvas.drawText(ellipsize(track.artist, artistPaint, maxW), textLeft, top + 68f, artistPaint)

        drawAudioWaveformBars(
            canvas = canvas,
            startX = rect.right - 60f,
            centerY = top + pillH * 0.5f,
            barCount = 4,
            barWidth = 6f,
            gap = 6f,
            maxBarHeight = 26f,
            elapsedMs = elapsedMs,
            color = accentColor,
        )
    }

    private fun drawAnimatedLyrics(
        canvas: Canvas,
        w: Float,
        h: Float,
        elapsedMs: Long,
        clipDurationMs: Long,
        accentColor: Int,
        cardStyle: StoryCardStyle,
        animation: StoryLyricAnimation,
        lines: List<StoryTimedLine>,
    ) {
        // Locate active line index
        var activeIdx = 0
        for (i in lines.indices) {
            if (lines[i].offsetMs <= elapsedMs) {
                activeIdx = i
            } else {
                break
            }
        }
        val activeLine = lines[activeIdx]
        val lineStart = activeLine.offsetMs
        val lineEnd = if (activeIdx + 1 < lines.size) {
            lines[activeIdx + 1].offsetMs
        } else {
            clipDurationMs
        }.coerceAtLeast(lineStart + 1200L)

        val lineProgress = ((elapsedMs - lineStart).toFloat() / (lineEnd - lineStart).toFloat())
            .coerceIn(0f, 1f)

        val centerY = when (cardStyle) {
            StoryCardStyle.GLASS_CARD -> h * 0.56f
            StoryCardStyle.VINYL_DISC -> h * 0.65f
            StoryCardStyle.LYRICS_FOCUS -> h * 0.48f
            StoryCardStyle.MINIMAL_PILL -> h * 0.50f
        }
        val maxTextW = (w * 0.84f).toInt()

        when (animation) {
            StoryLyricAnimation.KINETIC_SLIDE -> drawKineticSlideLyrics(
                canvas, w, centerY, maxTextW, lines, activeIdx, lineProgress, accentColor,
            )
            StoryLyricAnimation.KARAOKE_GLOW -> drawKaraokeGlowLyrics(
                canvas, w, centerY, maxTextW, activeLine.text, lines.getOrNull(activeIdx + 1)?.text, lineProgress, accentColor,
            )
            StoryLyricAnimation.TYPEWRITER -> drawTypewriterLyrics(
                canvas, w, centerY, maxTextW, activeLine.text, lineProgress, elapsedMs, accentColor,
            )
            StoryLyricAnimation.NEON_POP -> drawNeonPopLyrics(
                canvas, w, centerY, maxTextW, activeLine.text, lineProgress, accentColor,
            )
            StoryLyricAnimation.MINIMAL_FADE -> drawMinimalEditorialLyrics(
                canvas, w, centerY, maxTextW, activeLine.text, lineProgress, accentColor,
            )
        }
    }

    private fun drawKineticSlideLyrics(
        canvas: Canvas,
        w: Float,
        centerY: Float,
        maxTextW: Int,
        lines: List<StoryTimedLine>,
        activeIdx: Int,
        lineProgress: Float,
        accentColor: Int,
    ) {
        val enterEase = 1f - (1f - min(1f, lineProgress * 3.8f)).pow(3)
        val slideY = (1f - enterEase) * 44f
        val alpha = (enterEase * 255).toInt().coerceIn(0, 255)

        // Previous line faint above
        lines.getOrNull(activeIdx - 1)?.let { prev ->
            drawCenteredMultilineText(
                canvas = canvas,
                text = prev.text,
                centerX = w * 0.5f,
                centerY = centerY - 135f - enterEase * 12f,
                maxWidth = maxTextW,
                textSize = 30f,
                color = Color.argb(90, 255, 255, 255),
                bold = false,
            )
        }

        // Active line bold & crisp
        drawCenteredMultilineText(
            canvas = canvas,
            text = lines[activeIdx].text,
            centerX = w * 0.5f,
            centerY = centerY + slideY,
            maxWidth = maxTextW,
            textSize = 46f,
            color = Color.argb(alpha, 255, 255, 255),
            bold = true,
            shadowColor = applyAlpha(accentColor, 0.55f),
            shadowRadius = 18f,
        )

        // Next line preview below
        lines.getOrNull(activeIdx + 1)?.let { next ->
            drawCenteredMultilineText(
                canvas = canvas,
                text = next.text,
                centerX = w * 0.5f,
                centerY = centerY + 138f,
                maxWidth = maxTextW,
                textSize = 30f,
                color = Color.argb(105, 255, 255, 255),
                bold = false,
            )
        }
    }

    private fun drawKaraokeGlowLyrics(
        canvas: Canvas,
        w: Float,
        centerY: Float,
        maxTextW: Int,
        text: String,
        nextText: String?,
        lineProgress: Float,
        accentColor: Int,
    ) {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return

        val highlightedWordCount = ((words.size) * (lineProgress * 1.15f)).toInt().coerceIn(1, words.size)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 46f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(16f, 0f, 4f, applyAlpha(accentColor, 0.55f))
        }

        // Wrap words into visual rows so we can color each word progressively
        val rows = mutableListOf<MutableList<Pair<String, Boolean>>>()
        var currentRow = mutableListOf<Pair<String, Boolean>>()
        var currentRowWidth = 0f
        val spaceW = textPaint.measureText(" ")

        words.forEachIndexed { idx, word ->
            val wordW = textPaint.measureText(word)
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

        val lineHeight = 62f
        val totalH = rows.size * lineHeight
        var y = centerY - totalH * 0.5f + 44f

        rows.forEach { row ->
            val rowStr = row.joinToString(" ") { it.first }
            val rowW = textPaint.measureText(rowStr)
            var x = (w - rowW) * 0.5f
            row.forEach { (word, isLit) ->
                textPaint.color = if (isLit) Color.WHITE else Color.argb(115, 255, 255, 255)
                if (isLit) {
                    textPaint.setShadowLayer(20f, 0f, 0f, applyAlpha(accentColor, 0.85f))
                } else {
                    textPaint.clearShadowLayer()
                }
                canvas.drawText(word, x, y, textPaint)
                x += textPaint.measureText(word) + spaceW
            }
            y += lineHeight
        }

        // Sweeping karaoke underline bar
        val barW = w * 0.44f
        val barLeft = (w - barW) * 0.5f
        val barY = centerY + totalH * 0.5f + 24f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) }
        canvas.drawRoundRect(RectF(barLeft, barY, barLeft + barW, barY + 6f), 4f, 4f, trackPaint)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawRoundRect(RectF(barLeft, barY, barLeft + barW * lineProgress, barY + 6f), 4f, 4f, fillPaint)

        if (!nextText.isNullOrBlank()) {
            drawCenteredMultilineText(
                canvas = canvas,
                text = nextText,
                centerX = w * 0.5f,
                centerY = barY + 58f,
                maxWidth = maxTextW,
                textSize = 27f,
                color = Color.argb(95, 255, 255, 255),
                bold = false,
            )
        }
    }

    private fun drawTypewriterLyrics(
        canvas: Canvas,
        w: Float,
        centerY: Float,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
        elapsedMs: Long,
        accentColor: Int,
    ) {
        val revealFrac = (lineProgress / 0.68f).coerceIn(0f, 1f)
        val charsToShow = (text.length * revealFrac).toInt().coerceIn(1, text.length.coerceAtLeast(1))
        val cursorVisible = ((elapsedMs / 360L) % 2L) == 0L
        val display = text.take(charsToShow) + if (cursorVisible) "▍" else ""

        // Translucent dark terminal-style pill backdrop
        val pillW = w * 0.88f
        val pillH = 210f
        val rect = RectF((w - pillW) * 0.5f, centerY - pillH * 0.5f, (w + pillW) * 0.5f, centerY + pillH * 0.5f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(128, 8, 10, 18) }
        canvas.drawRoundRect(rect, 28f, 28f, bgPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = applyAlpha(accentColor, 0.55f)
        }
        canvas.drawRoundRect(rect, 28f, 28f, borderPaint)

        drawCenteredMultilineText(
            canvas = canvas,
            text = display,
            centerX = w * 0.5f,
            centerY = centerY,
            maxWidth = maxTextW - 32,
            textSize = 40f,
            color = Color.WHITE,
            bold = true,
            monospace = true,
            shadowColor = applyAlpha(accentColor, 0.50f),
            shadowRadius = 12f,
        )
    }

    private fun drawNeonPopLyrics(
        canvas: Canvas,
        w: Float,
        centerY: Float,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
        accentColor: Int,
    ) {
        val t = min(1f, lineProgress * 4.5f)
        val popScale = when {
            t < 0.65f -> 0.78f + (t / 0.65f) * 0.30f
            else -> 1.08f - ((t - 0.65f) / 0.35f) * 0.08f
        }
        val alpha = (min(1f, lineProgress * 5f) * 255).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.scale(popScale, popScale, w * 0.5f, centerY)
        drawCenteredMultilineText(
            canvas = canvas,
            text = text,
            centerX = w * 0.5f,
            centerY = centerY,
            maxWidth = maxTextW,
            textSize = 50f,
            color = Color.argb(alpha, 255, 255, 255),
            bold = true,
            shadowColor = accentColor,
            shadowRadius = 28f,
        )
        canvas.restore()
    }

    private fun drawMinimalEditorialLyrics(
        canvas: Canvas,
        w: Float,
        centerY: Float,
        maxTextW: Int,
        text: String,
        lineProgress: Float,
        accentColor: Int,
    ) {
        val fadeIn = min(1f, lineProgress * 3.5f)
        val fadeOut = if (lineProgress > 0.85f) (1f - (lineProgress - 0.85f) / 0.15f).coerceIn(0f, 1f) else 1f
        val alpha = (fadeIn * fadeOut * 255).toInt().coerceIn(0, 255)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = applyAlpha(accentColor, (alpha / 255f) * 0.85f)
            strokeWidth = 3f
        }
        val ruleHalf = 48f
        canvas.drawLine(w * 0.5f - ruleHalf, centerY - 115f, w * 0.5f + ruleHalf, centerY - 115f, linePaint)
        canvas.drawLine(w * 0.5f - ruleHalf, centerY + 115f, w * 0.5f + ruleHalf, centerY + 115f, linePaint)

        drawCenteredMultilineText(
            canvas = canvas,
            text = text,
            centerX = w * 0.5f,
            centerY = centerY,
            maxWidth = maxTextW,
            textSize = 42f,
            color = Color.argb(alpha, 250, 250, 255),
            bold = false,
            serif = true,
            shadowColor = Color.argb(140, 0, 0, 0),
            shadowRadius = 10f,
        )
    }

    private fun drawCenteredMultilineText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        maxWidth: Int,
        textSize: Float,
        color: Int,
        bold: Boolean,
        monospace: Boolean = false,
        serif: Boolean = false,
        shadowColor: Int = Color.TRANSPARENT,
        shadowRadius: Float = 0f,
    ) {
        val family = when {
            monospace -> Typeface.MONOSPACE
            serif -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            this.typeface = Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
            if (shadowRadius > 0f && shadowColor != Color.TRANSPARENT) {
                setShadowLayer(shadowRadius, 0f, 4f, shadowColor)
            }
        }
        val safeW = maxWidth.coerceAtLeast(100)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, safeW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(10f, 1.0f)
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
        startX: Float,
        centerY: Float,
        barCount: Int,
        barWidth: Float,
        gap: Float,
        maxBarHeight: Float,
        elapsedMs: Long,
        color: Int,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val phase = elapsedMs / 160f
        for (i in 0 until barCount) {
            val wave = (sin(phase + i * 0.85f) * 0.5f + 0.5f) * 0.72f +
                (cos(phase * 1.4f - i * 0.5f) * 0.5f + 0.5f) * 0.28f
            val h = (maxBarHeight * (0.28f + wave * 0.72f)).coerceAtLeast(6f)
            val x = startX + i * (barWidth + gap)
            canvas.drawRoundRect(
                RectF(x, centerY - h * 0.5f, x + barWidth, centerY + h * 0.5f),
                barWidth * 0.5f,
                barWidth * 0.5f,
                paint,
            )
        }
    }

    private fun drawBottomWatermark(canvas: Canvas, w: Float, h: Float, accentColor: Int) {
        val text = "♪ JH Music Story"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            textSize = 22f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val pillW = paint.measureText(text) + 46f
        val pillH = 44f
        val left = (w - pillW) * 0.5f
        val top = h - 76f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(115, 10, 12, 22) }
        canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), 22f, 22f, bg)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = applyAlpha(accentColor, 0.55f)
        }
        canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), 22f, 22f, border)
        canvas.drawText(text, w * 0.5f, top + 29f, paint)
    }

    private fun drawRoundedBitmap(
        canvas: Canvas,
        bitmap: Bitmap?,
        rect: RectF,
        radius: Float,
        fallbackColor: Int,
    ) {
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)
        if (bitmap != null && !bitmap.isRecycled) {
            val scale = max(rect.width() / bitmap.width.coerceAtLeast(1), rect.height() / bitmap.height.coerceAtLeast(1))
            val dx = rect.left + (rect.width() - bitmap.width * scale) * 0.5f
            val dy = rect.top + (rect.height() - bitmap.height * scale) * 0.5f
            val m = Matrix().apply {
                postScale(scale, scale)
                postTranslate(dx, dy)
            }
            canvas.drawBitmap(bitmap, m, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawRect(rect, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fallbackColor })
        }
        canvas.restore()
    }

    private fun drawCircularBitmap(
        canvas: Canvas,
        bitmap: Bitmap?,
        cx: Float,
        cy: Float,
        radius: Float,
        fallbackColor: Int,
    ) {
        val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        drawRoundedBitmap(canvas, bitmap, rect, radius, fallbackColor)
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
