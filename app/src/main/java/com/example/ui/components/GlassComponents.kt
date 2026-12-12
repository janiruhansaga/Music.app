package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.preferences.AppColorPalette
import com.example.ui.theme.palettePreviewTokens
import com.example.ui.util.DynamicAlbumColors

/**
 * Opt-in CompositionLocal for the Apple iOS Liquid Glass UI mode.
 * Defaults to `false` so users only experience Glass UI when they explicitly toggle it ON in Settings.
 */
val LocalGlassUiEnabled = compositionLocalOf { false }

/**
 * Ambient luminous iOS-style mesh canvas rendered behind the entire app when Glass UI is enabled,
 * giving translucent frosted cards, floating dock pills, and overlays vivid color refraction
 * synchronized with the user's chosen [AppColorPalette].
 */
@Composable
fun GlassAmbientBackdrop(
    paletteColors: DynamicAlbumColors,
    enabled: Boolean,
    colorPalette: AppColorPalette = AppColorPalette.CRIMSON_NIGHT,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    val tokens = palettePreviewTokens(colorPalette)

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                if (size.width <= 0f || size.height <= 0f) {
                    return@drawWithCache onDrawBehind {}
                }
                val topLeftBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.primary.copy(alpha = 0.30f),
                        tokens.primary.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.16f, size.height * 0.14f),
                    radius = (size.width * 0.85f).coerceAtLeast(1f),
                )
                val midRightBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.secondary.copy(alpha = 0.24f),
                        paletteColors.accent.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.44f),
                    radius = (size.width * 0.80f).coerceAtLeast(1f),
                )
                val bottomLeftBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.tertiary.copy(alpha = 0.22f),
                        tokens.primary.copy(alpha = 0.06f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.25f, size.height * 0.88f),
                    radius = (size.width * 0.78f).coerceAtLeast(1f),
                )
                onDrawBehind {
                    drawRect(color = tokens.canvas)
                    drawCircle(brush = topLeftBrush)
                    drawCircle(brush = midRightBrush)
                    drawCircle(brush = bottomLeftBrush)
                }
            },
    )
}

/**
 * Applies an authentic Apple iOS Liquid Glass frosted material with translucent dark smoked depth,
 * diagonal white sheen, and a crisp specular rim highlight.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    strong: Boolean = false,
    accentTint: Color? = null,
): Modifier {
    val baseAlpha = if (strong) 0.62f else 0.44f
    val sheenTop = if (strong) 0.22f else 0.16f
    val sheenMid = if (strong) 0.08f else 0.05f
    val sheenBottom = if (strong) 0.14f else 0.10f
    val borderTop = if (strong) 0.48f else 0.34f
    val borderBottom = if (strong) 0.18f else 0.12f

    return this
        .clip(shape)
        .background(
            color = (accentTint ?: Color(0xFF121626)).copy(alpha = baseAlpha),
            shape = shape,
        )
        .background(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = sheenTop),
                    Color.White.copy(alpha = sheenMid),
                    Color.White.copy(alpha = sheenBottom),
                ),
            ),
            shape = shape,
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = borderTop),
                    Color.White.copy(alpha = 0.08f),
                    Color.White.copy(alpha = borderBottom),
                ),
            ),
            shape = shape,
        )
}

/**
 * Adaptive card container: renders as an Apple frosted Liquid Glass panel when Glass UI is ON,
 * or as a standard Material 3 tonal surface card when Glass UI is OFF.
 */
@Composable
fun AdaptiveGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    strongGlass: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val shape = RoundedCornerShape(cornerRadius)

    if (glassEnabled) {
        Box(
            modifier = modifier
                .shadow(
                    elevation = if (strongGlass) 14.dp else 8.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color.Black.copy(alpha = 0.45f),
                )
                .liquidGlass(shape = shape, strong = strongGlass)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
                content()
            }
        }
    } else {
        if (onClick != null) {
            Surface(
                onClick = onClick,
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = modifier,
            ) {
                content()
            }
        } else {
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = modifier,
            ) {
                content()
            }
        }
    }
}

data class GlassNavTabItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val selected: Boolean,
    val tag: String,
    val onClick: () -> Unit,
)

/**
 * Apple iOS Liquid Glass floating pill bottom navigation bar.
 * Designed to fit 4 tabs cleanly on every mobile phone width (320dp+) with 48dp+ touch targets.
 */
@Composable
fun AppleGlassFloatingNavBar(
    items: List<GlassNavTabItem>,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(32.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 20.dp,
                    shape = pillShape,
                    ambientColor = Color.Black.copy(alpha = 0.65f),
                    spotColor = accentColor.copy(alpha = 0.30f),
                )
                .liquidGlass(shape = pillShape, strong = true)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { tab ->
                val pillBg by animateColorAsState(
                    targetValue = if (tab.selected) Color.White.copy(alpha = 0.20f) else Color.Transparent,
                    animationSpec = tween(220),
                    label = "glass_tab_bg",
                )
                val contentTint by animateColorAsState(
                    targetValue = if (tab.selected) Color.White else Color.White.copy(alpha = 0.62f),
                    animationSpec = tween(220),
                    label = "glass_tab_tint",
                )

                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(pillBg)
                        .then(
                            if (tab.selected) {
                                Modifier.border(
                                    width = 0.75.dp,
                                    color = Color.White.copy(alpha = 0.34f),
                                    shape = RoundedCornerShape(26.dp),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = tab.onClick,
                        )
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                        .testTag(tab.tag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (tab.selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.label,
                        tint = if (tab.selected) accentColor else contentTint,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (tab.selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentTint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
