package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs

/**
 * Normalizes remote artwork & thumbnail URLs so images ALWAYS preserve their true native
 * aspect ratio at crisp resolution instead of being stretched by Google FIFE (`w544-h544`
 * without a crop flag stretches 16:9 YouTube Music video thumbnails vertically into 1:1).
 *
 * Also auto-heals previously cached `w544-h544` URLs stored in Room/Firestore so existing
 * Favorites, Playlists, Downloads, and History items immediately look sharp and unstretched.
 */
object ArtworkUrlNormalizer {

    private val FIFE_HOSTS = listOf(
        "googleusercontent.com",
        "ggpht.com",
    )

    private val FIFE_STRIP_TOKEN_REGEX = Regex("^(?:[whs]\\d+|s|c|p|n)$", RegexOption.IGNORE_CASE)

    fun normalize(url: String?, maxDimension: Int = 720): String? {
        val trimmed = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lower = trimmed.lowercase()

        // Preserve local content:// / file:// URIs untouched
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return trimmed
        }

        if (FIFE_HOSTS.any { lower.contains(it) }) {
            return normalizeGoogleFifeUrl(trimmed, maxDimension)
        }

        return trimmed
    }

    private fun normalizeGoogleFifeUrl(url: String, maxDimension: Int): String {
        val queryIdx = url.indexOf('?')
        val pathPart = if (queryIdx >= 0) url.substring(0, queryIdx) else url
        val queryPart = if (queryIdx >= 0) url.substring(queryIdx) else ""

        val lastSlash = pathPart.lastIndexOf('/')
        val eqIdx = pathPart.indexOf('=', startIndex = (lastSlash + 1).coerceAtLeast(0))
        if (eqIdx <= lastSlash) {
            return url
        }

        val base = pathPart.substring(0, eqIdx)
        val rawParams = pathPart.substring(eqIdx + 1)
        if (rawParams.isBlank()) return url

        // Remove non-proportional w/h/s stretch parameters while keeping quality & format hints
        val preserved = rawParams
            .split('-')
            .filter { token -> token.isNotBlank() && !FIFE_STRIP_TOKEN_REGEX.matches(token) }

        val normalizedParams = buildString {
            append("s")
            append(maxDimension.coerceIn(256, 1600))
            if (preserved.isNotEmpty()) {
                append('-')
                append(preserved.joinToString("-"))
            }
        }

        return "$base=$normalizedParams$queryPart"
    }
}

/**
 * Lightweight Coil [Transformation] that detects and trims symmetric black letterbox or
 * pillarbox bars baked into YouTube 4:3 thumbnails (such as `i.ytimg.com/.../hqdefault.jpg`)
 * so artworks fill their rounded frames edge-to-edge cleanly without black borders or distortion.
 *
 * Only trims when BOTH opposing edges (top+bottom or left+right) are uniformly near-black and
 * roughly symmetric, ensuring dark-themed album covers are never accidentally cropped.
 */
object SmartArtworkTrimTransformation : Transformation {

    override val cacheKey: String = "jh_smart_artwork_trim_v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = runCatching {
        val w = input.width
        val h = input.height
        if (w < 64 || h < 64 || input.isRecycled || input.config == Bitmap.Config.HARDWARE) {
            return@runCatching input
        }

        // 1. Detect symmetric horizontal black bars (top & bottom)
        val maxVerticalTrim = (h * 0.21f).toInt()
        val minVerticalBar = (h * 0.04f).toInt().coerceAtLeast(4)
        val topBar = scanDarkHorizontalEdge(input, fromTop = true, maxScan = maxVerticalTrim)
        val bottomBar = scanDarkHorizontalEdge(input, fromTop = false, maxScan = maxVerticalTrim)

        var cropTop = 0
        var cropBottom = h
        if (topBar >= minVerticalBar && bottomBar >= minVerticalBar) {
            val symmetryTolerance = (h * 0.055f).toInt().coerceAtLeast(8)
            if (abs(topBar - bottomBar) <= symmetryTolerance) {
                val shave = 2
                val safeTop = (topBar + shave).coerceAtMost(maxVerticalTrim)
                val safeBottom = (h - bottomBar - shave).coerceAtLeast(h - maxVerticalTrim)
                if (safeBottom - safeTop >= (h * 0.54f).toInt()) {
                    cropTop = safeTop
                    cropBottom = safeBottom
                }
            }
        }

