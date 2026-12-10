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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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

/**
 * Festive non-blocking app-open spectacle: Santa Claus in his ornate crimson-and-gold sleigh
 * pulled by a team of 3 articulated galloping reindeer (led by glowing-nosed Rudolph),
 * gliding smoothly across the middle of the app with a sparkling golden stardust wake.
 *
 * Calls [onFinished] when the flight completes so the host removes it from composition (0% idle load).
 */
@Composable
fun SantaSleighIntroOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalDurationSec = 5.45f
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }

    val stardust = remember {
        val rng = Random(20261224)
        List(52) { i ->
            StardustParticle(
                trailOffsetFrac = (i / 52f) + rng.nextFloat() * 0.03f,
                ySpreadU = (rng.nextFloat() - 0.5f) * 34f,
                radiusU = 1.6f + rng.nextFloat() * 3.4f,
                twinkleSpeed = 6f + rng.nextFloat() * 9f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                isGoldStar = i % 3 != 0,
                driftDownU = 4f + rng.nextFloat() * 18f,
            )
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
            .testTag("santa_sleigh_intro_overlay"),
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val t = elapsedSec
        val progress = (t / totalDurationSec).coerceIn(0f, 1f)
        val u = (minOf(w, h) / 400.dp.toPx()).coerceIn(0.80f, 1.25f) * 1.dp.toPx()

        // Smooth glide across the middle of the screen:
        // Start with Rudolph entering left edge, finish with sleigh & trail exiting right edge
        val startX = -215f * u
        val endX = w + 145f * u
        val sleighX = startX + (endX - startX) * progress

        // Graceful magical flight wave across the vertical center of the screen
        fun flightYAt(xPos: Float): Float {
            val normX = (xPos / w.coerceAtLeast(1f))
            val gentleArc = -sin(normX * PI.toFloat()) * 20f * u
            val wave = sin(normX * 2.2f * PI.toFloat() - 0.5f) * 14f * u
            return h * 0.50f + gentleArc + wave
        }

        val sleighY = flightYAt(sleighX)
        val slopeDelta = 12f * u
        val sleighPitchDeg = (
            atan2(
                flightYAt(sleighX + slopeDelta) - flightYAt(sleighX - slopeDelta),
                slopeDelta * 2f,
            ) * (180f / PI.toFloat())
            ).coerceIn(-14f, 14f)

        val masterAlpha = when {
            progress < 0.05f -> (progress / 0.05f).coerceIn(0f, 1f)
            progress > 0.92f -> ((1f - progress) / 0.08f).coerceIn(0f, 1f)
            else -> 1f
        }

        // 1. Magical glowing golden comet ribbon & stardust trail behind the sleigh
        drawMagicStardustTrail(
            sleighX = sleighX,
            flightYAt = ::flightYAt,
            u = u,
            timeSec = t,
            particles = stardust,
            alpha = masterAlpha,
        )

        // Reindeer formation anchors (rear -> mid -> Rudolph in front!)
        val reindeerConfigs = listOf(
            ReindeerAnchor(dxU = 78f, dyU = 4f, phaseOffset = 0.0f, isRudolph = false, coatTint = Color(0xFF8D5524)),
            ReindeerAnchor(dxU = 132f, dyU = -5f, phaseOffset = 1.35f, isRudolph = false, coatTint = Color(0xFF9C602D)),
            ReindeerAnchor(dxU = 186f, dyU = 1f, phaseOffset = 2.65f, isRudolph = true, coatTint = Color(0xFFA76632)),
        )

        // Compute world coordinates for each reindeer so reins connect seamlessly
        val harnessPoints = ArrayList<Offset>(reindeerConfigs.size)
        for (rc in reindeerConfigs) {
            val rx = sleighX + rc.dxU * u
            val gallopPhase = t * 11.5f + rc.phaseOffset
            val strideBob = sin(gallopPhase) * 4.2f * u
            val ry = flightYAt(rx) + rc.dyU * u + strideBob
            harnessPoints.add(Offset(rx + 6f * u, ry - 9f * u))
        }

        // 2. Golden glowing reins linking Santa's hands through the reindeer harnesses
        val santaHandWorld = Offset(sleighX + 12f * u, sleighY - 21f * u)
        drawGoldenReins(
            santaHand = santaHandWorld,
            harnessPoints = harnessPoints,
            u = u,
            timeSec = t,
            alpha = masterAlpha,
        )

        // 3. Draw the 3 articulated galloping reindeer (rear to lead so Rudolph shines cleanly in front)
        reindeerConfigs.forEachIndexed { idx, rc ->
            val rx = sleighX + rc.dxU * u
            val gallopPhase = t * 11.5f + rc.phaseOffset
            val strideBob = sin(gallopPhase) * 4.2f * u
            val ry = flightYAt(rx) + rc.dyU * u + strideBob
            val localSlope = (
                atan2(
                    flightYAt(rx + slopeDelta) - flightYAt(rx - slopeDelta),
                    slopeDelta * 2f,
                ) * (180f / PI.toFloat())
                ).coerceIn(-16f, 16f)
            val gallopPitch = localSlope + cos(gallopPhase) * 6.5f

            if (rx > -90f * u && rx < w + 90f * u) {
                drawGallopingReindeer(
                    center = Offset(rx, ry),
                    u = u,
                    gallopPhase = gallopPhase,
                    pitchDeg = gallopPitch,
                    coatColor = rc.coatTint,
                    isRudolph = rc.isRudolph,
                    timeSec = t,
                    alpha = masterAlpha,
                )
            }
        }

        // 4. Draw ornate Santa Sleigh + Toy Sack + Waving Santa Claus
        if (sleighX > -120f * u && sleighX < w + 120f * u) {
            // Warm festive lantern aura around the sleigh
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFD54F).copy(alpha = 0.22f * masterAlpha),
                        Color(0xFFFF7043).copy(alpha = 0.08f * masterAlpha),
                        Color.Transparent,
                    ),
                    center = Offset(sleighX - 4f * u, sleighY - 12f * u),
                    radius = 68f * u,
                ),
                radius = 68f * u,
                center = Offset(sleighX - 4f * u, sleighY - 12f * u),
            )

            drawSantaAndSleigh(
                anchor = Offset(sleighX, sleighY),
                u = u,
                pitchDeg = sleighPitchDeg,
                timeSec = t,
                alpha = masterAlpha,
            )
        }
    }
}

