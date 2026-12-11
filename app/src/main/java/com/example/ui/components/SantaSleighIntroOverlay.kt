package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class StardustParticle(
    val trailOffsetFrac: Float, // 0..1 behind the sleigh
    val ySpreadU: Float,
    val radiusU: Float,
    val twinkleSpeed: Float,
    val phase: Float,
    val isGoldStar: Boolean,
    val driftDownU: Float,
)

private data class ReindeerAnchor(
    val dxU: Float,
    val dyU: Float,
    val phaseOffset: Float,
    val isRudolph: Boolean,
    val coatTint: Color,
)

private val REINDEER_CONFIGS = arrayOf(
    ReindeerAnchor(dxU = 78f, dyU = 4f, phaseOffset = 0.0f, isRudolph = false, coatTint = Color(0xFF8D5524)),
    ReindeerAnchor(dxU = 132f, dyU = -5f, phaseOffset = 1.35f, isRudolph = false, coatTint = Color(0xFF9C602D)),
    ReindeerAnchor(dxU = 186f, dyU = 1f, phaseOffset = 2.65f, isRudolph = true, coatTint = Color(0xFFA76632)),
)

/**
 * Reusable geometry & brush cache so SantaSleighIntroOverlay allocates ZERO Paths,
 * ZERO Shaders, and ZERO Lists per frame during the 60fps flight animation.
 */
private class SantaGeometryCache {
    var cachedU: Float = -1f

    // Reusable dynamic paths (reset each frame instead of allocating new native SkPath objects)
    val ribbonPath = Path()
    val reinPath = Path()
    val hatTailPath = Path()

    // Static sculpted paths built once per scale `u`
    val torsoPath = Path()
    val neckPath = Path()
    val earPath = Path()
    val runnerPath = Path()
    val hatPath = Path()
    val hullPath = Path()
    val trimPath = Path()

    // Cached vertical gradient brush for sleigh hull (rebuilt only when `u` changes)
    var hullBrush: Brush = Brush.verticalGradient(listOf(Color(0xFFD32F2F), Color(0xFF9A1B1B)))

    // Pre-allocated harness point coordinates (3 reindeer: x0,y0, x1,y1, x2,y2)
    val harnessX = FloatArray(3)
    val harnessY = FloatArray(3)

    fun ensureScale(u: Float) {
        if (abs(cachedU - u) < 0.001f) return
        cachedU = u

        torsoPath.reset()
        torsoPath.moveTo(-18f * u, -1f * u)
        torsoPath.cubicTo(-16f * u, -9.5f * u, 6f * u, -10f * u, 14f * u, -5f * u)
        torsoPath.cubicTo(18f * u, -2f * u, 17f * u, 6.5f * u, 10f * u, 7.5f * u)
        torsoPath.cubicTo(1f * u, 8.5f * u, -10f * u, 8.5f * u, -16f * u, 5.5f * u)
        torsoPath.cubicTo(-20f * u, 3.5f * u, -20f * u, 0.5f * u, -18f * u, -1f * u)
        torsoPath.close()

        neckPath.reset()
        neckPath.moveTo(8f * u, -4f * u)
        neckPath.quadraticTo(14f * u, -14f * u, 18.5f * u, -19f * u)
        neckPath.lineTo(24.5f * u, -16f * u)
        neckPath.quadraticTo(20f * u, -8f * u, 15.5f * u, 2f * u)
        neckPath.close()

        val headX = 23.5f * u
        val headY = -18.5f * u
        earPath.reset()
        earPath.moveTo(headX - 3.5f * u, headY - 4f * u)
        earPath.lineTo(headX - 7.5f * u, headY - 9.5f * u)
        earPath.lineTo(headX - 0.5f * u, headY - 5.2f * u)
        earPath.close()

        runnerPath.reset()
        runnerPath.moveTo(-54f * u, 16f * u)
        runnerPath.lineTo(24f * u, 16f * u)
        runnerPath.cubicTo(36f * u, 16f * u, 42f * u, 8f * u, 37f * u, 1f * u)
        runnerPath.cubicTo(34f * u, -2.5f * u, 28f * u, -0.5f * u, 29f * u, 3.5f * u)

        val santaHeadX = -4f * u
        val santaHeadY = -33.5f * u
        hatPath.reset()
        hatPath.moveTo(santaHeadX - 8.5f * u, santaHeadY - 4.5f * u)
        hatPath.quadraticTo(santaHeadX - 4f * u, santaHeadY - 16f * u, santaHeadX + 7.5f * u, santaHeadY - 6.5f * u)
        hatPath.close()

        hullPath.reset()
        hullPath.moveTo(-54f * u, -20f * u)
        hullPath.cubicTo(-46f * u, -16f * u, -40f * u, -6f * u, -22f * u, -7f * u)
        hullPath.lineTo(6f * u, -7f * u)
        hullPath.cubicTo(16f * u, -7f * u, 22f * u, -17f * u, 30f * u, -16f * u)
        hullPath.cubicTo(34f * u, -15f * u, 32f * u, -7f * u, 25f * u, 3f * u)
        hullPath.cubicTo(19f * u, 10f * u, 12f * u, 11f * u, -6f * u, 11f * u)
        hullPath.lineTo(-34f * u, 11f * u)
        hullPath.cubicTo(-47f * u, 11f * u, -57f * u, -5f * u, -54f * u, -20f * u)
        hullPath.close()

        trimPath.reset()
        trimPath.moveTo(-54f * u, -20f * u)
        trimPath.cubicTo(-46f * u, -16f * u, -40f * u, -6f * u, -22f * u, -7f * u)
        trimPath.lineTo(6f * u, -7f * u)
        trimPath.cubicTo(16f * u, -7f * u, 22f * u, -17f * u, 30f * u, -16f * u)

        hullBrush = Brush.verticalGradient(
            colors = listOf(Color(0xFFD32F2F), Color(0xFF9A1B1B)),
            startY = -20f * u,
            endY = 12f * u,
        )
    }
}

