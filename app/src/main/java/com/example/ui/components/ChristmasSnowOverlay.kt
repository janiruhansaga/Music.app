package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.example.data.preferences.SnowfallMode
import kotlinx.coroutines.delay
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

private val SnowHaloOuterColor = Color(0xFFCDE2FF)
private val SnowHaloMidColor = Color(0xFFEAF3FF)
private val SnowCoreColor = Color(0xFFF6FAFF)

/**
 * High-performance, non-blocking festive snowfall overlay with zero per-frame allocations
 * and zero recompositions during motion:
 * - Reads motion clock & fade alpha strictly inside the Draw phase (never triggers composition).
 * - Replaces per-frame RadialGradient GPU shaders with lightweight multi-circle moonlit halos.
 * - Isolates drawing onto its own hardware graphicsLayer so underlying screens never re-record.
 * - Defers initial launch burst briefly so the app's first frame paints instantaneously.
 */
@Composable
fun ChristmasSnowOverlay(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    mode: SnowfallMode = SnowfallMode.ON_OPEN,
    intervalSeconds: Int = 30,
    scale: Float = 1.0f,
    previewTrigger: Int = 0,
    holdDurationMs: Long = 4_500L,
    periodicBurstMs: Long = 6_000L,
    fadeInDurationMs: Int = 650,
    fadeOutDurationMs: Int = 900,
) {
    if (!enabled) return

    val overlayAlpha = remember { Animatable(0f) }
    var isSnowing by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }
    var scaleWakeCount by remember { mutableIntStateOf(0) }
    var lastObservedScale by remember { mutableFloatStateOf(scale) }
    var hasCompletedFirstLaunchDelay by remember { mutableStateOf(false) }

    // Wake a preview burst only if user drags the flake-size slider while snow is idle
    LaunchedEffect(scale) {
        if (scale != lastObservedScale) {
            lastObservedScale = scale
            if (!isSnowing && hasCompletedFirstLaunchDelay) {
                scaleWakeCount++
            }
        }
    }

    val particles = remember {
        val rng = Random(20261225)
        List(42) { index ->
            val layer = index % 3 // 0 = distant tiny, 1 = mid, 2 = foreground bokeh/crystal
            val radius = when (layer) {
                0 -> 1.4f + rng.nextFloat() * 1.1f
                1 -> 2.4f + rng.nextFloat() * 1.5f
                else -> 3.6f + rng.nextFloat() * 2.0f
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
            val initialY = -0.25f + rng.nextFloat() * 1.10f
            SnowflakeParticle(
                startXFraction = rng.nextFloat(),
                startYFraction = initialY,
                fallSpeedPerSec = speed,
                radiusDp = radius,
                swayAmplitudeDp = 8f + rng.nextFloat() * 18f,
                swayFrequency = 0.7f + rng.nextFloat() * 1.1f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                baseAlpha = alpha,
                isCrystalStar = layer == 2 && index % 6 == 2,
            )
        }
    }

    // Lifecycle & schedule controller for ON_OPEN, ALWAYS, and PERIODIC modes
    LaunchedEffect(mode, intervalSeconds, previewTrigger, scaleWakeCount) {
        if (!hasCompletedFirstLaunchDelay) {
            // Let Home screen finish initial layout and first paint before starting snowfall
            delay(260L)
            hasCompletedFirstLaunchDelay = true
        }
        when (mode) {
            SnowfallMode.ALWAYS -> {
                isSnowing = true
                if (overlayAlpha.value < 0.99f) {
                    overlayAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = fadeInDurationMs,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                }
            }

            SnowfallMode.ON_OPEN -> {
                isSnowing = true
                if (overlayAlpha.value < 0.99f) {
                    overlayAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = fadeInDurationMs,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                }
                delay(holdDurationMs)
                overlayAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = fadeOutDurationMs,
                        easing = FastOutSlowInEasing,
                    ),
                )
                isSnowing = false
            }

            SnowfallMode.PERIODIC -> {
                val waitDurationMs = intervalSeconds.coerceIn(10, 600) * 1_000L
                while (true) {
                    isSnowing = true
                    if (overlayAlpha.value < 0.99f) {
                        overlayAlpha.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = fadeInDurationMs,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    }
                    delay(periodicBurstMs)
                    overlayAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = fadeOutDurationMs,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    isSnowing = false
                    delay(waitDurationMs)
                }
            }
        }
    }

    // Frame-synced motion loop: automatically pauses during idle periods for zero CPU/GPU drain
    LaunchedEffect(isSnowing) {
        lastFrameNanos = 0L
        if (!isSnowing) return@LaunchedEffect
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSeconds += dt
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    // Skip rendering completely when idle (only toggles on/off, never every frame)
    if (!isSnowing) return

    val clampedScale = scale.coerceIn(0.5f, 2.2f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = overlayAlpha.value
            }
            .testTag("christmas_snow_overlay"),
    ) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val t = elapsedSeconds
        val densityPx = density
        for (i in particles.indices) {
            val p = particles[i]
            val rawY = p.startYFraction + t * p.fallSpeedPerSec
            val wrappedY = ((rawY + 0.08f) % 1.16f + 1.16f) % 1.16f - 0.08f
            val swayPx = sin(t * p.swayFrequency + p.phaseOffset) * (p.swayAmplitudeDp * densityPx)
            val x = ((p.startXFraction * width + swayPx) % width + width) % width
            val y = wrappedY * height
            val rPx = p.radiusDp * clampedScale * densityPx
            val alpha = p.baseAlpha
            val center = Offset(x, y)

            // Lightweight soft moonlit halo without per-frame GPU RadialGradient Shader allocations
            if (p.radiusDp >= 3.0f) {
                drawCircle(
                    color = SnowHaloOuterColor.copy(alpha = alpha * 0.14f),
                    radius = rPx * 2.25f,
                    center = center,
                )
                drawCircle(
                    color = SnowHaloMidColor.copy(alpha = alpha * 0.28f),
                    radius = rPx * 1.48f,
                    center = center,
                )
            }

            if (p.isCrystalStar) {
                val armLen = rPx * 1.45f
                val strokeWidth = (rPx * 0.34f).coerceAtLeast(1.2f)
                val rotation = t * 0.55f + p.phaseOffset
                val rayColor = Color.White.copy(alpha = alpha)
                for (ray in 0 until 3) {
                    val angle = rotation + ray * (PI.toFloat() / 3f)
                    val dx = cos(angle) * armLen
                    val dy = sin(angle) * armLen
                    drawLine(
                        color = rayColor,
                        start = Offset(x - dx, y - dy),
                        end = Offset(x + dx, y + dy),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(
                    color = rayColor,
                    radius = rPx * 0.45f,
                    center = center,
                )
            } else {
                drawCircle(
                    color = SnowCoreColor.copy(alpha = alpha),
                    radius = rPx,
                    center = center,
                )
            }
        }
    }
}
