package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class SnowPuffSpec(
    val triggerTimeSec: Float,
    val originXFraction: Float,
    val yJitterDp: Float,
    val driftXPerSecDp: Float,
    val driftYPerSecDp: Float,
    val maxRadiusDp: Float,
    val lifeSec: Float,
)

/**
 * Non-blocking festive app-open snowman cameo:
 * 1. Hops cheerfully in from the left edge toward the middle-left of the screen.
 * 2. Pauses, blinks, and waves his branch hand warmly with tiny snow sparkles.
 * 3. Leans forward and dashes briskly across the middle of the app, scarf streaming behind him
 *    with a trail of soft snow puffs, before disappearing cleanly off the right edge.
 *
 * Calls [onFinished] once completed so the host can remove it from composition (zero idle overhead).
 */
@Composable
fun SnowmanIntroOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalDurationSec = 4.65f
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }

    // Pre-computed snow dust puffs emitted during hop-in and sprint-across phases
    val puffs = remember {
        buildList {
            // Hop-in puffs (0.10s .. 0.70s)
            for (i in 0 until 6) {
                val t = 0.12f + i * 0.10f
                val progress = (t / 0.78f).coerceIn(0f, 1f)
                val xFrac = -0.14f + progress * 0.38f
                add(
                    SnowPuffSpec(
                        triggerTimeSec = t,
                        originXFraction = xFrac - 0.03f,
                        yJitterDp = (i % 3 - 1) * 4f,
                        driftXPerSecDp = -34f - (i % 3) * 10f,
                        driftYPerSecDp = -16f - (i % 2) * 10f,
                        maxRadiusDp = 5.5f + (i % 3) * 2.2f,
                        lifeSec = 0.55f,
                    ),
                )
            }
            // Sprint-across puffs (2.38s .. 4.15s)
            for (i in 0 until 18) {
                val t = 2.38f + i * 0.095f
                val runProgress = ((t - 2.35f) / 1.85f).coerceIn(0f, 1f)
                val easedRun = runProgress * runProgress * (3f - 2f * runProgress)
                val xFrac = 0.24f + easedRun * 0.96f
                add(
                    SnowPuffSpec(
                        triggerTimeSec = t,
                        originXFraction = xFrac - 0.04f,
                        yJitterDp = ((i * 7) % 5 - 2) * 3.5f,
                        driftXPerSecDp = -58f - (i % 4) * 14f,
                        driftYPerSecDp = -22f - (i % 3) * 9f,
                        maxRadiusDp = 6.5f + (i % 4) * 2.4f,
                        lifeSec = 0.62f,
                    ),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        lastFrameNanos = 0L
        while (elapsedSec < totalDurationSec) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSec += dt
                }
                lastFrameNanos = frameNanos
            }
        }
        onFinished()
    }

    if (elapsedSec >= totalDurationSec) return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("snowman_intro_overlay"),
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val t = elapsedSec
        val groundY = h * 0.54f

        // Phase timings:
        // 0.00..0.78s : Hop in from left (-0.14 -> 0.24)
        // 0.78..2.35s : Stop & wave cheerfully
        // 2.35..4.20s : Lean forward & sprint across the middle (0.24 -> 1.20)
        // 4.20..4.65s : Fade out lingering snow puffs
        val enterEnd = 0.78f
        val waveEnd = 2.35f
        val runEnd = 4.20f

        val (xFraction, bounceHeightDp, bodyTiltDeg, runSpeedFactor, isWaving, waveWaveT) = when {
            t < enterEnd -> {
                val p = (t / enterEnd).coerceIn(0f, 1f)
                val easeOut = 1f - (1f - p) * (1f - p)
                val x = -0.14f + easeOut * 0.38f
                val hop = abs(sin(p * PI.toFloat() * 3f)) * 16f * (1f - p * 0.25f)
                val tilt = 7f * (1f - p * 0.5f)
                SnowmanPose(x, hop, tilt, 0.7f, false, 0f)
            }
            t < waveEnd -> {
                val waveElapsed = t - enterEnd
                // Gentle joyful breathing bob while waving
                val bob = abs(sin(waveElapsed * 3.8f)) * 3.5f
                val gentleSway = sin(waveElapsed * 4.5f) * 3.5f
                SnowmanPose(0.24f, bob, gentleSway, 0.1f, true, waveElapsed)
            }
            else -> {
                val p = ((t - waveEnd) / (runEnd - waveEnd)).coerceIn(0f, 1f)
                // Smooth acceleration into brisk dash across the middle
                val eased = p * p * (3f - 2f * p)
                val x = 0.24f + eased * 0.96f
                // Energetic fast running bounces
                val hop = abs(sin((t - waveEnd) * 14.5f)) * 22f
                val tilt = 13.5f + sin((t - waveEnd) * 14.5f) * 3f
                SnowmanPose(x, hop, tilt, 1.0f, false, 0f)
            }
        }

        val masterAlpha = when {
            t < 0.12f -> (t / 0.12f).coerceIn(0f, 1f)
            t > 4.25f -> (1f - (t - 4.25f) / (totalDurationSec - 4.25f)).coerceIn(0f, 1f)
            else -> 1f
        }

        // 1. Draw snow dust puff trail behind the snowman
        for (puff in puffs) {
            val age = t - puff.triggerTimeSec
            if (age in 0f..puff.lifeSec) {
                val lifeFrac = age / puff.lifeSec
                val puffAlpha = (1f - lifeFrac) * 0.78f * masterAlpha
                val radiusPx = (puff.maxRadiusDp * (0.45f + 0.75f * lifeFrac)).dp.toPx()
                val px = puff.originXFraction * w + (puff.driftXPerSecDp * age).dp.toPx()
                val py = groundY + puff.yJitterDp.dp.toPx() + (puff.driftYPerSecDp * age).dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFFFFF).copy(alpha = puffAlpha),
                            Color(0xFFD6EAFF).copy(alpha = puffAlpha * 0.45f),
                            Color.Transparent,
                        ),
                        center = Offset(px, py),
                        radius = radiusPx * 1.5f,
                    ),
                    radius = radiusPx * 1.5f,
                    center = Offset(px, py),
                )
            }
        }

        // 2. Draw snowman while within or near screen bounds
        val centerX = xFraction * w
        val snowmanScale = (minOf(w, h) / 390.dp.toPx()).coerceIn(0.85f, 1.25f)
        if (centerX > -120.dp.toPx() && centerX < w + 120.dp.toPx()) {
            val bouncePx = bounceHeightDp.dp.toPx() * snowmanScale
            val baseY = groundY - bouncePx

            // Soft ground shadow directly beneath the snowman (shrinks slightly when jumping up)
            val shadowScale = (1f - (bounceHeightDp / 55f)).coerceIn(0.55f, 1f)
            val shadowW = 58.dp.toPx() * snowmanScale * shadowScale
            val shadowH = 14.dp.toPx() * snowmanScale * shadowScale
            drawOval(
                color = Color(0xFF0A1426).copy(alpha = 0.34f * shadowScale * masterAlpha),
                topLeft = Offset(centerX - shadowW / 2f, groundY - shadowH / 2f + 4.dp.toPx()),
                size = Size(shadowW, shadowH),
            )

            // Blink naturally once during the wave phase (~1.42s..1.55s)
            val isBlinking = t in 1.40f..1.53f

            drawAnimatedSnowman(
                anchor = Offset(centerX, baseY),
                scale = snowmanScale,
                tiltDeg = bodyTiltDeg,
                timeSec = t,
                runSpeedFactor = runSpeedFactor,
                isWaving = isWaving,
                waveTimeSec = waveWaveT,
                isBlinking = isBlinking,
                alpha = masterAlpha,
            )
        }
    }
}

