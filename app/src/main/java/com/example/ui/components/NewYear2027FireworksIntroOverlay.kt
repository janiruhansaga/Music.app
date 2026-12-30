package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private data class PyroGlyphSpark(
    val normX: Float,        // 0..1 horizontal target on canvas
    val normY: Float,        // 0..1 vertical target on canvas
    val originX: Float,      // launch burst origin X (0..1)
    val originY: Float,      // launch burst origin Y (0..1)
    val burstDelaySec: Float,
    val primaryColor: Color,
    val secondaryColor: Color,
    val baseRadiusDp: Float,
    val twinkleSpeed: Float,
    val twinklePhase: Float,
    val driftVx: Float,      // dissolve ember drift X (fraction/sec)
    val driftGravity: Float, // dissolve ember downward gravity factor
    val isHeroYear: Boolean,
)

private data class IntroAmbientShell(
    val bx: Float,
    val by: Float,
    val launchDelaySec: Float,
    val launchDurSec: Float,
    val burstDurSec: Float,
    val maxRadiusDp: Float,
    val primary: Color,
    val secondary: Color,
    val isWillow: Boolean,
    val sparkAngles: FloatArray,
    val sparkSpeeds: FloatArray,
    val sparkInner: BooleanArray,
)

private val IntroGold = Color(0xFFFFD740)
private val IntroChampagne = Color(0xFFFFF3B0)
private val IntroAmber = Color(0xFFFF9800)
private val IntroMagenta = Color(0xFFFF3EB5)
private val IntroCyan = Color(0xFF00F0FF)
private val IntroViolet = Color(0xFFB366FF)
private val IntroCoral = Color(0xFFFF4D6D)
private val IntroEmerald = Color(0xFF2EE8A5)
private val IntroWhite = Color(0xFFFFFDF7)
private val IntroNightCenter = Color(0xE00C1230)
private val IntroNightEdge = Color(0xEA040614)

private val FONT_5X7: Map<Char, List<String>> = mapOf(
    'H' to listOf(
        "10001",
        "10001",
        "10001",
        "11111",
        "10001",
        "10001",
        "10001",
    ),
    'A' to listOf(
        "01110",
        "10001",
        "10001",
        "11111",
        "10001",
        "10001",
        "10001",
    ),
    'P' to listOf(
        "11110",
        "10001",
        "10001",
        "11110",
        "10000",
        "10000",
        "10000",
    ),
    'Y' to listOf(
        "10001",
        "10001",
        "01010",
        "00100",
        "00100",
        "00100",
        "00100",
    ),
    'N' to listOf(
        "10001",
        "11001",
        "10101",
        "10011",
        "10001",
        "10001",
        "10001",
    ),
    'E' to listOf(
        "11111",
        "10000",
        "10000",
        "11110",
        "10000",
        "10000",
        "11111",
    ),
    'W' to listOf(
        "10001",
        "10001",
        "10001",
        "10101",
        "10101",
        "11011",
        "10001",
    ),
    'R' to listOf(
        "11110",
        "10001",
        "10001",
        "11110",
        "10100",
        "10010",
        "10001",
    ),
    ' ' to listOf(
        "000",
        "000",
        "000",
        "000",
        "000",
        "000",
        "000",
    ),
)

private val HERO_DIGITS_7X9: Map<Char, List<String>> = mapOf(
    '2' to listOf(
        "0111110",
        "1100011",
        "0000011",
        "0000110",
        "0011100",
        "0110000",
        "1100000",
        "1111111",
        "1111111",
    ),
    '0' to listOf(
        "0111110",
        "1100011",
        "1100111",
        "1101011",
        "1110011",
        "1100011",
        "1100011",
        "1100011",
        "0111110",
    ),
    '7' to listOf(
        "1111111",
        "1111111",
        "0000011",
        "0000110",
        "0001100",
        "0011000",
        "0011000",
        "0011000",
        "0011000",
    ),
)