private data class ReindeerAnchor(
    val dxU: Float,
    val dyU: Float,
    val phaseOffset: Float,
    val isRudolph: Boolean,
    val coatTint: Color,
)

private fun DrawScope.drawMagicStardustTrail(
    sleighX: Float,
    flightYAt: (Float) -> Float,
    u: Float,
    timeSec: Float,
    particles: List<StardustParticle>,
    alpha: Float,
) {
    val trailLength = 210f * u

    // Soft shimmering ribbon glow tracing the runner path behind the sleigh
    val ribbonPath = Path()
    val segments = 16
    for (s in 0..segments) {
        val frac = s / segments.toFloat()
        val px = sleighX - 24f * u - frac * trailLength
        val py = flightYAt(px) + 12f * u + sin(frac * 5f + timeSec * 4f) * 3.5f * u
        if (s == 0) ribbonPath.moveTo(px, py) else ribbonPath.lineTo(px, py)
    }
    drawPath(
        path = ribbonPath,
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFFFFE082).copy(alpha = 0.22f * alpha),
                Color(0xFFFFF59D).copy(alpha = 0.48f * alpha),
            ),
            startX = sleighX - 24f * u - trailLength,
            endX = sleighX - 24f * u,
        ),
        style = Stroke(width = 7.5f * u, cap = StrokeCap.Round),
    )

    // Twinkling stardust stars & icy sparkles trailing behind
    for (p in particles) {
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
    harnessPoints: List<Offset>,
    u: Float,
    timeSec: Float,
    alpha: Float,
) {
    if (harnessPoints.isEmpty()) return
    val reinGold = Color(0xFFFFD54F).copy(alpha = 0.90f * alpha)
    val reinGlow = Color(0xFFFFECB3).copy(alpha = 0.35f * alpha)

    val path = Path().apply {
        moveTo(santaHand.x, santaHand.y)
        var prev = santaHand
        harnessPoints.forEachIndexed { idx, next ->
            val sag = (7.5f + sin(timeSec * 11.5f + idx) * 2.2f) * u
            val midX = (prev.x + next.x) * 0.5f
            val midY = (prev.y + next.y) * 0.5f + sag
            quadraticTo(midX, midY, next.x, next.y)
            prev = next
        }
    }
    drawPath(path, color = reinGlow, style = Stroke(width = 3.4f * u, cap = StrokeCap.Round))
    drawPath(path, color = reinGold, style = Stroke(width = 1.45f * u, cap = StrokeCap.Round))
}

