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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.player.AudioBeatState
import com.example.ui.util.DynamicAlbumColors
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Unified Now Playing stage that blends the beat-reactive album artwork seamlessly into
 * the live mirrored beat visualizer beneath it via a multi-stop atmospheric fade veil:
 * - Soft bottom-edge dissolve over the lower rim of the artwork (no abrupt boxy cutoff)
 * - Luminous mist bridge rising gently from the dancing beat bars into the artwork's base
 * - Horizontally edge-faded mirrored spectrum bars with a soft downward ambient fade
 */
@Composable
fun BeatArtworkWithFadedVisualizer(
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

    val smoothBass by animateFloatAsState(
        targetValue = activeBass,
        animationSpec = spring(
            dampingRatio = 0.60f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "stage_bass",
    )
    val smoothPulse by animateFloatAsState(
        targetValue = activePulse,
        animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing),
        label = "stage_pulse",
    )

    val stageHeight = artSize + 56.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stageHeight)
            .testTag("beat_artwork_faded_stage"),
        contentAlignment = Alignment.TopCenter,
    ) {
        // 1. Beat-reactive artwork with soft bottom edge fade melting into the stage
        BeatReactiveArtwork(
            artworkUrl = artworkUrl,
            contentDescription = contentDescription,
            artSize = artSize,
            cornerRadius = cornerRadius,
            isPlaying = isPlaying,
            beatState = beatState,
            paletteColors = paletteColors,
            fadeBottomIntoVisualizer = true,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 2. Atmospheric fade bridge between the artwork's dissolved bottom edge & the beat bars
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(84.dp),
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val w = size.width
            val h = size.height
            val midX = w / 2f

            // Soft backdrop mist seamlessly bridging artwork lower fade into the visualizer
            drawRect(
                brush = Brush.verticalGradient(
                    0.00f to Color.Transparent,
                    0.34f to paletteColors.midTone.copy(alpha = 0.56f),
                    0.66f to paletteColors.midTone.copy(alpha = 0.34f),
                    1.00f to Color.Transparent,
                ),
            )

            // Upward luminous beat glow blooming softly into the faded lower edge of the artwork
            val mistAlpha = (0.16f + smoothBass * 0.34f + smoothPulse * 0.14f).coerceIn(0f, 0.58f)
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        paletteColors.accent.copy(alpha = mistAlpha),
                        paletteColors.secondaryAccent.copy(alpha = mistAlpha * 0.55f),
                        Color.Transparent,
                    ),
                    center = Offset(midX, h * 0.54f),
                    radius = (w * (0.42f + smoothBass * 0.10f)).coerceAtLeast(1f),
                ),
                topLeft = Offset(w * 0.06f, 0f),
                size = Size(w * 0.88f, h),
            )
        }

        // 3. Sculpted mirrored beat visualizer nestled cleanly inside the fade transition
        LiveBeatVisualizerStrip(
            isPlaying = isPlaying,
            beatState = beatState,
            paletteColors = paletteColors,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

/**
 * Album artwork container that reacts in real time to the song's sub-bass and kick-drum hits,
 * tinted dynamically with the playing song's extracted multi-color artwork palette:
 * - Scales smoothly outward on every bass kick (`1.0f..1.058f`)
 * - Radiates a dual-tone radial bass aura blending the artwork's primary & secondary vivid colors
 * - Emits artwork-colored expanding shockwave rings on strong kick transients
 * - Optionally melts the bottom edge smoothly into the ambient backdrop when paired with the
 *   live beat visualizer below it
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
    fadeBottomIntoVisualizer: Boolean = false,
) {
    val activeBass = if (isPlaying && beatState.bassLevel.isFinite()) beatState.bassLevel.coerceIn(0f, 1f) else 0f
    val activePulse = if (isPlaying && beatState.beatPulse.isFinite()) beatState.beatPulse.coerceIn(0f, 1f) else 0f
    val activeEnergy = if (isPlaying && beatState.energyLevel.isFinite()) beatState.energyLevel.coerceIn(0f, 1f) else 0f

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
        animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing),
        label = "artwork_pulse",
    )

    // Shockwave ring expansion triggered on punchy kick hits
    val shockwave = remember { Animatable(0f) }
    LaunchedEffect(activePulse > 0.48f, isPlaying) {
        if (isPlaying && activePulse > 0.48f) {
            shockwave.snapTo(0f)
            shockwave.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing),
            )
        }
    }

    val scale = 1f + (smoothBass * 0.042f) + (smoothPulse * 0.018f)
    val outerContainerSize = artSize + 30.dp
    val artworkShape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .size(outerContainerSize)
            .testTag("beat_reactive_artwork"),
        contentAlignment = Alignment.Center,
    ) {
        // Multi-color artwork-matched bass aura glow & expanding beat shockwave rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val artPx = artSize.toPx()
            val maxRadius = ((size.minDimension / 2f) * (0.88f + smoothBass * 0.22f)).coerceAtLeast(1f)

            // 1. Dual-tone radial bass aura derived directly from the song's artwork colors
            val auraAlpha = (0.20f + smoothBass * 0.42f + smoothPulse * 0.14f).coerceIn(0f, 0.78f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        paletteColors.accent.copy(alpha = auraAlpha),
                        paletteColors.secondaryAccent.copy(alpha = auraAlpha * 0.58f),
                        paletteColors.topGlow.copy(alpha = auraAlpha * 0.24f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxRadius.coerceAtLeast(1f),
                ),
                radius = maxRadius.coerceAtLeast(1f),
                center = center,
            )

            // 2. Gradient bass halo ring tightly hugging the pulsing artwork (fades along bottom when blended)
            val glowMargin = 4.dp.toPx() + (smoothBass * 8.dp.toPx())
            val glowSide = (artPx * scale) + glowMargin * 2f
            val glowTopLeft = Offset(center.x - glowSide / 2f, center.y - glowSide / 2f)
            val glowRadius = cornerRadius.toPx() + glowMargin * 0.55f
            val ringAlpha = (0.16f + smoothBass * 0.36f + smoothPulse * 0.14f).coerceIn(0f, 0.64f)
            val haloBrush = if (fadeBottomIntoVisualizer) {
                Brush.verticalGradient(
                    0.00f to paletteColors.highlight.copy(alpha = ringAlpha),
                    0.48f to paletteColors.accent.copy(alpha = ringAlpha * 0.85f),
                    0.80f to paletteColors.secondaryAccent.copy(alpha = ringAlpha * 0.32f),
                    1.00f to Color.Transparent,
                    startY = glowTopLeft.y,
                    endY = glowTopLeft.y + glowSide,
                )
            } else {
                Brush.linearGradient(
                    colors = listOf(
                        paletteColors.highlight.copy(alpha = ringAlpha),
                        paletteColors.accent.copy(alpha = ringAlpha),
                        paletteColors.secondaryAccent.copy(alpha = ringAlpha * 0.9f),
                    ),
                    start = glowTopLeft,
                    end = Offset(glowTopLeft.x + glowSide, glowTopLeft.y + glowSide),
                )
            }
            drawRoundRect(
                brush = haloBrush,
                topLeft = glowTopLeft,
                size = Size(glowSide, glowSide),
                cornerRadius = CornerRadius(glowRadius, glowRadius),
                style = Stroke(width = (1.5.dp + (smoothBass * 2.4f).dp).toPx()),
            )

            // 3. Expanding artwork-colored shockwave ring on kick-drum hits
            val waveProgress = shockwave.value
            if (isPlaying && waveProgress in 0.01f..0.98f) {
                val expandPx = waveProgress * 20.dp.toPx()
                val waveSide = (artPx * scale) + expandPx * 2f
                val waveTopLeft = Offset(center.x - waveSide / 2f, center.y - waveSide / 2f)
                val waveCorner = cornerRadius.toPx() + expandPx * 0.50f
                val waveAlpha = ((1f - waveProgress) * (0.48f + activeEnergy * 0.24f)).coerceIn(0f, 0.72f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0.00f to paletteColors.highlight.copy(alpha = waveAlpha),
                        0.55f to paletteColors.accent.copy(alpha = waveAlpha * 0.82f),
                        1.00f to if (fadeBottomIntoVisualizer) Color.Transparent else paletteColors.secondaryAccent.copy(alpha = waveAlpha * 0.72f),
                        startY = waveTopLeft.y,
                        endY = waveTopLeft.y + waveSide,
                    ),
                    topLeft = waveTopLeft,
                    size = Size(waveSide, waveSide),
                    cornerRadius = CornerRadius(waveCorner, waveCorner),
                    style = Stroke(width = (2.1.dp.toPx() * (1f - waveProgress * 0.58f)).coerceAtLeast(0.8f)),
                )
            }
        }

        // Main album artwork that breathes smoothly with the bass
        Box(
            modifier = Modifier
                .size(artSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = (18f + smoothBass * 14f).dp,
                    shape = artworkShape,
                    ambientColor = paletteColors.accent,
                    spotColor = paletteColors.secondaryAccent,
                )
                .clip(artworkShape),
            contentAlignment = Alignment.Center,
        ) {
            AlbumArtwork(
                url = artworkUrl,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = cornerRadius,
                maxDimension = 960,
                showSubtleBorder = false,
            )

            // Smooth bottom-edge fade veil melting the artwork gracefully into the beat visualizer
            if (fadeBottomIntoVisualizer) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (size.width <= 0f || size.height <= 0f) return@Canvas
                    // Primary atmospheric vertical fade dissolving the lower 38% of the artwork
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.58f to Color.Transparent,
                            0.74f to paletteColors.topGlow.copy(alpha = 0.24f),
                            0.88f to paletteColors.midTone.copy(alpha = 0.68f),
                            1.00f to paletteColors.midTone.copy(alpha = 0.94f),
                        ),
                    )
                    // Subtle bass-reactive color reflection rising from the beat visualizer onto the faded base
                    val bottomLiftAlpha = (0.12f + smoothBass * 0.26f + smoothPulse * 0.12f).coerceIn(0f, 0.44f)
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                paletteColors.accent.copy(alpha = bottomLiftAlpha),
                                paletteColors.secondaryAccent.copy(alpha = bottomLiftAlpha * 0.45f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width / 2f, size.height * 1.02f),
                            radius = (size.width * 0.66f).coerceAtLeast(1f),
                        ),
                    )
                }
            }

            // Crisp specular rim highlight around the top & sides that dissolves smoothly at the bottom
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rimAlpha = (0.20f + smoothBass * 0.28f + smoothPulse * 0.18f).coerceIn(0f, 0.68f)
                val radiusPx = cornerRadius.toPx()
                val rimBrush = if (fadeBottomIntoVisualizer) {
                    Brush.verticalGradient(
                        0.00f to paletteColors.highlight.copy(alpha = rimAlpha),
                        0.45f to paletteColors.accent.copy(alpha = rimAlpha * 0.72f),
                        0.76f to paletteColors.secondaryAccent.copy(alpha = rimAlpha * 0.22f),
                        0.96f to Color.Transparent,
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            paletteColors.highlight.copy(alpha = rimAlpha),
                            paletteColors.accent.copy(alpha = rimAlpha * 0.85f),
                            paletteColors.secondaryAccent.copy(alpha = rimAlpha * 0.72f),
                        ),
                    )
                }
                drawRoundRect(
                    brush = rimBrush,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Symmetrical mirrored 28-bar real-time beat visualizer strip whose colors flow seamlessly
 * across the playing song's extracted album artwork palette (highlight -> primary accent ->
 * secondary accent) with soft horizontal edge-fading, glowing center bass aura, and luminous
 * peak sparkles.
 */
@Composable
fun LiveBeatVisualizerStrip(
    isPlaying: Boolean,
    beatState: AudioBeatState,
    paletteColors: DynamicAlbumColors,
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
        val weighted = (raw * (1.14f - idx * 0.015f)).coerceIn(0f, 1f)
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
            .height(42.dp)
            .testTag("live_beat_visualizer"),
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val totalBars = halfCount * 2
        val gapPx = 3.5.dp.toPx()
        val barWidth = ((size.width - gapPx * (totalBars - 1)) / totalBars).coerceIn(2.5.dp.toPx(), 6.8.dp.toPx())
        val totalWidth = totalBars * barWidth + (totalBars - 1) * gapPx
        val startX = (size.width - totalWidth) / 2f
        val centerY = size.height * 0.48f
        val maxBarHeight = size.height * 0.84f
        val minBarHeight = 3.dp.toPx()

        // Dual-tone horizontal glow behind the equalizer reflecting the song's artwork colors
        if (smoothBass > 0.04f) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        paletteColors.accent.copy(alpha = (smoothBass * 0.34f).coerceIn(0f, 0.42f)),
                        paletteColors.secondaryAccent.copy(alpha = (smoothBass * 0.18f).coerceIn(0f, 0.24f)),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, centerY),
                    radius = (size.width * 0.46f).coerceAtLeast(1f),
                ),
                topLeft = Offset(size.width * 0.04f, 0f),
                size = Size(size.width * 0.92f, size.height),
            )
        }

        for (i in 0 until totalBars) {
            // Mirror so deep sub-bass (band 0) sits right in the center and radiates outward
            val bandIdx = if (i < halfCount) (halfCount - 1 - i) else (i - halfCount)
            val positionFraction = bandIdx.toFloat() / (halfCount - 1).coerceAtLeast(1)

            // Smooth sine edge envelope so leftmost & rightmost bars fade gracefully instead of clipping sharply
            val horizontalT = (i.toFloat() + 0.5f) / totalBars.toFloat()
            val edgeEnvelope = sin(PI * horizontalT).toFloat().coerceIn(0f, 1f).pow(0.55f)

            val amp = smoothedHalf[bandIdx] * (0.45f + 0.55f * edgeEnvelope)
            val barH = (minBarHeight + amp * (maxBarHeight - minBarHeight)).coerceIn(minBarHeight, maxBarHeight)
            val x = startX + i * (barWidth + gapPx)
            val topY = centerY - barH / 2f
            val corner = barWidth / 2f

            // Smooth color flow from center bass (primary artwork accent) -> outer highs (secondary artwork accent)
            val baseColor = lerp(paletteColors.accent, paletteColors.secondaryAccent, positionFraction)
            val tipColor = lerp(paletteColors.highlight, baseColor, positionFraction * 0.45f)
            val barBrush = Brush.verticalGradient(
                0.00f to tipColor.copy(alpha = 0.95f),
                0.50f to baseColor.copy(alpha = 0.92f),
                1.00f to baseColor.copy(alpha = 0.58f),
                startY = topY,
                endY = topY + barH,
            )

            val baseAlpha = if (isPlaying) (0.46f + amp * 0.54f) else 0.28f
            val fadedAlpha = (baseAlpha * (0.28f + 0.72f * edgeEnvelope)).coerceIn(0.08f, 1f)

            drawRoundRect(
                brush = barBrush,
                topLeft = Offset(x, topY),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(corner, corner),
                alpha = fadedAlpha,
            )

            // Luminous artwork-tinted peak sparkle on active high-energy bars
            if (isPlaying && amp > 0.54f) {
                val dotRadius = (barWidth * 0.40f).coerceAtLeast(1.3.dp.toPx())
                val dotAlpha = (((amp - 0.48f) * 1.6f) * edgeEnvelope).coerceIn(0f, 0.85f)
                drawCircle(
                    color = paletteColors.highlight.copy(alpha = dotAlpha),
                    radius = dotRadius,
                    center = Offset(x + barWidth / 2f, (topY - 2.dp.toPx()).coerceAtLeast(dotRadius)),
                )
            }
        }
    }
}

/**
 * Compact 4-bar real-time beat indicator for the Mini Player bar, colored dynamically
 * with the playing song's artwork palette.
 */
@Composable
fun MiniBeatIndicatorBars(
    isPlaying: Boolean,
    beatState: AudioBeatState,
    paletteColors: DynamicAlbumColors,
    modifier: Modifier = Modifier,
) {
    val indices = remember { intArrayOf(0, 3, 7, 11) }
    val heights = indices.mapIndexed { pos, bandIndex ->
        val target = if (isPlaying) {
            beatState.bands.getOrElse(bandIndex) { beatState.bassLevel }.coerceIn(0.14f, 1f)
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
            val barColor = when (i) {
                0 -> paletteColors.accent
                1 -> paletteColors.highlight
                2 -> paletteColors.secondaryAccent
                else -> lerp(paletteColors.secondaryAccent, paletteColors.highlight, 0.45f)
            }
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