private fun sampleFireworkLine(
    text: String,
    glyphMap: Map<Char, List<String>>,
    centerY: Float,
    maxWidthFraction: Float,
    rowPitchRatio: Float,
    burstOriginX: Float,
    burstOriginY: Float,
    burstDelaySec: Float,
    primaryColor: Color,
    secondaryColor: Color,
    baseRadiusDp: Float,
    isHeroYear: Boolean,
    rng: Random,
): List<PyroGlyphSpark> {
    val gapCols = if (isHeroYear) 2 else 1
    var totalCols = 0
    val glyphs = text.map { ch ->
        val grid = glyphMap[ch] ?: FONT_5X7[' ']!!
        totalCols += grid[0].length + gapCols
        grid
    }
    totalCols = (totalCols - gapCols).coerceAtLeast(1)
    val rows = glyphs.firstOrNull()?.size ?: 7

    val cellX = maxWidthFraction / totalCols.toFloat()
    val cellY = cellX * rowPitchRatio
    val startX = 0.5f - (totalCols * cellX) * 0.5f
    val startY = centerY - (rows * cellY) * 0.5f

    val out = mutableListOf<PyroGlyphSpark>()
    var cursorCol = 0
    for (g in glyphs) {
        val w = g[0].length
        for (r in 0 until rows) {
            val rowStr = g[r]
            for (c in 0 until w) {
                if (rowStr[c] == '1') {
                    val jitterX = (rng.nextFloat() - 0.5f) * cellX * 0.18f
                    val jitterY = (rng.nextFloat() - 0.5f) * cellY * 0.18f
                    val tx = startX + (cursorCol + c + 0.5f) * cellX + jitterX
                    val ty = startY + (r + 0.5f) * cellY + jitterY
                    out += PyroGlyphSpark(
                        normX = tx,
                        normY = ty,
                        originX = burstOriginX,
                        originY = burstOriginY,
                        burstDelaySec = burstDelaySec + rng.nextFloat() * 0.10f,
                        primaryColor = if (rng.nextFloat() < 0.72f) primaryColor else secondaryColor,
                        secondaryColor = secondaryColor,
                        baseRadiusDp = baseRadiusDp * (0.88f + rng.nextFloat() * 0.28f),
                        twinkleSpeed = 12f + rng.nextFloat() * 14f,
                        twinklePhase = rng.nextFloat() * (2f * PI.toFloat()),
                        driftVx = (rng.nextFloat() - 0.5f) * 0.055f,
                        driftGravity = 0.08f + rng.nextFloat() * 0.09f,
                        isHeroYear = isHeroYear,
                    )
                }
            }
        }
        cursorCol += w + gapCols
    }
    return out
}

/**
 * Full-screen launch celebration where ascending golden rockets detonate into luminous firework
 * particles spelling out "HAPPY NEW YEAR" and "2027", framed by multi-color chrysanthemum and
 * golden willow bursts before gracefully dissolving into falling embers.
 */
