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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private data class FireworkSpark(
    val angleRad: Float,
    val speedFactor: Float,
    val isInnerRing: Boolean,
    val twinkleSpeed: Float,
    val twinklePhase: Float,
    val radiusDp: Float,
)

private data class FireworkShell(
    val burstXFraction: Float,
    val burstYFraction: Float,
    val launchOffsetXFraction: Float,
    val cyclePeriodSec: Float,
    val phaseOffsetSec: Float,
    val launchDurationSec: Float,
    val burstDurationSec: Float,
    val maxRadiusDp: Float,
    val primaryColor: Color,
    val secondaryColor: Color,
    val sparks: List<FireworkSpark>,
)

private val FireworkGold = Color(0xFFFFD54F)
private val FireworkAmber = Color(0xFFFF9E2C)
private val FireworkMagenta = Color(0xFFFF46B8)
private val FireworkViolet = Color(0xFFB56CFF)
private val FireworkCyan = Color(0xFF3CEBFF)
private val FireworkSapphire = Color(0xFF4CA8FF)
private val FireworkCoral = Color(0xFFFF5277)
private val FireworkSparkWhite = Color(0xFFFFFDF5)

/**
 * High-performance, non-blocking New Year fireworks ("Mal Wedi") overlay with zero per-frame
 * allocations and zero recompositions during motion:
 * - Reads motion clock & fade alpha strictly inside the Draw phase (never triggers composition).
 * - Renders ascending golden rocket trails followed by dual-ring chrysanthemum starbursts with
 *   realistic radial deceleration, gravity droop, comet trails, and twinkling glitter fade-outs.
 * - Isolates drawing onto its own hardware graphicsLayer so underlying screens never re-record.
 * - Automatically pauses frame ticks when idle in ON_OPEN and PERIODIC modes for zero battery drain.
 */