/**
 * Draws a sculpted, 4-leg articulated galloping reindeer with branching antlers,
 * festive jingle-bell collar, bobbing tail, and optional glowing Rudolph nose!
 */
private fun DrawScope.drawGallopingReindeer(
    center: Offset,
    u: Float,
    gallopPhase: Float,
    pitchDeg: Float,
    coatColor: Color,
    isRudolph: Boolean,
    timeSec: Float,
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
        // --- 1. Far-side legs (darker for 3D depth) ---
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

        // --- 2. Fluffy bobbing white tail ---
        val tailWag = sin(gallopPhase * 1.5f) * 14f
        val tailBase = Offset(-18.5f * u, -2f * u)
        rotate(degrees = -28f + tailWag, pivot = tailBase) {
            drawOval(
                color = bellyCream,
                topLeft = Offset(tailBase.x - 6.5f * u, tailBase.y - 2.6f * u),
                size = Size(7.5f * u, 4.8f * u),
            )
        }

        // --- 3. Sculpted reindeer torso ---
        val torsoPath = Path().apply {
            moveTo(-18f * u, -1f * u)
            cubicTo(-16f * u, -9.5f * u, 6f * u, -10f * u, 14f * u, -5f * u)
            cubicTo(18f * u, -2f * u, 17f * u, 6.5f * u, 10f * u, 7.5f * u)
            cubicTo(1f * u, 8.5f * u, -10f * u, 8.5f * u, -16f * u, 5.5f * u)
            cubicTo(-20f * u, 3.5f * u, -20f * u, 0.5f * u, -18f * u, -1f * u)
            close()
        }
        drawPath(path = torsoPath, color = bodyColor)

        // Warm cream underbelly highlight
        drawOval(
            color = bellyCream.copy(alpha = 0.72f * alpha),
            topLeft = Offset(-9f * u, 1.5f * u),
            size = Size(18f * u, 5.5f * u),
        )

        // --- 4. Proud arched neck & head ---
        val neckPath = Path().apply {
            moveTo(8f * u, -4f * u)
            quadraticTo(14f * u, -14f * u, 18.5f * u, -19f * u)
            lineTo(24.5f * u, -16f * u)
            quadraticTo(20f * u, -8f * u, 15.5f * u, 2f * u)
            close()
        }
        drawPath(path = neckPath, color = bodyColor)

        // Festive crimson & gold jingle-bell harness strap
        drawLine(
            color = Color(0xFFD32F2F).copy(alpha = alpha),
            start = Offset(10.5f * u, -6f * u),
            end = Offset(19.5f * u, -10.5f * u),
            strokeWidth = 3.2f * u,
            cap = StrokeCap.Round,
        )
        // Two tiny golden jingle bells
        drawCircle(Color(0xFFFFD54F).copy(alpha = alpha), radius = 1.9f * u, center = Offset(13.5f * u, -6.2f * u))
        drawCircle(Color(0xFFFFD54F).copy(alpha = alpha), radius = 1.9f * u, center = Offset(17.5f * u, -8.3f * u))

        // Head & graceful snout
        val headCenter = Offset(23.5f * u, -18.5f * u)
        drawOval(
            color = bodyColor,
            topLeft = Offset(headCenter.x - 6f * u, headCenter.y - 4.8f * u),
            size = Size(14.5f * u, 8.6f * u),
        )
        // Perky ear
        val earPath = Path().apply {
            moveTo(headCenter.x - 3.5f * u, headCenter.y - 4f * u)
            lineTo(headCenter.x - 7.5f * u, headCenter.y - 9.5f * u)
            lineTo(headCenter.x - 0.5f * u, headCenter.y - 5.2f * u)
            close()
        }
        drawPath(earPath, color = darkCoat)

        // Branching Antlers (two graceful tines)
        val antlerRoot = Offset(headCenter.x - 1.5f * u, headCenter.y - 4.5f * u)
        val antlerTip1 = Offset(antlerRoot.x - 4.5f * u, antlerRoot.y - 13.5f * u)
        val antlerTip2 = Offset(antlerRoot.x + 3.5f * u, antlerRoot.y - 12.5f * u)
        drawLine(antlerColor, antlerRoot, antlerTip1, strokeWidth = 1.9f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, Offset(antlerRoot.x - 2.3f * u, antlerRoot.y - 7f * u), Offset(antlerRoot.x - 8f * u, antlerRoot.y - 9.5f * u), strokeWidth = 1.5f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, antlerRoot, antlerTip2, strokeWidth = 1.7f * u, cap = StrokeCap.Round)
        drawLine(antlerColor, Offset(antlerRoot.x + 1.8f * u, antlerRoot.y - 6.5f * u), Offset(antlerRoot.x + 6.5f * u, antlerRoot.y - 8.5f * u), strokeWidth = 1.4f * u, cap = StrokeCap.Round)

        // Expressive eye
        val eyePos = Offset(headCenter.x + 1.8f * u, headCenter.y - 1.5f * u)
        drawCircle(Color(0xFF1A1412).copy(alpha = alpha), radius = 1.45f * u, center = eyePos)
        drawCircle(Color.White.copy(alpha = 0.9f * alpha), radius = 0.5f * u, center = Offset(eyePos.x + 0.4f * u, eyePos.y - 0.4f * u))

        // Nose: glowing pulsing ruby red beacon for Rudolph, dark shiny nose for teammates!
        val nosePos = Offset(headCenter.x + 8.4f * u, headCenter.y - 0.6f * u)
        if (isRudolph) {
            val pulse = 0.78f + 0.22f * sin(timeSec * 14f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF3D3D).copy(alpha = 0.85f * pulse * alpha),
                        Color(0xFFFF1744).copy(alpha = 0.32f * pulse * alpha),
                        Color.Transparent,
                    ),
                    center = nosePos,
                    radius = 12f * u * pulse,
                ),
                radius = 12f * u * pulse,
                center = nosePos,
            )
            drawCircle(Color(0xFFFF1744).copy(alpha = alpha), radius = 2.6f * u, center = nosePos)
            drawCircle(Color(0xFFFFCDD2).copy(alpha = 0.9f * alpha), radius = 0.9f * u, center = Offset(nosePos.x - 0.6f * u, nosePos.y - 0.7f * u))
        } else {
            drawCircle(hoofColor, radius = 1.8f * u, center = nosePos)
        }

        // --- 5. Near-side legs (brighter foreground legs with real knee/hock bend!) ---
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

