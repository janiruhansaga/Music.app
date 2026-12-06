package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class SnowflakeParticle(
    val startXFraction: Float,
    val startYFraction: Float,
    val fallSpeedPerSec: Float,
    val radiusDp: Float,
    val swayAmplitudeDp: Float,
    val swayFrequency: Float,
    val phaseOffset: Float,
    val baseAlpha: Float,
    val isCrystalStar: Boolean,
)

/**
 * Full-screen non-blocking festive snowfall overlay rendered as soon as the app launches.
 * Stays actively snowing for [holdDurationMs] (4 seconds) and then smoothly fades out over
 * [fadeOutDurationMs] before removing itself completely from composition (zero idle overhead).
 */
@Composable
fun ChristmasSnowOverlay(
    modifier: Modifier = Modifier,
    holdDurationMs: Long = 4_000L,
    fadeOutDurationMs: Int = 900,
) {
    var isFinished by remember { mutableStateOf(false) }
    if (isFinished) return

    val overlayAlpha = remember { Animatable(1f) }
    var elapsedSeconds by remember { mutableStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }

    val particles = remember {
        val rng = Random(20261225)
        List(60) { index ->
            val layer = index % 3 // 0 = distant tiny, 1 = mid, 2 = foreground bokeh/crystal
            val radius = when (layer) {
                0 -> 1.4f + rng.nextFloat() * 1.1f
                1 -> 2.4f + rng.nextFloat() * 1.6f
                else -> 3.8f + rng.nextFloat() * 2.2f
            }
            val speed = when (layer) {
                0 -> 0.08f + rng.nextFloat() * 0.05f
                1 -> 0.13f + rng.nextFloat() * 0.07f
                else -> 0.19f + rng.nextFloat() * 0.09f
            }
            val alpha = when (layer) {
                0 -> 0.40f + rng.nextFloat() * 0.25f
                1 -> 0.65f + rng.nextFloat() * 0.25f
                else -> 0.80f + rng.nextFloat() * 0.20f
            }
            // Pre-seed flakes across -0.25..0.85 so snowfall is immediately visible on frame 1
            val initialY = -0.25f + rng.nextFloat() * 1.10f
            SnowflakeParticle(
                startXFraction = rng.nextFloat(),
                startYFraction = initialY,
                fallSpeedPerSec = speed,
                radiusDp = radius,
                swayAmplitudeDp = 8f + rng.nextFloat() * 20f,
                swayFrequency = 0.7f + rng.nextFloat() * 1.1f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                baseAlpha = alpha,
                isCrystalStar = layer == 2 && index % 6 == 2,
            )
        }
    }

    LaunchedEffect(Unit) {
        // Fade-out timer coroutine: full snow for 4 seconds, then smooth fade out & remove
        launch {
            delay(holdDurationMs)
            overlayAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = fadeOutDurationMs,
                    easing = FastOutSlowInEasing,
                ),
            )
            isFinished = true
        }

        // Frame-synced motion loop until completely faded out
        while (!isFinished) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSeconds += dt
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val currentMasterAlpha = overlayAlpha.value
    if (currentMasterAlpha <= 0.001f) return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("christmas_snow_overlay"),
    ) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val t = elapsedSeconds
        for (p in particles) {
            val rawY = (p.startYFraction + t * p.fallSpeedPerSec)
            // Wrap seamlessly from -0.08 to 1.08
            val wrappedY = ((rawY + 0.08f) % 1.16f + 1.16f) % 1.16f - 0.08f
            val swayPx = sin(t * p.swayFrequency + p.phaseOffset) * p.swayAmplitudeDp.dp.toPx()
            val x = ((p.startXFraction * width + swayPx) % width + width) % width
            val y = wrappedY * height
            val rPx = p.radiusDp.dp.toPx()
            val alpha = (p.baseAlpha * currentMasterAlpha).coerceIn(0f, 1f)

            // Soft moonlit snow halo for larger flakes
            if (p.radiusDp >= 3.0f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFEAF3FF).copy(alpha = alpha * 0.55f),
                            Color(0xFFCDE2FF).copy(alpha = alpha * 0.16f),
                            Color.Transparent,
                        ),
                        center = Offset(x, y),
                        radius = rPx * 2.6f,
                    ),
                    radius = rPx * 2.6f,
                    center = Offset(x, y),
                )
            }

            if (p.isCrystalStar) {
                // 6-ray crystalline star flake
                val armLen = rPx * 1.45f
                val strokeWidth = (rPx * 0.34f).coerceAtLeast(1.2f)
                val rotation = t * 0.55f + p.phaseOffset
                for (ray in 0 until 3) {
                    val angle = rotation + ray * (PI.toFloat() / 3f)
                    val dx = cos(angle) * armLen
                    val dy = sin(angle) * armLen
                    drawLine(
                        color = Color.White.copy(alpha = alpha),
                        start = Offset(x - dx, y - dy),
                        end = Offset(x + dx, y + dy),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(
                    color = Color.White.copy(alpha = alpha),
                    radius = rPx * 0.45f,
                    center = Offset(x, y),
                )
            } else {
                drawCircle(
                    color = Color(0xFFF6FAFF).copy(alpha = alpha),
                    radius = rPx,
                    center = Offset(x, y),
                )
            }
        }
    }
}
