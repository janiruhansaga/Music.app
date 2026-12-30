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

private enum class FireworkStyle {
    CHRYSANTHEMUM,
    GOLDEN_WILLOW,
    BROCADE_CRACKLE,
    DOUBLE_RING,
}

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
    val style: FireworkStyle,
    val primaryColor: Color,
    val secondaryColor: Color,
    val sparks: List<FireworkSpark>,
)

private val FireworkGold = Color(0xFFFFD740)
private val FireworkChampagne = Color(0xFFFFF3B0)
private val FireworkAmber = Color(0xFFFF9E2C)
private val FireworkMagenta = Color(0xFFFF3EB5)
private val FireworkViolet = Color(0xFFB56CFF)
private val FireworkCyan = Color(0xFF00F0FF)
private val FireworkSapphire = Color(0xFF4CA8FF)
private val FireworkCoral = Color(0xFFFF4D6D)
private val FireworkEmerald = Color(0xFF2EE8A5)
private val FireworkSparkWhite = Color(0xFFFFFDF7)

/**
 * High-performance, spectacular New Year fireworks ("Mal Wedi") overlay with zero per-frame
 * allocations and zero recompositions during motion:
 * - 12 multi-style shells (Chrysanthemum, Golden Willow, Brocade Crackle, Double Ring).
 * - Ascending golden rocket trails with glowing heads followed by rich radial bursts,
 *   vivid detonation flash halos, gravity-drooping willow tails, and crackling glitter embers.
 * - Hardware graphicsLayer isolation & automatic idle pause for battery-friendly performance.
 */