@Composable
fun NewYearFireworksOverlay(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    mode: SnowfallMode = SnowfallMode.ON_OPEN,
    intervalSeconds: Int = 30,
    scale: Float = 1.0f,
    previewTrigger: Int = 0,
    holdDurationMs: Long = 5_500L,
    periodicBurstMs: Long = 6_500L,
    fadeInDurationMs: Int = 450,
    fadeOutDurationMs: Int = 900,
) {
    if (!enabled) return

    val overlayAlpha = remember { Animatable(0f) }
    var isCelebrating by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }
    var scaleWakeCount by remember { mutableIntStateOf(0) }
    var lastObservedScale by remember { mutableFloatStateOf(scale) }
    var hasCompletedFirstLaunchDelay by remember { mutableStateOf(false) }

    // Wake a preview burst only if user drags the burst-size slider while idle
    LaunchedEffect(scale) {
        if (scale != lastObservedScale) {
            lastObservedScale = scale
            if (!isCelebrating && hasCompletedFirstLaunchDelay) {
                scaleWakeCount++
            }
        }
    }

    val shells = remember {
        val rng = Random(20270101)
        val palettes = listOf(
            FireworkGold to FireworkMagenta,
            FireworkCyan to FireworkGold,
            FireworkMagenta to FireworkCyan,
            FireworkAmber to FireworkCoral,
            FireworkViolet to FireworkGold,
            FireworkCoral to FireworkSapphire,
            FireworkSapphire to FireworkMagenta,
        )
        val anchorCoords = listOf(
            0.22f to 0.17f,
            0.78f to 0.15f,
            0.50f to 0.13f,
            0.16f to 0.31f,
            0.84f to 0.29f,
            0.36f to 0.25f,
            0.66f to 0.24f,
        )
        List(anchorCoords.size) { idx ->
            val (bx, by) = anchorCoords[idx]
            val (primary, secondary) = palettes[idx % palettes.size]
            val outerCount = 18
            val innerCount = 9
            val sparks = buildList(outerCount + innerCount) {
                for (s in 0 until outerCount) {
                    val baseAngle = (s.toFloat() / outerCount) * (2f * PI.toFloat())
                    val jitter = (rng.nextFloat() - 0.5f) * 0.16f
                    add(
                        FireworkSpark(
                            angleRad = baseAngle + jitter,
                            speedFactor = 0.82f + rng.nextFloat() * 0.28f,
                            isInnerRing = false,
                            twinkleSpeed = 12f + rng.nextFloat() * 10f,
                            twinklePhase = rng.nextFloat() * (2f * PI.toFloat()),
                            radiusDp = 2.0f + rng.nextFloat() * 1.1f,
                        ),
                    )
                }
                for (s in 0 until innerCount) {
                    val baseAngle = ((s + 0.5f) / innerCount) * (2f * PI.toFloat())
                    add(
                        FireworkSpark(
                            angleRad = baseAngle,
                            speedFactor = 0.48f + rng.nextFloat() * 0.16f,
                            isInnerRing = true,
                            twinkleSpeed = 15f + rng.nextFloat() * 8f,
                            twinklePhase = rng.nextFloat() * (2f * PI.toFloat()),
                            radiusDp = 1.6f + rng.nextFloat() * 0.8f,
                        ),
                    )
                }
            }
            FireworkShell(
                burstXFraction = bx,
                burstYFraction = by,
                launchOffsetXFraction = (rng.nextFloat() - 0.5f) * 0.08f,
                cyclePeriodSec = 3.1f + (idx % 4) * 0.45f,
                phaseOffsetSec = idx * 0.52f,
                launchDurationSec = 0.58f,
                burstDurationSec = 1.85f,
                maxRadiusDp = 58f + (idx % 3) * 14f,
                primaryColor = primary,
                secondaryColor = secondary,
                sparks = sparks,
            )
        }
    }

    // Lifecycle & schedule controller for ON_OPEN, ALWAYS, and PERIODIC modes
    LaunchedEffect(mode, intervalSeconds, previewTrigger, scaleWakeCount) {
        if (!hasCompletedFirstLaunchDelay) {
            // Let Home screen finish initial layout and first paint before launching fireworks
            delay(220L)
            hasCompletedFirstLaunchDelay = true
        }
        when (mode) {
            SnowfallMode.ALWAYS -> {
                isCelebrating = true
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
                isCelebrating = true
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
                isCelebrating = false
            }

            SnowfallMode.PERIODIC -> {
                val waitDurationMs = intervalSeconds.coerceIn(10, 600) * 1_000L
                while (true) {
                    isCelebrating = true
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
                    isCelebrating = false
                    delay(waitDurationMs)
                }
            }
        }
    }

    // Frame-synced motion loop: automatically pauses during idle periods for zero CPU/GPU drain
    LaunchedEffect(isCelebrating) {
        lastFrameNanos = 0L
        if (!isCelebrating) return@LaunchedEffect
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

    if (!isCelebrating) return

    val clampedScale = scale.coerceIn(0.5f, 2.2f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = overlayAlpha.value
            }
            .testTag("new_year_fireworks_overlay"),
    ) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val t = elapsedSeconds
        val densityPx = density

        for (i in shells.indices) {
            val shell = shells[i]
            val shifted = t + shell.phaseOffsetSec
            val cycleIndex = (shifted / shell.cyclePeriodSec).toInt()
            val localTime = shifted - cycleIndex * shell.cyclePeriodSec

            // Subtle deterministic sky drift per cycle so repeated bursts feel organic
            val driftX = sin(cycleIndex * 2.13f + i * 1.4f) * 0.06f
            val driftY = cos(cycleIndex * 1.71f + i * 0.9f) * 0.035f
            val cx = ((shell.burstXFraction + driftX).coerceIn(0.10f, 0.90f)) * width
            val cy = ((shell.burstYFraction + driftY).coerceIn(0.08f, 0.46f)) * height

            if (localTime < shell.launchDurationSec) {
                // Phase 1: Ascending golden firework rocket with glowing comet tail
                val p = (localTime / shell.launchDurationSec).coerceIn(0f, 1f)
                val eased = 1f - (1f - p).pow(2.2f)
                val startX = cx + shell.launchOffsetXFraction * width
                val startY = (cy + height * 0.28f).coerceAtMost(height * 0.72f)
                val headX = startX + (cx - startX) * eased
                val headY = startY + (cy - startY) * eased

                val prevP = (p - 0.14f).coerceAtLeast(0f)
                val prevEased = 1f - (1f - prevP).pow(2.2f)
                val tailX = startX + (cx - startX) * prevEased
                val tailY = startY + (cy - startY) * prevEased

                val rocketAlpha = (0.35f + 0.65f * p) * (1f - 0.15f * p)
                val strokePx = 2.0f * clampedScale * densityPx
                drawLine(
                    color = FireworkGold.copy(alpha = rocketAlpha * 0.55f),
                    start = Offset(tailX, tailY),
                    end = Offset(headX, headY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = shell.primaryColor.copy(alpha = rocketAlpha * 0.42f),
                    radius = 4.8f * clampedScale * densityPx,
                    center = Offset(headX, headY),
                )
                drawCircle(
                    color = FireworkSparkWhite.copy(alpha = rocketAlpha),
                    radius = 2.0f * clampedScale * densityPx,
                    center = Offset(headX, headY),
                )
            } else {
                val burstAge = localTime - shell.launchDurationSec
                if (burstAge >= shell.burstDurationSec) continue

                // Phase 2: Radiant dual-ring chrysanthemum starburst + twinkling embers
                val p = (burstAge / shell.burstDurationSec).coerceIn(0f, 1f)
                val maxR = shell.maxRadiusDp * clampedScale * densityPx
                val expand = 1f - (1f - p).pow(2.5f)
                val prevP = (p - 0.085f).coerceAtLeast(0f)
                val prevExpand = 1f - (1f - prevP).pow(2.5f)
                val gravityDrop = 34f * clampedScale * densityPx * p * p
                val prevGravityDrop = 34f * clampedScale * densityPx * prevP * prevP

                // Detonation flash halo in the first 25% of the burst
                if (p < 0.28f) {
                    val flashStrength = 1f - (p / 0.28f)
                    val flashRadius = maxR * (0.18f + 0.45f * (p / 0.28f))
                    drawCircle(
                        color = shell.primaryColor.copy(alpha = flashStrength * 0.22f),
                        radius = flashRadius,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = FireworkSparkWhite.copy(alpha = flashStrength * 0.55f),
                        radius = flashRadius * 0.34f,
                        center = Offset(cx, cy),
                    )
                }

                val lifeAlpha = when {
                    p < 0.10f -> p / 0.10f
                    p < 0.62f -> 1f
                    else -> ((1f - p) / 0.38f).pow(1.4f)
                }.coerceIn(0f, 1f)

                for (s in shell.sparks.indices) {
                    val spark = shell.sparks[s]
                    val cosA = cos(spark.angleRad)
                    val sinA = sin(spark.angleRad)

                    val dist = maxR * spark.speedFactor * expand
                    val prevDist = maxR * spark.speedFactor * prevExpand

                    val sx = cx + cosA * dist
                    val sy = cy + sinA * dist + gravityDrop
                    val px = cx + cosA * prevDist
                    val py = cy + sinA * prevDist + prevGravityDrop

                    // Sparkling glitter shimmer intensifies during fade-out
                    val shimmer = if (p > 0.35f) {
                        0.62f + 0.38f * sin(t * spark.twinkleSpeed + spark.twinklePhase)
                    } else {
                        1f
                    }
                    val alpha = (lifeAlpha * shimmer).coerceIn(0f, 1f)
                    if (alpha <= 0.02f) continue

                    val color = if (spark.isInnerRing) shell.secondaryColor else shell.primaryColor
                    val sparkRadiusPx = spark.radiusDp * clampedScale * densityPx * (1f - 0.32f * p)

                    // Luminous comet streak
                    drawLine(
                        color = color.copy(alpha = alpha * 0.52f),
                        start = Offset(px, py),
                        end = Offset(sx, sy),
                        strokeWidth = (sparkRadiusPx * 1.15f).coerceAtLeast(1.1f),
                        cap = StrokeCap.Round,
                    )
                    // Soft glow halo
                    drawCircle(
                        color = color.copy(alpha = alpha * 0.24f),
                        radius = sparkRadiusPx * 2.2f,
                        center = Offset(sx, sy),
                    )
                    // Crisp bright spark tip
                    drawCircle(
                        color = color.copy(alpha = alpha * 0.92f),
                        radius = sparkRadiusPx,
                        center = Offset(sx, sy),
                    )
                    // Hot white core for extra brilliance
                    if (p < 0.72f) {
                        drawCircle(
                            color = FireworkSparkWhite.copy(alpha = alpha * 0.85f),
                            radius = sparkRadiusPx * 0.48f,
                            center = Offset(sx, sy),
                        )
                    }
                }
            }
        }
    }
}