/**
 * High-performance festive app-open spectacle: Santa Claus in his ornate crimson-and-gold sleigh
 * pulled by 3 articulated galloping reindeer (led by glowing-nosed Rudolph), gliding smoothly across
 * the screen with a sparkling golden stardust wake.
 *
 * Engineered for zero launch freeze & silky 60fps:
 * - Waits 380ms so the initial Home screen frame renders & settles first.
 * - Zero recompositions during playback (clock is read strictly inside the Draw phase).
 * - Zero per-frame Path or GPU Shader allocations via [SantaGeometryCache].
 * - Hardware-isolated via `graphicsLayer` so underlying content never re-records.
 */
@Composable
fun SantaSleighIntroOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalDurationSec = 4.9f
    var isStarted by remember { mutableStateOf(false) }
    var isCompleted by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }
    val cache = remember { SantaGeometryCache() }

    val stardust = remember {
        val rng = Random(20261224)
        List(34) { i ->
            StardustParticle(
                trailOffsetFrac = (i / 34f) + rng.nextFloat() * 0.03f,
                ySpreadU = (rng.nextFloat() - 0.5f) * 32f,
                radiusU = 1.6f + rng.nextFloat() * 3.1f,
                twinkleSpeed = 6f + rng.nextFloat() * 8f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                isGoldStar = i % 3 != 0,
                driftDownU = 4f + rng.nextFloat() * 16f,
            )
        }
    }

    LaunchedEffect(Unit) {
        // Let the Activity & Home screen paint their first frames without competition
        delay(380L)
        isStarted = true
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
        isCompleted = true
        onFinished()
    }

    if (!isStarted || isCompleted) return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
            .testTag("santa_sleigh_intro_overlay"),
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val t = elapsedSec
        val progress = (t / totalDurationSec).coerceIn(0f, 1f)
        val densityPx = density
        val u = (minOf(w, h) / (400f * densityPx)).coerceIn(0.80f, 1.25f) * densityPx
        cache.ensureScale(u)

        val startX = -215f * u
        val endX = w + 145f * u
        val sleighX = startX + (endX - startX) * progress
        val invW = 1f / w.coerceAtLeast(1f)
        val midY = h * 0.50f
        val piF = PI.toFloat()

        fun flightYAt(xPos: Float): Float {
            val normX = xPos * invW
            val gentleArc = -sin(normX * piF) * 20f * u
            val wave = sin(normX * 2.2f * piF - 0.5f) * 14f * u
            return midY + gentleArc + wave
        }

        val sleighY = flightYAt(sleighX)
        val slopeDelta = 12f * u
        val sleighPitchDeg = (
            atan2(
                flightYAt(sleighX + slopeDelta) - flightYAt(sleighX - slopeDelta),
                slopeDelta * 2f,
            ) * (180f / piF)
            ).coerceIn(-14f, 14f)

        val masterAlpha = when {
            progress < 0.06f -> (progress / 0.06f).coerceIn(0f, 1f)
            progress > 0.91f -> ((1f - progress) / 0.09f).coerceIn(0f, 1f)
            else -> 1f
        }
        if (masterAlpha <= 0.005f) return@Canvas

        // 1. Magical glowing golden comet ribbon & stardust trail behind the sleigh
        drawMagicStardustTrail(
            sleighX = sleighX,
            flightYAt = ::flightYAt,
            u = u,
            timeSec = t,
            particles = stardust,
            ribbonPath = cache.ribbonPath,
            alpha = masterAlpha,
        )

        // Compute world coordinates for each reindeer into reusable primitive arrays
        for (i in REINDEER_CONFIGS.indices) {
            val rc = REINDEER_CONFIGS[i]
            val rx = sleighX + rc.dxU * u
            val gallopPhase = t * 11.5f + rc.phaseOffset
            val strideBob = sin(gallopPhase) * 4.2f * u
            val ry = flightYAt(rx) + rc.dyU * u + strideBob
            cache.harnessX[i] = rx + 6f * u
            cache.harnessY[i] = ry - 9f * u
        }

        // 2. Golden glowing reins linking Santa's hands through the reindeer harnesses
        val santaHandWorld = Offset(sleighX + 12f * u, sleighY - 21f * u)
        drawGoldenReins(
            santaHand = santaHandWorld,
            harnessX = cache.harnessX,
            harnessY = cache.harnessY,
            u = u,
            timeSec = t,
            reinPath = cache.reinPath,
            alpha = masterAlpha,
        )

        // 3. Draw the 3 articulated galloping reindeer
        for (i in REINDEER_CONFIGS.indices) {
            val rc = REINDEER_CONFIGS[i]
            val rx = sleighX + rc.dxU * u
            if (rx <= -90f * u || rx >= w + 90f * u) continue
            val gallopPhase = t * 11.5f + rc.phaseOffset
            val strideBob = sin(gallopPhase) * 4.2f * u
            val ry = flightYAt(rx) + rc.dyU * u + strideBob
            val localSlope = (
                atan2(
                    flightYAt(rx + slopeDelta) - flightYAt(rx - slopeDelta),
                    slopeDelta * 2f,
                ) * (180f / piF)
                ).coerceIn(-16f, 16f)
            val gallopPitch = localSlope + cos(gallopPhase) * 6.5f

            drawGallopingReindeer(
                center = Offset(rx, ry),
                u = u,
                gallopPhase = gallopPhase,
                pitchDeg = gallopPitch,
                coatColor = rc.coatTint,
                isRudolph = rc.isRudolph,
                timeSec = t,
                cache = cache,
                alpha = masterAlpha,
            )
        }

        // 4. Draw ornate Santa Sleigh + Toy Sack + Waving Santa Claus
        if (sleighX > -120f * u && sleighX < w + 120f * u) {
            // Lightweight multi-circle festive lantern aura (zero radialGradient allocations)
            val auraCenter = Offset(sleighX - 4f * u, sleighY - 12f * u)
            drawCircle(
                color = Color(0xFFFF7043).copy(alpha = 0.06f * masterAlpha),
                radius = 64f * u,
                center = auraCenter,
            )
            drawCircle(
                color = Color(0xFFFFD54F).copy(alpha = 0.14f * masterAlpha),
                radius = 38f * u,
                center = auraCenter,
            )

            drawSantaAndSleigh(
                anchor = Offset(sleighX, sleighY),
                u = u,
                pitchDeg = sleighPitchDeg,
                timeSec = t,
                cache = cache,
                alpha = masterAlpha,
            )
        }
    }
}