@Composable
fun NewYearFireworksOverlay(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    mode: SnowfallMode = SnowfallMode.ON_OPEN,
    intervalSeconds: Int = 30,
    scale: Float = 1.0f,
    previewTrigger: Int = 0,
    holdDurationMs: Long = 7_500L,
    periodicBurstMs: Long = 7_500L,
    fadeInDurationMs: Int = 420,
    fadeOutDurationMs: Int = 950,
) {
    if (!enabled) return

    val overlayAlpha = remember { Animatable(0f) }
    var isCelebrating by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }
    var scaleWakeCount by remember { mutableIntStateOf(0) }
    var lastObservedScale by remember { mutableFloatStateOf(scale) }
    var hasCompletedFirstLaunchDelay by remember { mutableStateOf(false) }

    // Wake a preview burst when user adjusts the burst-size slider while idle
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
            FireworkGold to FireworkChampagne,
            FireworkAmber to FireworkCoral,
            FireworkViolet to FireworkGold,
            FireworkEmerald to FireworkChampagne,
            FireworkCoral to FireworkSapphire,
            FireworkSapphire to FireworkMagenta,
            FireworkGold to FireworkCyan,
            FireworkMagenta to FireworkChampagne,
            FireworkCyan to FireworkViolet,
        )
        val anchorCoords = listOf(
            0.20f to 0.14f,
            0.80f to 0.13f,
            0.50f to 0.11f,
            0.14f to 0.28f,
            0.86f to 0.27f,
            0.35f to 0.22f,
            0.66f to 0.21f,
            0.24f to 0.42f,
            0.76f to 0.40f,
            0.50f to 0.34f,
            0.18f to 0.52f,
            0.82f to 0.50f,
        )
        val styles = FireworkStyle.entries
        List(anchorCoords.size) { idx ->
            val (bx, by) = anchorCoords[idx]
            val (primary, secondary) = palettes[idx % palettes.size]
            val style = styles[idx % styles.size]
            val outerCount = when (style) {
                FireworkStyle.CHRYSANTHEMUM -> 26
                FireworkStyle.GOLDEN_WILLOW -> 24
                FireworkStyle.BROCADE_CRACKLE -> 22
                FireworkStyle.DOUBLE_RING -> 20
            }
            val innerCount = when (style) {
                FireworkStyle.DOUBLE_RING -> 14
                FireworkStyle.CHRYSANTHEMUM -> 12
                else -> 10
            }
            val sparks = buildList(outerCount + innerCount) {
                for (s in 0 until outerCount) {
                    val baseAngle = (s.toFloat() / outerCount) * (2f * PI.toFloat())
                    val jitter = if (style == FireworkStyle.DOUBLE_RING) 0.04f else 0.15f
                    add(
                        FireworkSpark(
                            angleRad = baseAngle + (rng.nextFloat() - 0.5f) * jitter,
                            speedFactor = when (style) {
                                FireworkStyle.DOUBLE_RING -> 0.94f + rng.nextFloat() * 0.10f
                                FireworkStyle.GOLDEN_WILLOW -> 0.72f + rng.nextFloat() * 0.36f
                                else -> 0.80f + rng.nextFloat() * 0.30f
                            },
                            isInnerRing = false,
                            twinkleSpeed = 14f + rng.nextFloat() * 14f,
                            twinklePhase = rng.nextFloat() * (2f * PI.toFloat()),
                            radiusDp = 2.2f + rng.nextFloat() * 1.2f,
                        ),
                    )
                }
                for (s in 0 until innerCount) {
                    val baseAngle = ((s + 0.5f) / innerCount) * (2f * PI.toFloat())
                    add(
                        FireworkSpark(
                            angleRad = baseAngle,
                            speedFactor = 0.46f + rng.nextFloat() * 0.18f,
                            isInnerRing = true,
                            twinkleSpeed = 18f + rng.nextFloat() * 10f,
                            twinklePhase = rng.nextFloat() * (2f * PI.toFloat()),
                            radiusDp = 1.8f + rng.nextFloat() * 0.9f,
                        ),
                    )
                }
            }
            FireworkShell(
                burstXFraction = bx,
                burstYFraction = by,
                launchOffsetXFraction = (rng.nextFloat() - 0.5f) * 0.10f,
                cyclePeriodSec = 2.65f + (idx % 4) * 0.38f,
                phaseOffsetSec = idx * 0.34f,
                launchDurationSec = 0.52f,
                burstDurationSec = if (style == FireworkStyle.GOLDEN_WILLOW) 2.15f else 1.85f,
                maxRadiusDp = 68f + (idx % 3) * 18f,
                style = style,
                primaryColor = primary,
                secondaryColor = secondary,
                sparks = sparks,
            )
        }
    }

    // Lifecycle & schedule controller for ON_OPEN, ALWAYS, and PERIODIC modes
    LaunchedEffect(mode, intervalSeconds, previewTrigger, scaleWakeCount) {
        if (!hasCompletedFirstLaunchDelay) {
            delay(180L)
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

            val driftX = sin(cycleIndex * 2.13f + i * 1.4f) * 0.065f
            val driftY = cos(cycleIndex * 1.71f + i * 0.9f) * 0.04f
            val cx = ((shell.burstXFraction + driftX).coerceIn(0.08f, 0.92f)) * width
            val cy = ((shell.burstYFraction + driftY).coerceIn(0.06f, 0.56f)) * height

            if (localTime < shell.launchDurationSec) {
                // Phase 1: Ascending golden firework rocket with bright glowing comet tail
                val p = (localTime / shell.launchDurationSec).coerceIn(0f, 1f)
                val eased = 1f - (1f - p).pow(2.2f)
                val startX = cx + shell.launchOffsetXFraction * width
                val startY = (cy + height * 0.34f).coerceAtMost(height * 0.85f)
                val headX = startX + (cx - startX) * eased
                val headY = startY + (cy - startY) * eased

                val prevP = (p - 0.16f).coerceAtLeast(0f)
                val prevEased = 1f - (1f - prevP).pow(2.2f)
                val tailX = startX + (cx - startX) * prevEased
                val tailY = startY + (cy - startY) * prevEased

                val rocketAlpha = (0.45f + 0.55f * p) * (1f - 0.10f * p)
                val strokePx = 2.4f * clampedScale * densityPx
                drawLine(
                    color = FireworkGold.copy(alpha = rocketAlpha * 0.72f),
                    start = Offset(tailX, tailY),
                    end = Offset(headX, headY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = shell.primaryColor.copy(alpha = rocketAlpha * 0.48f),
                    radius = 5.8f * clampedScale * densityPx,
                    center = Offset(headX, headY),
                )
                drawCircle(
                    color = FireworkSparkWhite.copy(alpha = rocketAlpha),
                    radius = 2.3f * clampedScale * densityPx,
                    center = Offset(headX, headY),
                )
            } else {
                val burstAge = localTime - shell.launchDurationSec
                if (burstAge >= shell.burstDurationSec) continue

                val p = (burstAge / shell.burstDurationSec).coerceIn(0f, 1f)
                val maxR = shell.maxRadiusDp * clampedScale * densityPx
                val expand = 1f - (1f - p).pow(2.6f)
                val trailStep = if (shell.style == FireworkStyle.GOLDEN_WILLOW) 0.15f else 0.095f
                val prevP = (p - trailStep).coerceAtLeast(0f)
                val prevExpand = 1f - (1f - prevP).pow(2.6f)
                val gravityBase = if (shell.style == FireworkStyle.GOLDEN_WILLOW) 68f else 38f
                val gravityDrop = gravityBase * clampedScale * densityPx * p * p
                val prevGravityDrop = gravityBase * clampedScale * densityPx * prevP * prevP

                // Radiant detonation flash halo
                if (p < 0.28f) {
                    val flashStrength = 1f - (p / 0.28f)
                    val flashRadius = maxR * (0.22f + 0.52f * (p / 0.28f))
                    drawCircle(
                        color = shell.primaryColor.copy(alpha = flashStrength * 0.28f),
                        radius = flashRadius,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = FireworkSparkWhite.copy(alpha = flashStrength * 0.65f),
                        radius = flashRadius * 0.36f,
                        center = Offset(cx, cy),
                    )
                }

                val lifeAlpha = when {
                    p < 0.08f -> p / 0.08f
                    p < 0.62f -> 1f
                    else -> ((1f - p) / 0.38f).pow(1.35f)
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

                    val shimmer = if (p > 0.30f) {
                        val wave = sin(t * spark.twinkleSpeed + spark.twinklePhase)
                        if (shell.style == FireworkStyle.BROCADE_CRACKLE && p > 0.55f) {
                            if (wave > 0.25f) 1.0f else 0.18f
                        } else {
                            0.58f + 0.42f * wave
                        }
                    } else {
                        1f
                    }
                    val alpha = (lifeAlpha * shimmer).coerceIn(0f, 1f)
                    if (alpha <= 0.02f) continue

                    val color = when {
                        shell.style == FireworkStyle.GOLDEN_WILLOW && !spark.isInnerRing -> FireworkGold
                        spark.isInnerRing -> shell.secondaryColor
                        else -> shell.primaryColor
                    }
                    val sparkRadiusPx = spark.radiusDp * clampedScale * densityPx * (1f - 0.28f * p)

                    // Luminous comet streak
                    drawLine(
                        color = color.copy(alpha = alpha * 0.62f),
                        start = Offset(px, py),
                        end = Offset(sx, sy),
                        strokeWidth = (sparkRadiusPx * 1.2f).coerceAtLeast(1.2f),
                        cap = StrokeCap.Round,
                    )
                    // Vibrant outer glow halo
                    drawCircle(
                        color = color.copy(alpha = alpha * 0.30f),
                        radius = sparkRadiusPx * 2.5f,
                        center = Offset(sx, sy),
                    )
                    // Crisp bright spark tip
                    drawCircle(
                        color = color.copy(alpha = alpha * 0.96f),
                        radius = sparkRadiusPx,
                        center = Offset(sx, sy),
                    )
                    // Hot white core
                    if (p < 0.78f) {
                        drawCircle(
                            color = FireworkSparkWhite.copy(alpha = alpha * 0.88f),
                            radius = sparkRadiusPx * 0.48f,
                            center = Offset(sx, sy),
                        )
                    }
                }
            }
        }
    }
}
