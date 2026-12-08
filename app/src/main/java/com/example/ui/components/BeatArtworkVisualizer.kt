package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.player.AudioBeatState
import com.example.ui.util.DynamicAlbumColors

/**
 * Album artwork container that reacts in real time to the song's sub-bass and kick-drum hits:
 * - Scales smoothly outward on every bass kick (`1.0f..1.075f`)
 * - Radiates an album-tinted radial bass aura glow behind the artwork
 * - Emits expanding bass shockwave rings on sharp kick transients
 * - Illuminates a bass-reactive edge rim around the artwork
 */
@Composable
fun BeatReactiveArtwork(
    artworkUrl: String?,
    contentDescription: String,
    artSize: Dp,
    cornerRadius: Dp,
    isPlaying: Boolean,
    beatState: AudioBeatState,
    paletteColors: DynamicAlbumColors,
    modifier: Modifier = Modifier,
) {
    val activeBass = if (isPlaying) beatState.bassLevel else 0f
    val activePulse = if (isPlaying) beatState.beatPulse else 0f
    val activeEnergy = if (isPlaying) beatState.energyLevel else 0f

    val smoothBass by animateFloatAsState(
        targetValue = activeBass,
        animationSpec = spring(
            dampingRatio = 0.58f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "artwork_bass",
    )
    val smoothPulse by animateFloatAsState(
        targetValue = activePulse,
        animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing),
        label = "artwork_pulse",
    )

    // Shockwave ring expansion animation triggered on punchy kick hits
    val shockwave = remember { Animatable(0f) }
    LaunchedEffect(activePulse > 0.52f, isPlaying) {
        if (isPlaying && activePulse > 0.52f) {
            shockwave.snapTo(0f)
            shockwave.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            )
        }
    }

    val scale = 1f + (smoothBass * 0.055f) + (smoothPulse * 0.025f)
    val outerContainerSize = artSize + 36.dp

    Box(
        modifier = modifier
            .size(outerContainerSize)
            .testTag("beat_reactive_artwork"),
        contentAlignment = Alignment.Center,
    ) {
        // Dynamic bass aura glow & expanding beat shockwave rings behind/around the artwork
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val artPx = artSize.toPx()
            val maxRadius = (size.minDimension / 2f) * (0.86f + smoothBass * 0.24f)

            // 1. Soft radial bass aura breathing with bass energy
            val auraAlpha = (0.18f + smoothBass * 0.42f + smoothPulse * 0.16f).coerceIn(0f, 0.78f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        paletteColors.accent.copy(alpha = auraAlpha),
                        paletteColors.topGlow.copy(alpha = auraAlpha * 0.45f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxRadius.coerceAtLeast(1f),
                ),
                radius = maxRadius.coerceAtLeast(1f),
                center = center,
            )

            // 2. Secondary warm bass glow ring tight around the artwork
            val glowMargin = 4.dp.toPx() + (smoothBass * 10.dp.toPx())
            val glowSide = (artPx * scale) + glowMargin * 2f
            val glowTopLeft = Offset(center.x - glowSide / 2f, center.y - glowSide / 2f)
            val glowRadius = cornerRadius.toPx() + glowMargin * 0.6f
            drawRoundRect(
                color = paletteColors.accent.copy(alpha = (0.12f + smoothBass * 0.34f).coerceIn(0f, 0.52f)),
                topLeft = glowTopLeft,
                size = Size(glowSide, glowSide),
                cornerRadius = CornerRadius(glowRadius, glowRadius),
                style = Stroke(width = (1.5.dp + (smoothBass * 2.5f).dp).toPx()),
            )

            // 3. Expanding shockwave ring on strong kick-drum hits
            val waveProgress = shockwave.value
            if (isPlaying && waveProgress in 0.01f..0.98f) {
                val expandPx = waveProgress * 22.dp.toPx()
                val waveSide = (artPx * scale) + expandPx * 2f
                val waveTopLeft = Offset(center.x - waveSide / 2f, center.y - waveSide / 2f)
                val waveCorner = cornerRadius.toPx() + expandPx * 0.55f
                val waveAlpha = ((1f - waveProgress) * (0.45f + activeEnergy * 0.25f)).coerceIn(0f, 0.65f)
                drawRoundRect(
                    color = Color.White.copy(alpha = waveAlpha),
                    topLeft = waveTopLeft,
                    size = Size(waveSide, waveSide),
                    cornerRadius = CornerRadius(waveCorner, waveCorner),
                    style = Stroke(width = (2.2.dp.toPx() * (1f - waveProgress * 0.6f)).coerceAtLeast(0.8f)),
                )
            }
        }

        // Main album artwork that punches/scales dynamically with the bass
        Box(
            modifier = Modifier
                .size(artSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = (22f + smoothBass * 16f).dp,
                    shape = RoundedCornerShape(cornerRadius),
                    ambientColor = paletteColors.accent,
                    spotColor = paletteColors.accent,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AlbumArtwork(
                url = artworkUrl,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = cornerRadius,
            )

            // Crisp specular edge highlight that intensifies with kick hits
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rimAlpha = (0.16f + smoothBass * 0.30f + smoothPulse * 0.22f).coerceIn(0f, 0.68f)
                val radiusPx = cornerRadius.toPx()
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = rimAlpha),
                            paletteColors.accent.copy(alpha = rimAlpha * 0.7f),
                            Color.White.copy(alpha = rimAlpha * 0.35f),
                        ),
                    ),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Symmetrical mirrored 28-bar real-time beat visualizer strip driven directly by ExoPlayer's
 * 16-band PCM frequency analysis (deep bass centered, mids/highs radiating outward).
 */