        // 2. Detect symmetric vertical black bars (left & right)
        val maxHorizontalTrim = (w * 0.22f).toInt()
        val minHorizontalBar = (w * 0.04f).toInt().coerceAtLeast(4)
        val leftBar = scanDarkVerticalEdge(
            bitmap = input,
            fromLeft = true,
            top = cropTop,
            bottom = cropBottom,
            maxScan = maxHorizontalTrim,
        )
        val rightBar = scanDarkVerticalEdge(
            bitmap = input,
            fromLeft = false,
            top = cropTop,
            bottom = cropBottom,
            maxScan = maxHorizontalTrim,
        )

        var cropLeft = 0
        var cropRight = w
        if (leftBar >= minHorizontalBar && rightBar >= minHorizontalBar) {
            val symmetryTolerance = (w * 0.055f).toInt().coerceAtLeast(8)
            if (abs(leftBar - rightBar) <= symmetryTolerance) {
                val shave = 2
                val safeLeft = (leftBar + shave).coerceAtMost(maxHorizontalTrim)
                val safeRight = (w - rightBar - shave).coerceAtLeast(w - maxHorizontalTrim)
                if (safeRight - safeLeft >= (w * 0.50f).toInt()) {
                    cropLeft = safeLeft
                    cropRight = safeRight
                }
            }
        }

        val outW = (cropRight - cropLeft).coerceAtLeast(1)
        val outH = (cropBottom - cropTop).coerceAtLeast(1)
        if (cropLeft == 0 && cropTop == 0 && outW == w && outH == h) {
            return@runCatching input
        }

        Bitmap.createBitmap(input, cropLeft, cropTop, outW, outH)
    }.getOrDefault(input)

    private fun scanDarkHorizontalEdge(
        bitmap: Bitmap,
        fromTop: Boolean,
        maxScan: Int,
    ): Int {
        val w = bitmap.width
        val h = bitmap.height
        val sampleCount = 16
        val startX = (w * 0.10f).toInt()
        val endX = (w * 0.90f).toInt().coerceAtLeast(startX + 1)
        val stepX = ((endX - startX) / sampleCount).coerceAtLeast(1)

        var barThickness = 0
        for (offset in 0 until maxScan) {
            val y = if (fromTop) offset else (h - 1 - offset)
            if (!isDarkRow(bitmap, y, startX, endX, stepX)) {
                break
            }
            barThickness = offset + 1
        }
        return barThickness
    }

    private fun scanDarkVerticalEdge(
        bitmap: Bitmap,
        fromLeft: Boolean,
        top: Int,
        bottom: Int,
        maxScan: Int,
    ): Int {
        val w = bitmap.width
        val spanH = (bottom - top).coerceAtLeast(1)
        val sampleCount = 16
        val startY = top + (spanH * 0.10f).toInt()
        val endY = (bottom - (spanH * 0.10f).toInt()).coerceAtLeast(startY + 1)
        val stepY = ((endY - startY) / sampleCount).coerceAtLeast(1)

        var barThickness = 0
        for (offset in 0 until maxScan) {
            val x = if (fromLeft) offset else (w - 1 - offset)
            if (!isDarkColumn(bitmap, x, startY, endY, stepY)) {
                break
            }
            barThickness = offset + 1
        }
        return barThickness
    }

    private fun isDarkRow(bitmap: Bitmap, y: Int, startX: Int, endX: Int, stepX: Int): Boolean {
        var total = 0
        var darkCount = 0
        var lumaSum = 0
        var x = startX
        while (x < endX) {
            val pixel = bitmap.getPixel(x, y)
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            lumaSum += luma
            if (r <= 24 && g <= 24 && b <= 24) {
                darkCount++
            }
            total++
            x += stepX
        }
        if (total == 0) return false
        val avgLuma = lumaSum / total
        return avgLuma <= 15 && darkCount >= (total * 0.90f).toInt()
    }

    private fun isDarkColumn(bitmap: Bitmap, x: Int, startY: Int, endY: Int, stepY: Int): Boolean {
        var total = 0
        var darkCount = 0
        var lumaSum = 0
        var y = startY
        while (y < endY) {
            val pixel = bitmap.getPixel(x, y)
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            lumaSum += luma
            if (r <= 24 && g <= 24 && b <= 24) {
                darkCount++
            }
            total++
            y += stepY
        }
        if (total == 0) return false
        val avgLuma = lumaSum / total
        return avgLuma <= 15 && darkCount >= (total * 0.90f).toInt()
    }
}
