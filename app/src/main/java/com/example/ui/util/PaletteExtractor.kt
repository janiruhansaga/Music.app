package com.example.ui.util

import android.graphics.Color as AndroidColor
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurfaceHigh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Immutable
data class DynamicAlbumColors(
    val topGlow: Color = AmethystContainer,
    val midTone: Color = ObsidianSurfaceHigh,
    val bottomCanvas: Color = ObsidianCanvas,
    val accent: Color = CoralPrimary,
    val secondaryAccent: Color = Color(0xFF9C6BFF),
    val highlight: Color = Color(0xFFFFC1B6),
)

/**
 * Loads album cover artwork via Coil with software bitmap allocation, extracts dominant,
 * primary vibrant, secondary distinct, and highlight swatches via AndroidX [Palette], and
 * smoothly animates the resulting multi-color artwork palette for Now Playing, Mini-Player,
 * and live beat animations.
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
                val normalizedUrl = com.example.util.ArtworkUrlNormalizer.normalize(artworkUrl, maxDimension = 544)
                val request = ImageRequest.Builder(context)
                    .data(normalizedUrl)
                    .transformations(com.example.util.SmartArtworkTrimTransformation)
                    .allowHardware(false)
                    .size(256)
                    .build()
                val result = context.imageLoader.execute(request) as? SuccessResult
                    ?: return@runCatching null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                val palette = withContext(Dispatchers.Default) {
                    Palette.from(bitmap).maximumColorCount(24).generate()
                }

                // Rank all available swatches by saturation * log-ish population so colorful artworks never miss
                val bestColorfulSwatch = palette.swatches
                    .filter { swatch ->
                        val hsl = swatch.hsl
                        hsl[1] >= 0.18f && hsl[2] in 0.14f..0.88f
                    }
                    .maxByOrNull { swatch ->
                        val hsl = swatch.hsl
                        hsl[1] * 2.2f + (swatch.population.toFloat().coerceAtMost(8_000f) / 8_000f)
                    }

                val darkVibrant = palette.darkVibrantSwatch?.rgb?.let { Color(it) }
                val darkMuted = palette.darkMutedSwatch?.rgb?.let { Color(it) }
                val vibrant = palette.vibrantSwatch?.rgb?.let { Color(it) }
                val lightVibrant = palette.lightVibrantSwatch?.rgb?.let { Color(it) }
                val muted = palette.mutedSwatch?.rgb?.let { Color(it) }
                val dominant = palette.dominantSwatch?.rgb?.let { Color(it) }
                val bestColorful = bestColorfulSwatch?.rgb?.let { Color(it) }

                val rawTop = darkVibrant ?: dominant ?: bestColorful ?: AmethystContainer
                val rawMid = darkMuted ?: muted ?: ObsidianSurfaceHigh
                val rawPrimaryAccent = vibrant
                    ?: bestColorful
                    ?: lightVibrant
                    ?: dominant
                    ?: muted
                    ?: CoralPrimary

                val primaryHue = colorHue(rawPrimaryAccent)

                // Pick a distinct secondary color directly from the same album art if one exists
                val distinctSecondSwatch = palette.swatches
                    .filter { swatch ->
                        val hsl = swatch.hsl
                        val hueDiff = circularHueDistance(hsl[0], primaryHue)
                        hueDiff >= 28f && hsl[1] >= 0.20f && hsl[2] in 0.18f..0.86f
                    }
                    .maxByOrNull { swatch ->
                        val hsl = swatch.hsl
                        val hueDiff = circularHueDistance(hsl[0], primaryHue)
                        hsl[1] * 2.0f + (hueDiff / 180f) * 0.6f +
                            (swatch.population.toFloat().coerceAtMost(5_000f) / 10_000f)
                    }

                val vividAccent = boostVividArtworkColor(rawPrimaryAccent, minSat = 0.62f, minVal = 0.78f)
                val rawSecondary = distinctSecondSwatch?.rgb?.let { Color(it) }
                    ?: lightVibrant?.takeIf { circularHueDistance(colorHue(it), primaryHue) >= 22f }
                    ?: shiftHueHarmonious(vividAccent, deltaDegrees = 36f)
                val vividSecondary = boostVividArtworkColor(rawSecondary, minSat = 0.58f, minVal = 0.74f)

                val rawHighlight = lightVibrant ?: vividAccent
                val vividHighlight = makeLuminousHighlight(rawHighlight)

                DynamicAlbumColors(
                    topGlow = darkenForReadability(rawTop, 0.58f),
                    midTone = darkenForReadability(rawMid, 0.34f),
                    bottomCanvas = ObsidianCanvas,
                    accent = vividAccent,
                    secondaryAccent = vividSecondary,
                    highlight = vividHighlight,
                )
            }.getOrNull()
        }
        targetColors = extracted ?: DynamicAlbumColors()
    }

    val topGlow by animateColorAsState(
        targetValue = targetColors.topGlow,
        animationSpec = tween(durationMillis = 700),
        label = "palette_top",
    )
    val midTone by animateColorAsState(
        targetValue = targetColors.midTone,
        animationSpec = tween(durationMillis = 700),
        label = "palette_mid",
    )
    val accent by animateColorAsState(
        targetValue = targetColors.accent,
        animationSpec = tween(durationMillis = 600),
        label = "palette_accent",
    )
    val secondaryAccent by animateColorAsState(
        targetValue = targetColors.secondaryAccent,
        animationSpec = tween(durationMillis = 650),
        label = "palette_secondary_accent",
    )
    val highlight by animateColorAsState(
        targetValue = targetColors.highlight,
        animationSpec = tween(durationMillis = 600),
        label = "palette_highlight",
    )

    return DynamicAlbumColors(
        topGlow = topGlow,
        midTone = midTone,
        bottomCanvas = ObsidianCanvas,
        accent = accent,
        secondaryAccent = secondaryAccent,
        highlight = highlight,
    )
}

private fun colorHue(color: Color): Float {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(color.toArgb(), hsv)
    return hsv[0]
}

private fun circularHueDistance(h1: Float, h2: Float): Float {
    val diff = abs(h1 - h2) % 360f
    return if (diff > 180f) 360f - diff else diff
}

private fun boostVividArtworkColor(color: Color, minSat: Float, minVal: Float): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(color.toArgb(), hsv)
    // Preserve true hue of artwork while lifting saturation & brightness so beat visuals glow richly on dark UI
    if (hsv[1] > 0.08f) {
        hsv[1] = hsv[1].coerceIn(minSat, 0.96f)
    }
    hsv[2] = hsv[2].coerceIn(minVal, 1.0f)
    return Color(AndroidColor.HSVToColor(hsv))
}

private fun shiftHueHarmonious(color: Color, deltaDegrees: Float): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(color.toArgb(), hsv)
    hsv[0] = (hsv[0] + deltaDegrees + 360f) % 360f
    hsv[1] = (hsv[1] * 0.95f).coerceIn(0.55f, 0.94f)
    hsv[2] = (hsv[2] * 0.95f).coerceIn(0.72f, 0.98f)
    return Color(AndroidColor.HSVToColor(hsv))
}

private fun makeLuminousHighlight(color: Color): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(color.toArgb(), hsv)
    hsv[1] = (hsv[1] * 0.45f).coerceIn(0.18f, 0.55f)
    hsv[2] = 1.0f
    return Color(AndroidColor.HSVToColor(hsv))
}

private fun darkenForReadability(color: Color, factor: Float): Color {
    return Color(
        red = (color.red * factor).coerceIn(0.04f, 0.52f),
        green = (color.green * factor).coerceIn(0.04f, 0.52f),
        blue = (color.blue * factor).coerceIn(0.06f, 0.58f),
        alpha = 1f,
    )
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