private fun DrawScope.drawMagicStardustTrail(
    sleighX: Float,
    flightYAt: (Float) -> Float,
    u: Float,
    timeSec: Float,
    particles: List<StardustParticle>,
    ribbonPath: Path,
    alpha: Float,
) {
    val trailLength = 195f * u

    ribbonPath.reset()
    val segments = 12
    for (s in 0..segments) {
        val frac = s / segments.toFloat()
        val px = sleighX - 24f * u - frac * trailLength
        val py = flightYAt(px) + 12f * u + sin(frac * 5f + timeSec * 4f) * 3.5f * u
        if (s == 0) ribbonPath.moveTo(px, py) else ribbonPath.lineTo(px, py)
    }
    drawPath(
        path = ribbonPath,
        color = Color(0xFFFFE082).copy(alpha = 0.16f * alpha),
        style = Stroke(width = 8.5f * u, cap = StrokeCap.Round),
    )
    drawPath(
        path = ribbonPath,
        color = Color(0xFFFFF59D).copy(alpha = 0.34f * alpha),
        style = Stroke(width = 3.2f * u, cap = StrokeCap.Round),
    )

    for (i in particles.indices) {
        val p = particles[i]
        val dist = p.trailOffsetFrac * trailLength
        val px = sleighX - 18f * u - dist
        if (px < -30f * u || px > size.width + 30f * u) continue

        val fade = (1f - p.trailOffsetFrac).coerceIn(0f, 1f)
        val twinkle = 0.35f + 0.65f * abs(sin(timeSec * p.twinkleSpeed + p.phase))
        val pAlpha = fade * twinkle * alpha
        if (pAlpha <= 0.02f) continue

        val py = flightYAt(px) + 8f * u + p.ySpreadU * u * (0.4f + p.trailOffsetFrac * 0.9f) +
            p.driftDownU * u * p.trailOffsetFrac
        val r = p.radiusU * u * (0.65f + 0.5f * fade)

        if (p.isGoldStar) {
            drawFourPointStar(
                center = Offset(px, py),
                radius = r * 1.45f,
                color = Color(0xFFFFEE88).copy(alpha = pAlpha),
                strokeWidth = (1.3f * u).coerceAtLeast(1.1f),
            )
        } else {
            drawCircle(
                color = Color(0xFFD6F0FF).copy(alpha = pAlpha * 0.9f),
                radius = r * 0.72f,
                center = Offset(px, py),
            )
        }
    }
}