/**
 * 2-segment forward-kinematics galloping leg (upper limb + articulated lower shin + dark hoof).
 * Front legs reach forward and fold tucked underneath; rear legs kick back powerfully!
 */
private fun DrawScope.drawArticulatedLeg(
    hip: Offset,
    phase: Float,
    isFront: Boolean,
    u: Float,
    legColor: Color,
    hoofColor: Color,
) {
    val swing = sin(phase)
    val upperAngleDeg = if (isFront) {
        // Front leg sweeps from reaching forward (-42 deg) to swept back (+46 deg)
        12f + swing * 48f
    } else {
        // Hind leg sweeps from tucked forward (-38 deg) to full kick backward (+54 deg)
        14f + swing * 50f
    }
    // Lower shin bends dynamically at the knee (front folds backward; hind bends forward/back)
    val kneeBendDeg = if (isFront) {
        // When front leg pulls back/up, tuck the knee sharply like a running deer
        (1f - swing).coerceIn(0f, 2f) * 34f
    } else {
        // Hind leg extends straight on kickback and bends smoothly when gathering forward
        -(1f - swing).coerceIn(0f, 2f) * 24f
    }

    val upperLen = 10.5f * u
    val lowerLen = 10.5f * u

    val upperRad = (upperAngleDeg + 90f) * (PI.toFloat() / 180f)
    val knee = Offset(
        x = hip.x + cos(upperRad) * upperLen,
        y = hip.y + sin(upperRad) * upperLen,
    )
    val lowerRad = (upperAngleDeg + kneeBendDeg + 90f) * (PI.toFloat() / 180f)
    val hoof = Offset(
        x = knee.x + cos(lowerRad) * lowerLen,
        y = knee.y + sin(lowerRad) * lowerLen,
    )

    drawLine(legColor, hip, knee, strokeWidth = 3.2f * u, cap = StrokeCap.Round)
    drawLine(legColor, knee, hoof, strokeWidth = 2.3f * u, cap = StrokeCap.Round)
    drawCircle(hoofColor, radius = 1.9f * u, center = hoof)
}