@Composable
fun NewYear2027FireworksIntroOverlay(
    enabled: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return

    val overlayAlpha = remember { Animatable(0f) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }

    val textSparks = remember {
        val rng = Random(20272027)
        buildList {
            // Line 1: HAPPY (Neon Magenta & Champagne Gold fireworks)
            addAll(
                sampleFireworkLine(
                    text = "HAPPY",
                    glyphMap = FONT_5X7,
                    centerY = 0.30f,
                    maxWidthFraction = 0.66f,
                    rowPitchRatio = 0.58f,
                    burstOriginX = 0.50f,
                    burstOriginY = 0.30f,
                    burstDelaySec = 0.56f,
                    primaryColor = IntroMagenta,
                    secondaryColor = IntroChampagne,
                    baseRadiusDp = 2.7f,
                    isHeroYear = false,
                    rng = rng,
                ),
            )
            // Line 2: NEW YEAR (Electric Cyan & 24K Gold fireworks)
            addAll(
                sampleFireworkLine(
                    text = "NEW YEAR",
                    glyphMap = FONT_5X7,
                    centerY = 0.42f,
                    maxWidthFraction = 0.86f,
                    rowPitchRatio = 0.58f,
                    burstOriginX = 0.50f,
                    burstOriginY = 0.42f,
                    burstDelaySec = 0.72f,
                    primaryColor = IntroCyan,
                    secondaryColor = IntroGold,
                    baseRadiusDp = 2.5f,
                    isHeroYear = false,
                    rng = rng,
                ),
            )
            // Line 3: 2027 (Giant blazing 24K Gold & Amber hero pyrotechnic digits)
            addAll(
                sampleFireworkLine(
                    text = "2027",
                    glyphMap = HERO_DIGITS_7X9,
                    centerY = 0.585f,
                    maxWidthFraction = 0.78f,
                    rowPitchRatio = 0.62f,
                    burstOriginX = 0.50f,
                    burstOriginY = 0.585f,
                    burstDelaySec = 0.90f,
                    primaryColor = IntroGold,
                    secondaryColor = IntroAmber,
                    baseRadiusDp = 3.5f,
                    isHeroYear = true,
                    rng = rng,
                ),
            )
        }
    }

    val ambientShells = remember {
        val rng = Random(20270101)
        val specs = listOf(
            Triple(0.18f, 0.16f, IntroGold to IntroMagenta),
            Triple(0.82f, 0.15f, IntroCyan to IntroGold),
            Triple(0.14f, 0.48f, IntroViolet to IntroCyan),
            Triple(0.86f, 0.46f, IntroCoral to IntroGold),
            Triple(0.24f, 0.76f, IntroEmerald to IntroChampagne),
            Triple(0.76f, 0.75f, IntroMagenta to IntroCyan),
            Triple(0.50f, 0.12f, IntroGold to IntroChampagne),
            Triple(0.32f, 0.20f, IntroAmber to IntroCoral),
            Triple(0.70f, 0.21f, IntroCyan to IntroViolet),
            Triple(0.50f, 0.80f, IntroGold to IntroMagenta),
        )
        specs.mapIndexed { idx, (bx, by, colors) ->
            val outerCount = 24
            val innerCount = 12
            val total = outerCount + innerCount
            val angles = FloatArray(total)
            val speeds = FloatArray(total)
            val inner = BooleanArray(total)
            for (s in 0 until outerCount) {
                angles[s] = (s.toFloat() / outerCount) * (2f * PI.toFloat()) + (rng.nextFloat() - 0.5f) * 0.14f
                speeds[s] = 0.78f + rng.nextFloat() * 0.30f
                inner[s] = false
            }
            for (s in 0 until innerCount) {
                val k = outerCount + s
                angles[k] = ((s + 0.5f) / innerCount) * (2f * PI.toFloat())
                speeds[k] = 0.42f + rng.nextFloat() * 0.18f
                inner[k] = true
            }
            IntroAmbientShell(
                bx = bx,
                by = by,
                launchDelaySec = 0.08f + idx * 0.27f,
                launchDurSec = 0.48f,
                burstDurSec = 1.95f,
                maxRadiusDp = 64f + (idx % 3) * 18f,
                primary = colors.first,
                secondary = colors.second,
                isWillow = idx % 3 == 0,
                sparkAngles = angles,
                sparkSpeeds = speeds,
                sparkInner = inner,
            )
        }
    }

    LaunchedEffect(Unit) {
        overlayAlpha.animateTo(1f, animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing))
        delay(3_850L)
        overlayAlpha.animateTo(0f, animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing))
        onFinished()
    }

    LaunchedEffect(Unit) {
        lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSec += dt
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val skipInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .clickable(
                interactionSource = skipInteraction,
                indication = null,
                onClick = onFinished,
            )
            .testTag("new_year_2027_intro_overlay"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val t = elapsedSec
            val densityPx = density

            // 1. Rich festive midnight-sky radial veil
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(IntroNightCenter, IntroNightEdge),
                    center = Offset(w * 0.5f, h * 0.44f),
                    radius = maxOf(w, h) * 0.78f,
                ),
            )

            // 2. Surrounding celebratory fireworks (chrysanthemum & golden willow)
            for (shell in ambientShells) {
                val local = t - shell.launchDelaySec
                if (local < 0f) continue
                val cx = shell.bx * w
                val cy = shell.by * h

                if (local < shell.launchDurSec) {
                    val p = (local / shell.launchDurSec).coerceIn(0f, 1f)
                    val eased = 1f - (1f - p).pow(2.2f)
                    val startY = h * 0.96f
                    val hy = startY + (cy - startY) * eased
                    val prevEased = 1f - (1f - (p - 0.14f).coerceAtLeast(0f)).pow(2.2f)
                    val ty = startY + (cy - startY) * prevEased
                    drawLine(
                        color = IntroGold.copy(alpha = 0.75f * p),
                        start = Offset(cx, ty),
                        end = Offset(cx, hy),
                        strokeWidth = 2.4f * densityPx,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = IntroWhite.copy(alpha = 0.95f),
                        radius = 2.5f * densityPx,
                        center = Offset(cx, hy),
                    )
                } else {
                    val burstAge = local - shell.launchDurSec
                    if (burstAge >= shell.burstDurSec) continue
                    val p = (burstAge / shell.burstDurSec).coerceIn(0f, 1f)
                    val maxR = shell.maxRadiusDp * densityPx
                    val expand = 1f - (1f - p).pow(2.6f)
                    val tailStep = if (shell.isWillow) 0.15f else 0.095f
                    val prevP = (p - tailStep).coerceAtLeast(0f)
                    val prevExpand = 1f - (1f - prevP).pow(2.6f)
                    val grav = (if (shell.isWillow) 64f else 36f) * densityPx
                    val drop = grav * p * p
                    val prevDrop = grav * prevP * prevP

                    if (p < 0.25f) {
                        val flash = 1f - (p / 0.25f)
                        drawCircle(
                            color = shell.primary.copy(alpha = flash * 0.30f),
                            radius = maxR * (0.20f + 0.45f * (p / 0.25f)),
                            center = Offset(cx, cy),
                        )
                        drawCircle(
                            color = IntroWhite.copy(alpha = flash * 0.65f),
                            radius = maxR * 0.15f,
                            center = Offset(cx, cy),
                        )
                    }

                    val life = when {
                        p < 0.08f -> p / 0.08f
                        p < 0.60f -> 1f
                        else -> ((1f - p) / 0.40f).pow(1.4f)
                    }.coerceIn(0f, 1f)

                    val count = shell.sparkAngles.size
                    for (s in 0 until count) {
                        val cosA = cos(shell.sparkAngles[s])
                        val sinA = sin(shell.sparkAngles[s])
                        val spd = shell.sparkSpeeds[s]
                        val sx = cx + cosA * maxR * spd * expand
                        val sy = cy + sinA * maxR * spd * expand + drop
                        val px = cx + cosA * maxR * spd * prevExpand
                        val py = cy + sinA * maxR * spd * prevExpand + prevDrop

                        val twinkle = if (p > 0.30f) 0.60f + 0.40f * sin(t * 18f + s * 1.3f) else 1f
                        val alpha = (life * twinkle).coerceIn(0f, 1f)
                        if (alpha <= 0.02f) continue

                        val col = if (shell.sparkInner[s]) shell.secondary else shell.primary
                        val rad = (if (shell.sparkInner[s]) 1.9f else 2.5f) * densityPx * (1f - 0.30f * p)
                        drawLine(
                            color = col.copy(alpha = alpha * 0.60f),
                            start = Offset(px, py),
                            end = Offset(sx, sy),
                            strokeWidth = (rad * 1.15f).coerceAtLeast(1.2f),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(
                            color = col.copy(alpha = alpha * 0.28f),
                            radius = rad * 2.3f,
                            center = Offset(sx, sy),
                        )
                        drawCircle(
                            color = col.copy(alpha = alpha * 0.95f),
                            radius = rad,
                            center = Offset(sx, sy),
                        )
                        if (p < 0.72f) {
                            drawCircle(
                                color = IntroWhite.copy(alpha = alpha * 0.85f),
                                radius = rad * 0.45f,
                                center = Offset(sx, sy),
                            )
                        }
                    }
                }
            }

            // 3. Trio of main hero golden launch rockets shooting up to form HAPPY / NEW YEAR / 2027
            val heroLaunches = arrayOf(
                floatArrayOf(0.50f, 0.30f, 0.56f),
                floatArrayOf(0.50f, 0.42f, 0.72f),
                floatArrayOf(0.50f, 0.585f, 0.90f),
            )
            for (hl in heroLaunches) {
                val tx = hl[0] * w
                val ty = hl[1] * h
                val detTime = hl[2]
                if (t < detTime) {
                    val p = (t / detTime).coerceIn(0f, 1f)
                    val eased = 1f - (1f - p).pow(2.1f)
                    val startY = h * 0.98f
                    val hy = startY + (ty - startY) * eased
                    val prevEased = 1f - (1f - (p - 0.16f).coerceAtLeast(0f)).pow(2.1f)
                    val tailY = startY + (ty - startY) * prevEased
                    drawLine(
                        color = IntroGold.copy(alpha = 0.88f),
                        start = Offset(tx, tailY),
                        end = Offset(tx, hy),
                        strokeWidth = 3.2f * densityPx,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = IntroGold.copy(alpha = 0.45f),
                        radius = 8f * densityPx,
                        center = Offset(tx, hy),
                    )
                    drawCircle(
                        color = IntroWhite,
                        radius = 3.2f * densityPx,
                        center = Offset(tx, hy),
                    )
                } else {
                    val flashAge = t - detTime
                    if (flashAge < 0.38f) {
                        val f = 1f - (flashAge / 0.38f)
                        drawCircle(
                            color = IntroGold.copy(alpha = f * 0.32f),
                            radius = (40f + 120f * (flashAge / 0.38f)) * densityPx,
                            center = Offset(tx, ty),
                        )
                        drawCircle(
                            color = IntroWhite.copy(alpha = f * 0.70f),
                            radius = 28f * densityPx * f,
                            center = Offset(tx, ty),
                        )
                    }
                }
            }

            // 4. Pyrotechnic Particle Sky-Writing: "HAPPY" / "NEW YEAR" / "2027"
            val dissolveStartSec = 3.30f
            for (spark in textSparks) {
                val age = t - spark.burstDelaySec
                if (age < 0f) continue

                val assembleDuration = 0.62f
                val assembleP = (age / assembleDuration).coerceIn(0f, 1f)
                val eased = 1f - (1f - assembleP).pow(3.0f)

                val ox = spark.originX * w
                val oy = spark.originY * h
                val tx = spark.normX * w
                val ty = spark.normY * h

                // Dissolve ember fall after dissolveStartSec
                val dissolveAge = (t - dissolveStartSec).coerceAtLeast(0f)
                val dissolveDx = spark.driftVx * w * dissolveAge
                val dissolveDy = spark.driftGravity * h * dissolveAge * dissolveAge

                val sx = ox + (tx - ox) * eased + dissolveDx
                val sy = oy + (ty - oy) * eased + dissolveDy

                val shimmer = 0.70f + 0.30f * sin(t * spark.twinkleSpeed + spark.twinklePhase)
                val fadeOut = if (dissolveAge > 0f) (1f - dissolveAge / 1.15f).coerceIn(0f, 1f) else 1f
                val alpha = (shimmer * fadeOut * (0.25f + 0.75f * assembleP)).coerceIn(0f, 1f)
                if (alpha <= 0.02f) continue

                val rPx = spark.baseRadiusDp * densityPx * (if (assembleP < 1f) 0.85f + 0.35f * assembleP else 1f)

                // Flying spark comet trail while assembling OR while dissolving into falling embers
                if (assembleP < 0.96f) {
                    val prevP = ((age - 0.07f) / assembleDuration).coerceIn(0f, 1f)
                    val prevEased = 1f - (1f - prevP).pow(3.0f)
                    val px = ox + (tx - ox) * prevEased
                    val py = oy + (ty - oy) * prevEased
                    drawLine(
                        color = spark.primaryColor.copy(alpha = alpha * 0.58f),
                        start = Offset(px, py),
                        end = Offset(sx, sy),
                        strokeWidth = rPx * 1.1f,
                        cap = StrokeCap.Round,
                    )
                } else if (dissolveAge > 0.02f) {
                    val prevDissolve = (dissolveAge - 0.09f).coerceAtLeast(0f)
                    val px = tx + spark.driftVx * w * prevDissolve
                    val py = ty + spark.driftGravity * h * prevDissolve * prevDissolve
                    drawLine(
                        color = spark.secondaryColor.copy(alpha = alpha * 0.55f),
                        start = Offset(px, py),
                        end = Offset(sx, sy),
                        strokeWidth = rPx * 0.95f,
                        cap = StrokeCap.Round,
                    )
                }

                // Radiant glow halo
                drawCircle(
                    color = spark.primaryColor.copy(alpha = alpha * (if (spark.isHeroYear) 0.32f else 0.26f)),
                    radius = rPx * (if (spark.isHeroYear) 2.9f else 2.4f),
                    center = Offset(sx, sy),
                )
                // Bright firework ember body
                drawCircle(
                    color = spark.primaryColor.copy(alpha = alpha * 0.96f),
                    radius = rPx,
                    center = Offset(sx, sy),
                )
                // Hot white pyrotechnic core
                drawCircle(
                    color = IntroWhite.copy(alpha = alpha * 0.92f),
                    radius = rPx * 0.48f,
                    center = Offset(sx, sy),
                )
            }
        }

        // Subtle celebratory brand subtitle beneath the 2027 firework sparks
        val subtitleAlpha = ((elapsedSec - 1.25f) / 0.55f).coerceIn(0f, 1f) *
            (1f - ((elapsedSec - 3.45f) / 0.70f).coerceIn(0f, 1f))
        if (subtitleAlpha > 0.01f) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0x55181C3A),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp)
                    .graphicsLayer { alpha = subtitleAlpha },
            ) {
                Text(
                    text = "JH MUSIC • HAPPY NEW YEAR 2027",
                    style = MaterialTheme.typography.labelLarge.copy(
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = IntroChampagne,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
        }

        // Accessible 48dp touch-target Skip button
        Surface(
            onClick = onFinished,
            shape = RoundedCornerShape(999.dp),
            color = Color(0x66161B36),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 16.dp)
                .minimumInteractiveComponentSize()
                .semantics { contentDescription = "Skip New Year 2027 fireworks intro" }
                .testTag("new_year_2027_intro_skip_button"),
        ) {
            Text(
                text = "Skip",
                style = MaterialTheme.typography.labelLarge,
                color = IntroWhite.copy(alpha = 0.92f),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}