private fun DrawScope.drawGoldenReins(
    santaHand: Offset,
    harnessX: FloatArray,
    harnessY: FloatArray,
    u: Float,
    timeSec: Float,
    reinPath: Path,
    alpha: Float,
) {
    val reinGold = Color(0xFFFFD54F).copy(alpha = 0.90f * alpha)
    val reinGlow = Color(0xFFFFECB3).copy(alpha = 0.35f * alpha)

    reinPath.reset()
    reinPath.moveTo(santaHand.x, santaHand.y)
    var prevX = santaHand.x
    var prevY = santaHand.y
    for (idx in harnessX.indices) {
        val nx = harnessX[idx]
        val ny = harnessY[idx]
        val sag = (7.5f + sin(timeSec * 11.5f + idx) * 2.2f) * u
        val midX = (prevX + nx) * 0.5f
        val midY = (prevY + ny) * 0.5f + sag
        reinPath.quadraticTo(midX, midY, nx, ny)
        prevX = nx
        prevY = ny
    }
    drawPath(reinPath, color = reinGlow, style = Stroke(width = 3.4f * u, cap = StrokeCap.Round))
    drawPath(reinPath, color = reinGold, style = Stroke(width = 1.45f * u, cap = StrokeCap.Round))
}

private fun DrawScope.drawGallopingReindeer(
    center: Offset,
    u: Float,
    gallopPhase: Float,
    pitchDeg: Float,
    coatColor: Color,
    isRudolph: Boolean,
    timeSec: Float,
    cache: SantaGeometryCache,
    alpha: Float,
) {
    val bodyColor = coatColor.copy(alpha = alpha)
    val darkCoat = Color(0xFF6B3E1A).copy(alpha = alpha)
    val bellyCream = Color(0xFFE7C8A6).copy(alpha = alpha)
    val hoofColor = Color(0xFF231811).copy(alpha = alpha)
    val antlerColor = Color(0xFFD7B98E).copy(alpha = alpha)

    withTransform({
        translate(left = center.x, top = center.y)
        rotate(degrees = pitchDeg, pivot = Offset.Zero)
    }) {
        // 1. Far-side legs
        drawArticulatedLeg(
            hip = Offset(-12f * u, 4f * u),
            phase = gallopPhase + PI.toFloat() + 0.55f,
            isFront = false,
            u = u,
            legColor = darkCoat,
            hoofColor = hoofColor,
        )
        drawArticulatedLeg(
            hip = Offset(10f * u, 3f * u),
            phase = gallopPhase + 0.55f,
            isFront = true,
            u = u,
            legColor = darkCoat,
            hoofColor = hoofColor,
        )

        // 2. Fluffy bobbing white tail
        val tailWag = sin(gallopPhase * 1.5f) * 14f
        val tailBase = Offset(-18.5f * u, -2f * u)
        rotate(degrees = -28f + tailWag, pivot = tailBase) {
            drawOval(
                color = bellyCream,
                topLeft = Offset(tailBase.x - 6.5f * u, tailBase.y - 2.6f * u),
                size = Size(7.5f * u, 4.8f * u),
            )
        }

        // 3. Cached reindeer torso & underbelly
        drawPath(path = cache.torsoPath, color = bodyColor)
        drawOval(
            color = bellyCream.copy(alpha = 0.72f * alpha),
            topLeft = Offset(-9f * u, 1.5f * u),
            size = Size(18f * u, 5.5f * u),
        )

        // 4. Cached neck & festive jingle-bell harness
        drawPath(path = cache.neckPath, color = bodyColor)
        drawLine(
            color = Color(0xFFD32F2F).copy(alpha = alpha),
            start = Offset(10.5f * u, -6f * u),
            end = Offset(19.5f * u, -10.5f * u),
            strokeWidth = 3.2f * u,
            cap = StrokeCap.Round,
        )
        drawCircle(Color(0xFFFFD54F).copy(alpha = alpha), radius = 1.9f * u, center = Offset(13.5f * u, -6.2f * u))
        drawCircle(Color(0xFFFFD54F).copy(alpha = alpha), radius = 1.9f * u, center = Offset(17.5f * u, -8.3f * u))

        // Head & ear
        val headCenter = Offset(23.5f * u, -18.5f * u)
        drawOval(
            color = bodyColor,
            topLeft = Offset(headCenter.x - 6f * u, headCenter.y - 4.8f * u),
            size = Size(14.5f * u, 8.6f * u),
        )
        drawPath(cache.earPath, color = darkCoat)

        // Branching Antlers
        val antlerRoot = Offset(headCenter.x - 1.5f * u, headCenter.y - 4.5f * u)
        val antlerTip1 = Offset(antlerRoot.x - 4.5f * u, antlerRoot.y - 13.5f * u)
        val antlerTip2 = Offset(antlerRoot.x + 3.5f * u, antlerRoot.y - 12.5f * u)
        drawLine(antlerColor, antlerRoot, antlerTip1, strokeWidth = 1.9f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, Offset(antlerRoot.x - 2.3f * u, antlerRoot.y - 7f * u), Offset(antlerRoot.x - 8f * u, antlerRoot.y - 9.5f * u), strokeWidth = 1.5f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, antlerRoot, antlerTip2, strokeWidth = 1.7f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, Offset(antlerRoot.x + 1.8f * u, antlerRoot.y - 6.5f * u), Offset(antlerRoot.x + 6.5f * u, antlerRoot.y - 8.5f * u), strokeWidth = 1.4f * u, cap = StrokeCap.Round)

        // Eye
        val eyePos = Offset(headCenter.x + 1.8f * u, headCenter.y - 1.5f * u)
        drawCircle(Color(0xFF1A1412).copy(alpha = alpha), radius = 1.45f * u, center = eyePos)
        drawCircle(Color.White.copy(alpha = 0.9f * alpha), radius = 0.5f * u, center = Offset(eyePos.x + 0.4f * u, eyePos.y - 0.4f * u))

        // Rudolph glowing nose (lightweight concentric glow circles instead of per-frame shader)
        val nosePos = Offset(headCenter.x + 8.4f * u, headCenter.y - 0.6f * u)
        if (isRudolph) {
            val pulse = 0.78f + 0.22f * sin(timeSec * 14f)
            drawCircle(
                color = Color(0xFFFF1744).copy(alpha = 0.20f * pulse * alpha),
                radius = 11f * u * pulse,
                center = nosePos,
            )
            drawCircle(
                color = Color(0xFFFF3D3D).copy(alpha = 0.48f * pulse * alpha),
                radius = 6f * u * pulse,
                center = nosePos,
            )
            drawCircle(Color(0xFFFF1744).copy(alpha = alpha), radius = 2.6f * u, center = nosePos)
            drawCircle(Color(0xFFFFCDD2).copy(alpha = 0.9f * alpha), radius = 0.9f * u, center = Offset(nosePos.x - 0.6f * u, nosePos.y - 0.7f * u))
        } else {
            drawCircle(hoofColor, radius = 1.8f * u, center = nosePos)
        }

        // 5. Near-side legs
        drawArticulatedLeg(
            hip = Offset(-10f * u, 5f * u),
            phase = gallopPhase + PI.toFloat(),
            isFront = false,
            u = u,
            legColor = bodyColor,
            hoofColor = hoofColor,
        )
        drawArticulatedLeg(
            hip = Offset(12f * u, 4f * u),
            phase = gallopPhase,
            isFront = true,
            u = u,
            legColor = bodyColor,
            hoofColor = hoofColor,
        )
    }
}