@Composable
fun LiveBeatVisualizerStrip(
    isPlaying: Boolean,
    beatState: AudioBeatState,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val activeBands = if (isPlaying) beatState.bands else AudioBeatState.EMPTY_BANDS
    val smoothBass by animateFloatAsState(
        targetValue = if (isPlaying) beatState.bassLevel else 0f,
        animationSpec = tween(durationMillis = 80),
        label = "viz_bass",
    )

    // Smooth each of the 14 mirrored half-bands so bars bounce with silky 60fps fluidity
    val halfCount = 14
    val smoothedHalf = List(halfCount) { idx ->
        val raw = activeBands.getOrElse(idx) { 0f }
        // Give sub-bass center bars slightly stronger visual weight
        val weighted = (raw * (1.12f - idx * 0.015f)).coerceIn(0f, 1f)
        val animated by animateFloatAsState(
            targetValue = weighted,
            animationSpec = tween(durationMillis = 75, easing = FastOutSlowInEasing),
            label = "band_$idx",
        )
        animated
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .testTag("live_beat_visualizer"),
    ) {
        val totalBars = halfCount * 2
        val gapPx = 3.5.dp.toPx()
        val barWidth = ((size.width - gapPx * (totalBars - 1)) / totalBars).coerceIn(2.5.dp.toPx(), 7.dp.toPx())
        val totalWidth = totalBars * barWidth + (totalBars - 1) * gapPx
        val startX = (size.width - totalWidth) / 2f
        val centerY = size.height / 2f
        val maxBarHeight = size.height * 0.92f
        val minBarHeight = 3.5.dp.toPx()

        // Subtle horizontal bass energy glow behind center bars
        if (smoothBass > 0.05f) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = (smoothBass * 0.28f).coerceIn(0f, 0.34f)),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, centerY),
                    radius = (size.width * 0.42f).coerceAtLeast(1f),
                ),
                topLeft = Offset(size.width * 0.08f, 0f),
                size = Size(size.width * 0.84f, size.height),
            )
        }

        val barBrush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                accentColor.copy(alpha = 0.92f),
                accentColor.copy(alpha = 0.55f),
            ),
        )

        for (i in 0 until totalBars) {
            // Mirror so deep bass (band 0) sits right in the center and radiates outward
            val bandIdx = if (i < halfCount) (halfCount - 1 - i) else (i - halfCount)
            val amp = smoothedHalf[bandIdx]
            val barH = (minBarHeight + amp * (maxBarHeight - minBarHeight)).coerceIn(minBarHeight, maxBarHeight)
            val x = startX + i * (barWidth + gapPx)
            val topY = centerY - barH / 2f
            val corner = barWidth / 2f

            drawRoundRect(
                brush = barBrush,
                topLeft = Offset(x, topY),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(corner, corner),
                alpha = if (isPlaying) (0.45f + amp * 0.55f) else 0.28f,
            )
        }
    }
}

/**
 * Compact 4-bar real-time beat indicator for the Mini Player bar.
 */
@Composable
fun MiniBeatIndicatorBars(
    isPlaying: Boolean,
    beatState: AudioBeatState,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val indices = remember { intArrayOf(0, 3, 7, 11) }
    val heights = indices.mapIndexed { pos, bandIndex ->
        val target = if (isPlaying) {
            beatState.bands.getOrElse(bandIndex) { beatState.bassLevel }.coerceIn(0.12f, 1f)
        } else {
            0.16f
        }
        val anim by animateFloatAsState(
            targetValue = target,
            animationSpec = tween(durationMillis = 80),
            label = "mini_bar_$pos",
        )
        anim
    }

    Canvas(modifier = modifier.size(width = 18.dp, height = 16.dp)) {
        val barCount = heights.size
        val gap = 2.dp.toPx()
        val barW = (size.width - gap * (barCount - 1)) / barCount
        for (i in 0 until barCount) {
            val h = (size.height * heights[i]).coerceAtLeast(3.dp.toPx())
            val x = i * (barW + gap)
            val y = size.height - h
            drawRoundRect(
                color = if (i == 0 || i == 1) accentColor else Color.White.copy(alpha = 0.9f),
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
