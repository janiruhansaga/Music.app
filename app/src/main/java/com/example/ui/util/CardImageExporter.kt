package com.example.ui.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class QuoteCardTheme(
    val displayName: String,
    val startColor: Int,
    val midColor: Int,
    val endColor: Int,
    val accentColor: Int,
    val textColor: Int,
    val subTextColor: Int,
) {
    MIDNIGHT_VIOLET(
        displayName = "Midnight Violet",
        startColor = 0xFF1A103D.toInt(),
        midColor = 0xFF100B24.toInt(),
        endColor = 0xFF0A0D18.toInt(),
        accentColor = 0xFFA855F7.toInt(),
        textColor = 0xFFFFFFFF.toInt(),
        subTextColor = 0xFFC4B5FD.toInt(),
    ),
    EMERALD_NEON(
        displayName = "Emerald Neon",
        startColor = 0xFF062C22.toInt(),
        midColor = 0xFF091B18.toInt(),
        endColor = 0xFF080D11.toInt(),
        accentColor = 0xFF1DB954.toInt(),
        textColor = 0xFFFFFFFF.toInt(),
        subTextColor = 0xFFA7F3D0.toInt(),
    ),
    SUNSET_GOLD(
        displayName = "Sunset Gold",
        startColor = 0xFF4C1D24.toInt(),
        midColor = 0xFF2B1222.toInt(),
        endColor = 0xFF120C18.toInt(),
        accentColor = 0xFFF59E0B.toInt(),
        textColor = 0xFFFFFBEB.toInt(),
        subTextColor = 0xFFFDE68A.toInt(),
    ),
    ROSE_VELVET(
        displayName = "Rose Velvet",
        startColor = 0xFF4A0E2A.toInt(),
        midColor = 0xFF260B1E.toInt(),
        endColor = 0xFF100914.toInt(),
        accentColor = 0xFFF43F5E.toInt(),
        textColor = 0xFFFFFFFF.toInt(),
        subTextColor = 0xFFFECDD3.toInt(),
    ),
    OBSIDIAN_MINIMAL(
        displayName = "Obsidian",
        startColor = 0xFF1E222B.toInt(),
        midColor = 0xFF12151C.toInt(),
        endColor = 0xFF090B0F.toInt(),
        accentColor = 0xFF38BDF8.toInt(),
        textColor = 0xFFF8FAFC.toInt(),
        subTextColor = 0xFF94A3B8.toInt(),
    ),
}

data class WrappedTopItem(
    val title: String,
    val subtitle: String,
    val minutes: Int,
)

/**
 * Renders high-resolution PNG cards for JH Wrapped and Lyrics Quote Card Maker,
 * saving directly to Gallery via MediaStore (zero storage permissions on Android 10+)
 * or sharing to WhatsApp Status / Instagram Story via scoped FileProvider.
 */
object CardImageExporter {