private fun DrawScope.drawArticulatedLeg(
    hip: Offset,
    phase: Float,
    isFront: Boolean,
    u: Float,
    legColor: Color,
    hoofColor: Color,
) {
    val swing = sin(phase)
    val upperAngleDeg = if (isFront) 12f + swing * 48f else 14f + swing * 50f
    val kneeBendDeg = if (isFront) {
        (1f - swing).coerceIn(0f, 2f) * 34f
    } else {
        -(1f - swing).coerceIn(0f, 2f) * 24f
    }

    val upperLen = 10.5f * u
    val lowerLen = 10.5f * u
    val degToRad = PI.toFloat() / 180f

    val upperRad = (upperAngleDeg + 90f) * degToRad
    val knee = Offset(
        x = hip.x + cos(upperRad) * upperLen,
        y = hip.y + sin(upperRad) * upperLen,
    )
    val lowerRad = (upperAngleDeg + kneeBendDeg + 90f) * degToRad
    val hoof = Offset(
        x = knee.x + cos(lowerRad) * lowerLen,
        y = knee.y + sin(lowerRad) * lowerLen,
    )

    drawLine(legColor, hip, knee, strokeWidth = 3.2f * u, cap = StrokeCap.Round)
    drawLine(legColor, knee, hoof, strokeWidth = 2.3f * u, cap = StrokeCap.Round)
    drawCircle(hoofColor, radius = 1.9f * u, center = hoof)
}