/**
 * Draws the ornate crimson-and-gold sleigh, overflowing gift sack, and jolly waving Santa Claus.
 */
private fun DrawScope.drawSantaAndSleigh(
    anchor: Offset,
    u: Float,
    pitchDeg: Float,
    timeSec: Float,
    alpha: Float,
) {
    val gold = Color(0xFFFFD54F).copy(alpha = alpha)
    val deepGold = Color(0xFFFFA000).copy(alpha = alpha)
    val sleighRed = Color(0xFFD32F2F).copy(alpha = alpha)
    val sleighDarkRed = Color(0xFF9A1B1B).copy(alpha = alpha)
    val snowWhite = Color(0xFFFFFFFF).copy(alpha = alpha)
    val skinTone = Color(0xFFFFCCBC).copy(alpha = alpha)

    withTransform({
        translate(left = anchor.x, top = anchor.y)
        rotate(degrees = pitchDeg, pivot = Offset.Zero)
    }) {
        // --- 1. Curved Golden Sleigh Runners & Struts ---
        val runnerPath = Path().apply {
            moveTo(-54f * u, 16f * u)
            lineTo(24f * u, 16f * u)
            cubicTo(36f * u, 16f * u, 42f * u, 8f * u, 37f * u, 1f * u)
            cubicTo(34f * u, -2.5f * u, 28f * u, -0.5f * u, 29f * u, 3.5f * u)
        }
        drawPath(
            path = runnerPath,
            color = deepGold,
            style = Stroke(width = 3.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = runnerPath,
            color = gold,
            style = Stroke(width = 1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Runner struts supporting the hull
        drawLine(deepGold, Offset(-34f * u, 15.5f * u), Offset(-28f * u, 4f * u), strokeWidth = 2.4f * u, cap = StrokeCap.Round)
        drawLine(deepGold, Offset(10f * u, 15.5f * u), Offset(14f * u, 4f * u), strokeWidth = 2.4f * u, cap = StrokeCap.Round)

        // --- 2. Overflowing Burlap Toy Sack & Colorful Gifts behind Santa ---
        // Colorful wrapped presents peeking out of the sack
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

        // Plump burlap toy sack
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFD7A976).copy(alpha = alpha),
                    Color(0xFF9C6B3B).copy(alpha = alpha),
                ),
                center = Offset(-36f * u, -16f * u),
                radius = 22f * u,
            ),
            topLeft = Offset(-52f * u, -25f * u),
            size = Size(30f * u, 25f * u),
        )

        // --- 3. Jolly Santa Claus Seated in the Sleigh ---
        // Santa's cozy red torso
        drawOval(
            color = Color(0xFFE53935).copy(alpha = alpha),
            topLeft = Offset(-20f * u, -27f * u),
            size = Size(26f * u, 26f * u),
        )
        // White fur coat trim down the front
        drawLine(
            color = snowWhite,
            start = Offset(-3f * u, -24f * u),
            end = Offset(-2f * u, -4f * u),
            strokeWidth = 3.5f * u,
            cap = StrokeCap.Round,
        )

        // Santa's waving right arm (waves joyfully up and down!)
        val waveAngle = -35f + sin(timeSec * 12f) * 24f
        val santaShoulder = Offset(-6f * u, -21f * u)
        rotate(degrees = waveAngle, pivot = santaShoulder) {
            // Red sleeve
            drawLine(
                color = Color(0xFFE53935).copy(alpha = alpha),
                start = santaShoulder,
                end = Offset(santaShoulder.x - 10f * u, santaShoulder.y - 14f * u),
                strokeWidth = 6.2f * u,
                cap = StrokeCap.Round,
            )
            // White fur cuff
            drawCircle(snowWhite, radius = 3.4f * u, center = Offset(santaShoulder.x - 10f * u, santaShoulder.y - 14f * u))
            // Cozy red/white mitten waving!
            drawCircle(Color(0xFFB71C1C).copy(alpha = alpha), radius = 3.5f * u, center = Offset(santaShoulder.x - 12f * u, santaShoulder.y - 18f * u))
        }

        // Santa's front arm holding the golden reins
        drawLine(
            color = Color(0xFFD32F2F).copy(alpha = alpha),
            start = Offset(-1f * u, -19f * u),
            end = Offset(11f * u, -21f * u),
            strokeWidth = 5.4f * u,
            cap = StrokeCap.Round,
        )
        drawCircle(snowWhite, radius = 2.8f * u, center = Offset(9.5f * u, -21f * u))
        drawCircle(Color(0xFF4E342E).copy(alpha = alpha), radius = 2.8f * u, center = Offset(12f * u, -21f * u))

        // Santa's Head, Rosy Cheeks & Fluffy White Beard
        val santaHead = Offset(-4f * u, -33.5f * u)
        drawCircle(skinTone, radius = 8.2f * u, center = santaHead)

        // Layered fluffy snow-white beard
        drawCircle(snowWhite, radius = 6.2f * u, center = Offset(santaHead.x + 2.5f * u, santaHead.y + 5.5f * u))
        drawCircle(snowWhite, radius = 5.2f * u, center = Offset(santaHead.x - 2f * u, santaHead.y + 5.2f * u))
        drawCircle(snowWhite, radius = 4.6f * u, center = Offset(santaHead.x + 5.2f * u, santaHead.y + 2.5f * u))
        // Jolly mustache & rosy cheek
        drawCircle(Color(0xFFFF8A80).copy(alpha = 0.65f * alpha), radius = 2.2f * u, center = Offset(santaHead.x + 2.5f * u, santaHead.y + 0.5f * u))
        drawCircle(Color(0xFFFF7043).copy(alpha = alpha), radius = 1.9f * u, center = Offset(santaHead.x + 6.8f * u, santaHead.y - 0.5f * u))
        // Twinkling cheerful eye
        drawCircle(Color(0xFF1F2733).copy(alpha = alpha), radius = 1.4f * u, center = Offset(santaHead.x + 3.2f * u, santaHead.y - 2.6f * u))

        // Classic Santa Hat with trailing pom-pom bouncing in the breeze
        val pomBounce = sin(timeSec * 11f) * 2.5f * u
        val hatPath = Path().apply {
            moveTo(santaHead.x - 8.5f * u, santaHead.y - 4.5f * u)
            quadraticTo(santaHead.x - 4f * u, santaHead.y - 16f * u, santaHead.x + 7.5f * u, santaHead.y - 6.5f * u)
            close()
        }
        drawPath(hatPath, color = Color(0xFFE53935).copy(alpha = alpha))
        // Trailing hat tail
        val hatTail = Path().apply {
            moveTo(santaHead.x - 7f * u, santaHead.y - 10f * u)
            quadraticTo(santaHead.x - 15f * u, santaHead.y - 13f * u + pomBounce, santaHead.x - 18f * u, santaHead.y - 6f * u + pomBounce)
            lineTo(santaHead.x - 11f * u, santaHead.y - 5f * u)
            close()
        }
        drawPath(hatTail, color = Color(0xFFD32F2F).copy(alpha = alpha))
        // Fluffy white fur hat brim & pom-pom
        drawRoundRect(
            color = snowWhite,
            topLeft = Offset(santaHead.x - 9.2f * u, santaHead.y - 7.5f * u),
            size = Size(17.5f * u, 4.4f * u),
            cornerRadius = CornerRadius(2.2f * u, 2.2f * u),
        )
        drawCircle(snowWhite, radius = 3.2f * u, center = Offset(santaHead.x - 18.5f * u, santaHead.y - 5.5f * u + pomBounce))

        // --- 4. Ornate Sculpted Crimson Sleigh Body (foreground over Santa's waist) ---
        val hullPath = Path().apply {
            // Sweeping high back curve -> dipping cabin -> proud curved prow
            moveTo(-54f * u, -20f * u)
            cubicTo(-46f * u, -16f * u, -40f * u, -6f * u, -22f * u, -7f * u)
            lineTo(6f * u, -7f * u)
            cubicTo(16f * u, -7f * u, 22f * u, -17f * u, 30f * u, -16f * u)
            cubicTo(34f * u, -15f * u, 32f * u, -7f * u, 25f * u, 3f * u)
            cubicTo(19f * u, 10f * u, 12f * u, 11f * u, -6f * u, 11f * u)
            lineTo(-34f * u, 11f * u)
            cubicTo(-47f * u, 11f * u, -57f * u, -5f * u, -54f * u, -20f * u)
            close()
        }
        drawPath(
            path = hullPath,
            brush = Brush.verticalGradient(
                colors = listOf(sleighRed, sleighDarkRed),
                startY = -20f * u,
                endY = 12f * u,
            ),
        )

        // Ornate golden top trim rail
        val trimPath = Path().apply {
            moveTo(-54f * u, -20f * u)
            cubicTo(-46f * u, -16f * u, -40f * u, -6f * u, -22f * u, -7f * u)
            lineTo(6f * u, -7f * u)
            cubicTo(16f * u, -7f * u, 22f * u, -17f * u, 30f * u, -16f * u)
        }
        drawPath(
            path = trimPath,
            color = gold,
            style = Stroke(width = 2.8f * u, cap = StrokeCap.Round),
        )

        // Decorative golden swirl & star emblem on sleigh side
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

        // Glowing golden bow lantern
        val lanternPos = Offset(28f * u, -14.5f * u)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF59D).copy(alpha = 0.85f * alpha),
                    Color(0xFFFFD54F).copy(alpha = 0.25f * alpha),
                    Color.Transparent,
                ),
                center = lanternPos,
                radius = 11f * u,
            ),
            radius = 11f * u,
            center = lanternPos,
        )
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
