package com.example.ui.util

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurfaceHigh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class DynamicAlbumColors(
    val topGlow: Color = AmethystContainer,
    val midTone: Color = ObsidianSurfaceHigh,
    val bottomCanvas: Color = ObsidianCanvas,
    val accent: Color = CoralPrimary,
)

/**
 * Loads album cover artwork via Coil with software bitmap allocation, extracts dominant and
 * vibrant swatches via AndroidX [Palette], and smoothly animates the resulting colors for the
 * Now Playing screen and Mini-Player.
 */
@Composable
fun rememberDynamicAlbumColors(artworkUrl: String?): DynamicAlbumColors {
    val context = LocalContext.current
    var targetColors by remember { mutableStateOf(DynamicAlbumColors()) }

    LaunchedEffect(artworkUrl) {
        if (artworkUrl.isNullOrBlank()) {
            targetColors = DynamicAlbumColors()
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(256)
                    .build()
                val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val palette = withContext(Dispatchers.Default) {
                    Palette.from(bitmap).maximumColorCount(16).generate()
                }
                val darkVibrant = palette.darkVibrantSwatch?.rgb?.let { Color(it) }
                val darkMuted = palette.darkMutedSwatch?.rgb?.let { Color(it) }
                val vibrant = palette.vibrantSwatch?.rgb?.let { Color(it) }
                val dominant = palette.dominantSwatch?.rgb?.let { Color(it) }

                val rawTop = darkVibrant ?: dominant ?: AmethystContainer
                val rawMid = darkMuted ?: ObsidianSurfaceHigh
                val rawAccent = vibrant ?: CoralPrimary

                DynamicAlbumColors(
                    topGlow = darkenForReadability(rawTop, 0.58f),
                    midTone = darkenForReadability(rawMid, 0.32f),
                    bottomCanvas = ObsidianCanvas,
                    accent = lightenAccent(rawAccent),
                )
            }.getOrNull()
        }
        targetColors = extracted ?: DynamicAlbumColors()
    }

    val topGlow by animateColorAsState(
        targetValue = targetColors.topGlow,
        animationSpec = tween(durationMillis = 750),
        label = "palette_top",
    )
    val midTone by animateColorAsState(
        targetValue = targetColors.midTone,
        animationSpec = tween(durationMillis = 750),
        label = "palette_mid",
    )
    val accent by animateColorAsState(
        targetValue = targetColors.accent,
        animationSpec = tween(durationMillis = 650),
        label = "palette_accent",
    )

    return DynamicAlbumColors(
        topGlow = topGlow,
        midTone = midTone,
        bottomCanvas = ObsidianCanvas,
        accent = accent,
    )
}

private fun darkenForReadability(color: Color, factor: Float): Color {
    return Color(
        red = (color.red * factor).coerceIn(0.04f, 0.52f),
        green = (color.green * factor).coerceIn(0.04f, 0.52f),
        blue = (color.blue * factor).coerceIn(0.06f, 0.58f),
        alpha = 1f,
    )
}

private fun lightenAccent(color: Color): Color {
    val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return if (luminance < 0.35f) {
        Color(
            red = (color.red + 0.35f).coerceAtMost(1f),
            green = (color.green + 0.35f).coerceAtMost(1f),
            blue = (color.blue + 0.35f).coerceAtMost(1f),
            alpha = 1f,
        )
    } else {
        color
    }
}

fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