private data class SnowmanPose(
    val xFraction: Float,
    val bounceHeightDp: Float,
    val bodyTiltDeg: Float,
    val runSpeedFactor: Float,
    val isWaving: Boolean,
    val waveTimeSec: Float,
)

private fun DrawScope.drawAnimatedSnowman(
    anchor: Offset,
    scale: Float,
    tiltDeg: Float,
    timeSec: Float,
    runSpeedFactor: Float,
    isWaving: Boolean,
    waveTimeSec: Float,
    isBlinking: Boolean,
    alpha: Float,
) {
    val u = 1.dp.toPx() * scale // scaled logical unit

    withTransform({
        translate(left = anchor.x, top = anchor.y)
        rotate(degrees = tiltDeg, pivot = Offset.Zero)
    }) {
        val bottomR = 26f * u
        val midR = 19.5f * u
        val headR = 14.5f * u

        val bottomCenter = Offset(0f, -bottomR + 3f * u)
        val midCenter = Offset(0f, bottomCenter.y - bottomR - midR * 0.56f)
        val headCenter = Offset(0f, midCenter.y - midR - headR * 0.62f)

        val woodColor = Color(0xFF6E472B).copy(alpha = alpha)
        val scarfRed = Color(0xFFE53935).copy(alpha = alpha)
        val scarfStripe = Color(0xFFFFD54F).copy(alpha = alpha)

        // --- Back (left) twig arm ---
        val backArmAngle = if (isWaving) {
            28f + sin(waveTimeSec * 4.5f) * 6f
        } else {
            // Pumping opposite to front arm while running
            24f + sin(timeSec * 14.5f + PI.toFloat()) * 36f * runSpeedFactor
        }
        val backShoulder = Offset(midCenter.x - midR * 0.72f, midCenter.y - 3f * u)
        rotate(degrees = backArmAngle, pivot = backShoulder) {
            val elbow = Offset(backShoulder.x - 16f * u, backShoulder.y - 5f * u)
            val hand = Offset(backShoulder.x - 28f * u, backShoulder.y - 12f * u)
            drawLine(woodColor, backShoulder, elbow, strokeWidth = 3.2f * u, cap = StrokeCap.Round)
            drawLine(woodColor, elbow, hand, strokeWidth = 2.6f * u, cap = StrokeCap.Round)
            drawLine(woodColor, hand, Offset(hand.x - 5f * u, hand.y - 5f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
            drawLine(woodColor, hand, Offset(hand.x - 6f * u, hand.y + 2f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
        }

        // --- Flowing Scarf Tails (drawn behind neck, streaming left when dashing right) ---
        val flutter = sin(timeSec * (8f + runSpeedFactor * 10f)) * (4f + runSpeedFactor * 5f) * u
        val streamLen = (18f + runSpeedFactor * 22f) * u
        val neckY = midCenter.y - midR * 0.78f
        val tailPath = Path().apply {
            moveTo(-4f * u, neckY + 1f * u)
            quadraticTo(
                -streamLen * 0.55f,
                neckY - 2f * u + flutter * 0.6f,
                -streamLen,
                neckY + 7f * u + flutter,
            )
            lineTo(-streamLen + 2f * u, neckY + 14f * u + flutter)
            quadraticTo(
                -streamLen * 0.45f,
                neckY + 7f * u + flutter * 0.5f,
                -2f * u,
                neckY + 7f * u,
            )
            close()
        }
        drawPath(path = tailPath, color = Color(0xFFC62828).copy(alpha = alpha))

        // --- Snowball Body Tiers (3D icy shading) ---
        drawSnowball(bottomCenter, bottomR, alpha)
        drawSnowball(midCenter, midR, alpha)

        // Glossy coal buttons on torso
        val coalColor = Color(0xFF1F2733).copy(alpha = alpha)
        listOf(-5f * u, 2.5f * u, 10f * u).forEach { dy ->
            val btnCenter = Offset(midCenter.x + 5.5f * u, midCenter.y + dy)
            drawCircle(coalColor, radius = 2.6f * u, center = btnCenter)
            drawCircle(
                Color.White.copy(alpha = 0.55f * alpha),
                radius = 0.8f * u,
                center = Offset(btnCenter.x - 0.8f * u, btnCenter.y - 0.8f * u),
            )
        }

        // --- Head ---
        drawSnowball(headCenter, headR, alpha)

        // --- Cozy Scarf Collar around neck ---
        drawRoundRect(
            color = scarfRed,
            topLeft = Offset(headCenter.x - headR * 0.86f, neckY - 3.5f * u),
            size = Size(headR * 1.72f, 7.5f * u),
            cornerRadius = CornerRadius(4f * u, 4f * u),
        )
        // Festive gold stripe on scarf collar
        drawLine(
            color = scarfStripe,
            start = Offset(headCenter.x - headR * 0.72f, neckY + 0.3f * u),
            end = Offset(headCenter.x + headR * 0.72f, neckY + 0.3f * u),
            strokeWidth = 1.6f * u,
            cap = StrokeCap.Round,
        )

        // --- Expressive Face (facing slightly right/toward viewer) ---
        // Soft rosy cheeks
        drawCircle(
            color = Color(0xFFFF7AA2).copy(alpha = 0.38f * alpha),
            radius = 3.4f * u,
            center = Offset(headCenter.x - 1.5f * u, headCenter.y + 3.2f * u),
        )
        drawCircle(
            color = Color(0xFFFF7AA2).copy(alpha = 0.38f * alpha),
            radius = 3.2f * u,
            center = Offset(headCenter.x + 9.8f * u, headCenter.y + 2.8f * u),
        )

        // Eyes (blink smoothly during wave)
        val leftEye = Offset(headCenter.x + 1.2f * u, headCenter.y - 2.6f * u)
        val rightEye = Offset(headCenter.x + 8.0f * u, headCenter.y - 2.8f * u)
        if (isBlinking) {
            drawLine(
                color = coalColor,
                start = Offset(leftEye.x - 2f * u, leftEye.y),
                end = Offset(leftEye.x + 2f * u, leftEye.y),
                strokeWidth = 1.8f * u,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = coalColor,
                start = Offset(rightEye.x - 2f * u, rightEye.y),
                end = Offset(rightEye.x + 2f * u, rightEye.y),
                strokeWidth = 1.8f * u,
                cap = StrokeCap.Round,
            )
        } else {
            drawCircle(coalColor, radius = 2.1f * u, center = leftEye)
            drawCircle(Color.White.copy(alpha = 0.9f * alpha), radius = 0.75f * u, center = Offset(leftEye.x - 0.6f * u, leftEye.y - 0.7f * u))
            drawCircle(coalColor, radius = 2.0f * u, center = rightEye)
            drawCircle(Color.White.copy(alpha = 0.9f * alpha), radius = 0.7f * u, center = Offset(rightEye.x - 0.5f * u, rightEye.y - 0.7f * u))
        }

        // Cute coal-dot smile
        val smilePoints = listOf(
            Offset(headCenter.x + 0.2f * u, headCenter.y + 5.2f * u),
            Offset(headCenter.x + 2.8f * u, headCenter.y + 6.8f * u),
            Offset(headCenter.x + 5.8f * u, headCenter.y + 6.9f * u),
            Offset(headCenter.x + 8.5f * u, headCenter.y + 5.4f * u),
        )
        smilePoints.forEach { pt ->
            drawCircle(coalColor, radius = 1.15f * u, center = pt)
        }

        // Bright 3D carrot nose pointing playfully forward-right
        val nosePath = Path().apply {
            moveTo(headCenter.x + 5.2f * u, headCenter.y - 0.5f * u)
            lineTo(headCenter.x + 17.5f * u, headCenter.y + 1.4f * u)
            lineTo(headCenter.x + 5.0f * u, headCenter.y + 3.4f * u)
            close()
        }
        drawPath(
            path = nosePath,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFFF9800).copy(alpha = alpha),
                    Color(0xFFFF5722).copy(alpha = alpha),
                ),
                start = Offset(headCenter.x + 5f * u, headCenter.y),
                end = Offset(headCenter.x + 18f * u, headCenter.y + 2f * u),
            ),
        )

        // --- Jaunty Top Hat with Red Band & Holly ---
        val hatPivot = Offset(headCenter.x - 1f * u, headCenter.y - headR * 0.85f)
        val hatTilt = -10f + if (isWaving) sin(waveTimeSec * 6f) * 4f else sin(timeSec * 14.5f) * 3.5f
        rotate(degrees = hatTilt, pivot = hatPivot) {
            val hatColor = Color(0xFF232B3A).copy(alpha = alpha)
            // Brim
            drawRoundRect(
                color = hatColor,
                topLeft = Offset(hatPivot.x - 17f * u, hatPivot.y - 2.5f * u),
                size = Size(34f * u, 5f * u),
                cornerRadius = CornerRadius(2.5f * u, 2.5f * u),
            )
            // Crown
            drawRoundRect(
                color = hatColor,
                topLeft = Offset(hatPivot.x - 11.5f * u, hatPivot.y - 20f * u),
                size = Size(23f * u, 18.5f * u),
                cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
            )
            // Red ribbon band
            drawRect(
                color = scarfRed,
                topLeft = Offset(hatPivot.x - 11.5f * u, hatPivot.y - 6.5f * u),
                size = Size(23f * u, 4.2f * u),
            )
            // Tiny green holly leaf + bright berry
            drawOval(
                color = Color(0xFF43A047).copy(alpha = alpha),
                topLeft = Offset(hatPivot.x + 4.5f * u, hatPivot.y - 9.5f * u),
                size = Size(6.5f * u, 3.5f * u),
            )
            drawCircle(
                color = Color(0xFFFF5252).copy(alpha = alpha),
                radius = 1.9f * u,
                center = Offset(hatPivot.x + 6f * u, hatPivot.y - 6.2f * u),
            )
        }

        // --- Front (right) Waving / Pumping Twig Arm ---
        val frontShoulder = Offset(midCenter.x + midR * 0.72f, midCenter.y - 3f * u)
        if (isWaving) {
            // Raise arm high & wave enthusiastically back and forth (~3.5 waves!)
            val waveSwing = sin(waveTimeSec * 13.5f) * 26f
            val armBaseAngle = -54f + waveSwing
            rotate(degrees = armBaseAngle, pivot = frontShoulder) {
                val elbow = Offset(frontShoulder.x + 15f * u, frontShoulder.y - 6f * u)
                val hand = Offset(frontShoulder.x + 28f * u, frontShoulder.y - 16f * u)
                drawLine(woodColor, frontShoulder, elbow, strokeWidth = 3.3f * u, cap = StrokeCap.Round)
                drawLine(woodColor, elbow, hand, strokeWidth = 2.7f * u, cap = StrokeCap.Round)
                // Friendly spread twig fingers
                drawLine(woodColor, hand, Offset(hand.x + 6f * u, hand.y - 6f * u), strokeWidth = 2.1f * u, cap = StrokeCap.Round)
                drawLine(woodColor, hand, Offset(hand.x + 8f * u, hand.y - 1f * u), strokeWidth = 2.1f * u, cap = StrokeCap.Round)
                drawLine(woodColor, hand, Offset(hand.x + 5f * u, hand.y + 4f * u), strokeWidth = 2.0f * u, cap = StrokeCap.Round)

                // Cheerful motion lines / sparkle glint around waving hand
                val sparkleAlpha = (0.45f + 0.55f * abs(sin(waveTimeSec * 13.5f))) * alpha
                val glintPos = Offset(hand.x + 11f * u, hand.y - 9f * u)
                drawSparkleStar(glintPos, radius = 5.5f * u, color = Color(0xFFFFF59D).copy(alpha = sparkleAlpha))
                drawArc(
                    color = Color(0xFFE3F2FD).copy(alpha = sparkleAlpha * 0.85f),
                    startAngle = -65f,
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(hand.x - 4f * u, hand.y - 16f * u),
                    size = Size(20f * u, 20f * u),
                    style = Stroke(width = 1.8f * u, cap = StrokeCap.Round),
                )
            }
        } else {
            // Energetic arm swing while hopping in or sprinting across
            val pumpAngle = -14f + sin(timeSec * 14.5f) * 38f * runSpeedFactor
            rotate(degrees = pumpAngle, pivot = frontShoulder) {
                val elbow = Offset(frontShoulder.x + 15f * u, frontShoulder.y - 2f * u)
                val hand = Offset(frontShoulder.x + 26f * u, frontShoulder.y - 8f * u)
                drawLine(woodColor, frontShoulder, elbow, strokeWidth = 3.2f * u, cap = StrokeCap.Round)
                drawLine(woodColor, elbow, hand, strokeWidth = 2.6f * u, cap = StrokeCap.Round)
                drawLine(woodColor, hand, Offset(hand.x + 5f * u, hand.y - 4f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawLine(woodColor, hand, Offset(hand.x + 6f * u, hand.y + 2f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawSnowball(
    center: Offset,
    radius: Float,
    alpha: Float,
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFFFFF).copy(alpha = alpha),
                Color(0xFFEBF5FF).copy(alpha = alpha),
                Color(0xFFC4DDF8).copy(alpha = alpha),
            ),
            center = Offset(center.x - radius * 0.28f, center.y - radius * 0.30f),
            radius = radius * 1.35f,
        ),
        radius = radius,
        center = center,
    )
    // Subtle crisp icy rim highlight so the snowman stands out on both light and dark album art
    drawCircle(
        color = Color(0xFF9AC0E8).copy(alpha = 0.45f * alpha),
        radius = radius,
        center = center,
        style = Stroke(width = 1.2f),
    )
}

private fun DrawScope.drawSparkleStar(
    center: Offset,
    radius: Float,
    color: Color,
) {
    for (i in 0 until 4) {
        val angle = i * (PI.toFloat() / 4f)
        val len = if (i % 2 == 0) radius else radius * 0.55f
        val dx = cos(angle) * len
        val dy = sin(angle) * len
        drawLine(
            color = color,
            start = Offset(center.x - dx, center.y - dy),
            end = Offset(center.x + dx, center.y + dy),
            strokeWidth = 1.8f,
            cap = StrokeCap.Round,
        )
    }
}