    suspend fun loadArtworkBitmap(context: Context, url: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        runCatching {
            val loader = ImageLoader(context)
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(320, 320)
                .allowHardware(false)
                .build()
            val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
            result.drawable.toBitmap(320, 320, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    fun renderLyricsQuoteCardBitmap(
        lines: List<String>,
        trackTitle: String,
        artistName: String,
        theme: QuoteCardTheme,
        artwork: Bitmap? = null,
    ): Bitmap {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Rich multi-stop gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(theme.startColor, theme.midColor, theme.endColor),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Subtle ambient accent glow orbs
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            alpha = 38
        }
        canvas.drawCircle(width * 0.85f, height * 0.14f, 260f, glowPaint)
        canvas.drawCircle(width * 0.15f, height * 0.88f, 220f, glowPaint)

        // Inner glass card frame
        val cardRect = RectF(72f, 90f, width - 72f, height - 90f)
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(26, 255, 255, 255)
        }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(56, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, 54f, 54f, cardFill)
        canvas.drawRoundRect(cardRect, 54f, 54f, cardStroke)

        // Top song header (Artwork + Title & Artist)
        var headerTextStartX = 132f
        if (artwork != null) {
            val artSize = 148f
            val artRect = RectF(132f, 154f, 132f + artSize, 154f + artSize)
            val saved = canvas.save()
            val clipPath = android.graphics.Path().apply {
                addRoundRect(artRect, 30f, 30f, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            canvas.drawBitmap(artwork, null, artRect, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restoreToCount(saved)
            headerTextStartX = 132f + artSize + 34f
        }

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.textColor
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.subTextColor
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val headerWidth = (width - 132f - headerTextStartX).toInt().coerceAtLeast(300)
        drawEllipsizedText(canvas, trackTitle, headerTextStartX, 208f, headerWidth, titlePaint)
        drawEllipsizedText(canvas, artistName, headerTextStartX, 266f, headerWidth, artistPaint)

        // Decorative opening quote mark
        val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            textSize = 148f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("“", 124f, 465f, quoteMarkPaint)

        // Main selected lyrics lines
        val joinedLyrics = lines.take(4).joinToString("\n\n")
        val lyricSize = when {
            joinedLyrics.length > 180 -> 46f
            joinedLyrics.length > 110 -> 54f
            else -> 62f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.textColor
            textSize = lyricSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val lyricWidth = width - 264
        val staticLayout = StaticLayout.Builder.obtain(
            joinedLyrics, 0, joinedLyrics.length, lyricPaint, lyricWidth,
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(14f, 1.0f)
            .setMaxLines(12)
            .build()

        canvas.save()
        canvas.translate(132f, 495f)
        staticLayout.draw(canvas)
        canvas.restore()

        // Bottom accent bar & JH Music branding pill
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(132f, height - 220f, 250f, height - 220f, dividerPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.subTextColor
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("JH MUSIC  •  LYRICS CARD", 132f, height - 156f, brandPaint)

        return bitmap
    }

    fun renderWrappedStoryCardBitmap(
        periodLabel: String,
        totalMinutes: Int,
        totalPlays: Int,
        uniqueArtists: Int,
        topSongs: List<WrappedTopItem>,
        topArtists: List<WrappedTopItem>,
    ): Bitmap {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Vibrant dark gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xFF0E1B2A.toInt(), 0xFF141129.toInt(), 0xFF090B10.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val orbGreen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 29, 185, 84) }
        val orbPurple = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(52, 168, 85, 247) }
        canvas.drawCircle(920f, 220f, 300f, orbPurple)
        canvas.drawCircle(160f, 1640f, 280f, orbGreen)

        // Header badge
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1DB954.toInt()
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.12f
        }
        canvas.drawText("JH WRAPPED  •  ${periodLabel.uppercase()}", 88f, 158f, badgePaint)

        // Big Hero Stat
        val hours = totalMinutes / 60
        val remMins = totalMinutes % 60
        val heroTimeText = if (hours > 0) "${hours}h ${remMins}m" else "${remMins} mins"
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 112f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(heroTimeText, 88f, 300f, heroPaint)

        val subHeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB8C4D8.toInt()
            textSize = 38f
        }
        canvas.drawText(
            "$totalPlays listening sessions  •  $uniqueArtists artists discovered",
            88f,
            368f,
            subHeroPaint,
        )

        // Card helper
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, 255, 255, 255) }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(45, 255, 255, 255)
        }
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA7F3D0.toInt()
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            textSize = 30f
        }
        val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1DB954.toInt()
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        // Top Songs Card
        val songsCard = RectF(72f, 440f, width - 72f, 1110f)
        canvas.drawRoundRect(songsCard, 44f, 44f, cardFill)
        canvas.drawRoundRect(songsCard, 44f, 44f, cardStroke)
        canvas.drawText("TOP SONGS", 118f, 518f, sectionTitlePaint)

        var y = 592f
        topSongs.take(5).forEachIndexed { idx, song ->
            canvas.drawText("#${idx + 1}", 118f, y, rankPaint)
            drawEllipsizedText(canvas, song.title, 206f, y, 680, itemTitlePaint)
            drawEllipsizedText(canvas, "${song.subtitle}  •  ${song.minutes} min", 206f, y + 40f, 680, itemSubPaint)
            y += 104f
        }

        // Top Artists Card
        val artistsCard = RectF(72f, 1160f, width - 72f, 1730f)
        canvas.drawRoundRect(artistsCard, 44f, 44f, cardFill)
        canvas.drawRoundRect(artistsCard, 44f, 44f, cardStroke)
        canvas.drawText("TOP ARTISTS", 118f, 1238f, sectionTitlePaint)

        val maxArtistMins = (topArtists.maxOfOrNull { it.minutes } ?: 1).coerceAtLeast(1)
        val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 255, 255, 255) }
        val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                118f, 0f, width - 118f, 0f,
                0xFF1DB954.toInt(), 0xFFA855F7.toInt(),
                Shader.TileMode.CLAMP,
            )
        }

        var ay = 1315f
        topArtists.take(4).forEachIndexed { idx, artist ->
            drawEllipsizedText(canvas, "${idx + 1}. ${artist.title}", 118f, ay, 660, itemTitlePaint)
            canvas.drawText("${artist.minutes}m", width - 220f, ay, itemSubPaint)
            val barRect = RectF(118f, ay + 20f, width - 118f, ay + 40f)
            canvas.drawRoundRect(barRect, 10f, 10f, barBgPaint)
            val fillWidth = ((width - 236f) * (artist.minutes.toFloat() / maxArtistMins.toFloat())).coerceAtLeast(36f)
            canvas.drawRoundRect(RectF(118f, ay + 20f, 118f + fillWidth, ay + 40f), 10f, 10f, barFillPaint)
            ay += 98f
        }

        // Footer watermark
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("JH MUSIC  •  YOUR SOUND STORY", 88f, 1836f, footerPaint)

        return bitmap
    }

    suspend fun saveBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = "${displayName.replace(Regex("[^a-zA-Z0-9_-]"), "_")}_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JH Music")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 98, stream)
            } ?: return@runCatching false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun shareBitmapCard(
        context: Context,
        bitmap: Bitmap,
        fileNamePrefix: String,
        shareTitle: String,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
            // Clean older cached share cards to avoid unbounded cache growth
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
            val outFile = File(dir, "${fileNamePrefix}_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 96, stream)
            }
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, shareTitle)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, shareTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
            true
        }.getOrDefault(false)
    }

    private fun drawEllipsizedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidthPx: Int,
        paint: TextPaint,
    ) {
        val ellipsized = android.text.TextUtils.ellipsize(
            text,
            paint,
            maxWidthPx.toFloat(),
            android.text.TextUtils.TruncateAt.END,
        )
        canvas.drawText(ellipsized, 0, ellipsized.length, x, y, paint)
    }
}