private fun DrawScope.drawSantaAndSleigh(
    anchor: Offset,
    u: Float,
    pitchDeg: Float,
    timeSec: Float,
    cache: SantaGeometryCache,
    alpha: Float,
) {
    val gold = Color(0xFFFFD54F).copy(alpha = alpha)
    val deepGold = Color(0xFFFFA000).copy(alpha = alpha)
    val snowWhite = Color(0xFFFFFFFF).copy(alpha = alpha)
    val skinTone = Color(0xFFFFCCBC).copy(alpha = alpha)

    withTransform({
        translate(left = anchor.x, top = anchor.y)
        rotate(degrees = pitchDeg, pivot = Offset.Zero)
    }) {
        // 1. Cached Golden Sleigh Runners & Struts
        drawPath(
            path = cache.runnerPath,
            color = deepGold,
            style = Stroke(width = 3.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = cache.runnerPath,
            color = gold,
            style = Stroke(width = 1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(deepGold, Offset(-34f * u, 15.5f * u), Offset(-28f * u, 4f * u), strokeWidth = 2.4f * u, cap = StrokeCap.Round)
        drawLine(deepGold, Offset(10f * u, 15.5f * u), Offset(14f * u, 4f * u), strokeWidth = 2.4f * u, cap = StrokeCap.Round)

        // 2. Toy Sack & Gifts
        drawRoundRect(
            color = Color(0xFF2E7D32).copy(alpha = alpha),
            topLeft = Offset(-44f * u, -30f * u),
            size = Size(12f * u, 12f * u),
            cornerRadius = CornerRadius(2f * u, 2f * u),
        )
        drawLine(gold, Offset(-38f * u, -30f * u), Offset(-38f * u, -18f * u), strokeWidth = 1.8f * u)
        drawRoundRect(
            color = Color(0xFF1976D2).copy(alpha = alpha),
            topLeft = Offset(-32f * u, -33f * u),
            size = Size(11f * u, 11f * u),
            cornerRadius = CornerRadius(2f * u, 2f * u),
        )
        drawLine(Color(0xFFFF5252).copy(alpha = alpha), Offset(-26.5f * u, -33f * u), Offset(-26.5f * u, -22f * u), strokeWidth = 1.8f * u)

        drawOval(
            color = Color(0xFFB5824E).copy(alpha = alpha),
            topLeft = Offset(-52f * u, -25f * u),
            size = Size(30f * u, 25f * u),
        )
        drawOval(
            color = Color(0xFFD7A976).copy(alpha = 0.55f * alpha),
            topLeft = Offset(-47f * u, -23f * u),
            size = Size(18f * u, 14f * u),
        )

        // 3. Santa Claus
        drawOval(
            color = Color(0xFFE53935).copy(alpha = alpha),
            topLeft = Offset(-20f * u, -27f * u),
            size = Size(26f * u, 26f * u),
        )
        drawLine(
            color = snowWhite,
            start = Offset(-3f * u, -24f * u),
            end = Offset(-2f * u, -4f * u),
            strokeWidth = 3.5f * u,
            cap = StrokeCap.Round,
        )

        val waveAngle = -35f + sin(timeSec * 12f) * 24f
        val santaShoulder = Offset(-6f * u, -21f * u)
        rotate(degrees = waveAngle, pivot = santaShoulder) {
            drawLine(
                color = Color(0xFFE53935).copy(alpha = alpha),
                start = santaShoulder,
                end = Offset(santaShoulder.x - 10f * u, santaShoulder.y - 14f * u),
                strokeWidth = 6.2f * u,
                cap = StrokeCap.Round,
            )
            drawCircle(snowWhite, radius = 3.4f * u, center = Offset(santaShoulder.x - 10f * u, santaShoulder.y - 14f * u))
            drawCircle(Color(0xFFB71C1C).copy(alpha = alpha), radius = 3.5f * u, center = Offset(santaShoulder.x - 12f * u, santaShoulder.y - 18f * u))
        }

        drawLine(
            color = Color(0xFFD32F2F).copy(alpha = alpha),
            start = Offset(-1f * u, -19f * u),
            end = Offset(11f * u, -21f * u),
            strokeWidth = 5.4f * u,
            cap = StrokeCap.Round,
        )
        drawCircle(snowWhite, radius = 2.8f * u, center = Offset(9.5f * u, -21f * u))
        drawCircle(Color(0xFF4E342E).copy(alpha = alpha), radius = 2.8f * u, center = Offset(12f * u, -21f * u))

        val santaHead = Offset(-4f * u, -33.5f * u)
        drawCircle(skinTone, radius = 8.2f * u, center = santaHead)
        drawCircle(snowWhite, radius = 6.2f * u, center = Offset(santaHead.x + 2.5f * u, santaHead.y + 5.5f * u))
        drawCircle(snowWhite, radius = 5.2f * u, center = Offset(santaHead.x - 2f * u, santaHead.y + 5.2f * u))
        drawCircle(snowWhite, radius = 4.6f * u, center = Offset(santaHead.x + 5.2f * u, santaHead.y + 2.5f * u))
        drawCircle(Color(0xFFFF8A80).copy(alpha = 0.65f * alpha), radius = 2.2f * u, center = Offset(santaHead.x + 2.5f * u, santaHead.y + 0.5f * u))
        drawCircle(Color(0xFFFF7043).copy(alpha = alpha), radius = 1.9f * u, center = Offset(santaHead.x + 6.8f * u, santaHead.y - 0.5f * u))
        drawCircle(Color(0xFF1F2733).copy(alpha = alpha), radius = 1.4f * u, center = Offset(santaHead.x + 3.2f * u, santaHead.y - 2.6f * u))

        val pomBounce = sin(timeSec * 11f) * 2.5f * u
        drawPath(cache.hatPath, color = Color(0xFFE53935).copy(alpha = alpha))

        cache.hatTailPath.reset()
        cache.hatTailPath.moveTo(santaHead.x - 7f * u, santaHead.y - 10f * u)
        cache.hatTailPath.quadraticTo(santaHead.x - 15f * u, santaHead.y - 13f * u + pomBounce, santaHead.x - 18f * u, santaHead.y - 6f * u + pomBounce)
        cache.hatTailPath.lineTo(santaHead.x - 11f * u, santaHead.y - 5f * u)
        cache.hatTailPath.close()
        drawPath(cache.hatTailPath, color = Color(0xFFD32F2F).copy(alpha = alpha))

        drawRoundRect(
            color = snowWhite,
            topLeft = Offset(santaHead.x - 9.2f * u, santaHead.y - 7.5f * u),
            size = Size(17.5f * u, 4.4f * u),
            cornerRadius = CornerRadius(2.2f * u, 2.2f * u),
        )
        drawCircle(snowWhite, radius = 3.2f * u, center = Offset(santaHead.x - 18.5f * u, santaHead.y - 5.5f * u + pomBounce))

        // 4. Cached Ornate Crimson Sleigh Hull & Trim
        drawPath(path = cache.hullPath, brush = cache.hullBrush, alpha = alpha)
        drawPath(
            path = cache.trimPath,
            color = gold,
            style = Stroke(width = 2.8f * u, cap = StrokeCap.Round),
        )

        drawFourPointStar(
            center = Offset(-12f * u, 2f * u),
            radius = 5.5f * u,
            color = gold,
            strokeWidth = 1.6f * u,
        )
        drawLine(
            color = gold.copy(alpha = 0.85f * alpha),
            start = Offset(-36f * u, 3f * u),
            end = Offset(-20f * u, 3f * u),
            strokeWidth = 1.6f * u,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = gold.copy(alpha = 0.85f * alpha),
            start = Offset(-4f * u, 3f * u),
            end = Offset(14f * u, 3f * u),
            strokeWidth = 1.6f * u,
            cap = StrokeCap.Round,
        )

        val lanternPos = Offset(28f * u, -14.5f * u)
        drawCircle(Color(0xFFFFD54F).copy(alpha = 0.24f * alpha), radius = 10.5f * u, center = lanternPos)
        drawCircle(Color(0xFFFFF59D).copy(alpha = 0.55f * alpha), radius = 5.5f * u, center = lanternPos)
        drawCircle(Color(0xFFFFF9C4).copy(alpha = alpha), radius = 2.4f * u, center = lanternPos)
    }
}

private fun DrawScope.drawFourPointStar(
    center: Offset,
    radius: Float,
    color: Color,
    strokeWidth: Float,
) {
    drawLine(color, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = strokeWidth, cap = StrokeCap.Round)
    drawLine(color, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), strokeWidth = strokeWidth, cap = StrokeCap.Round)
    val diag = radius * 0.52f
    drawLine(color, Offset(center.x - diag, center.y - diag), Offset(center.x + diag, center.y + diag), strokeWidth = strokeWidth * 0.75f, cap = StrokeCap.Round)
    drawLine(color, Offset(center.x - diag, center.y + diag), Offset(center.x + diag, center.y - diag), strokeWidth = strokeWidth * 0.75f, cap = StrokeCap.Round)
}
