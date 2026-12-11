package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.example.R
import com.example.player.AudioBeatState
import com.example.player.PlaybackUiState
import com.example.ui.util.DynamicAlbumColors

/**
 * Extra bottom clearance needed by scrollable lists so the final items can scroll cleanly
 * above the floating collapsible bottom dock and mini-player.
 */
val LocalBottomDockClearance = compositionLocalOf { 0.dp }

/**
 * Apple iOS 26 Music-inspired floating bottom dock with scroll-driven morphing:
 * - Expanded (`collapsed == false`): Full rounded floating pill tab bar at the bottom, with the
 *   rounded Mini Player floating directly above it.
 * - Collapsed (`collapsed == true`, triggered when scrolling down): The tab bar smoothly shrinks
 *   to the left into a circular Home button (`58.dp`), while the Mini Player glides downward onto
 *   the exact same horizontal row beside it with full pill-rounded corners.
 * - Tapping the circular Home button (or scrolling back up) smoothly unfurls the full tab bar.
 */
@Composable
fun AppleCollapsibleMusicDock(
    items: List<GlassNavTabItem>,
    playbackState: PlaybackUiState,
    beatState: AudioBeatState,
    paletteColors: DynamicAlbumColors,
    collapsed: Boolean,
    onExpandDock: () -> Unit,
    onExpandPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val hasTrack = playbackState.currentTrack != null

    val collapseFraction by animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = 380f,
        ),
        label = "apple_dock_collapse_fraction",
    )

    val circleSize = 58.dp
    val expandedNavHeight = 62.dp
    val collapsedNavHeight = circleSize
    val expandedMiniHeight = 64.dp
    val collapsedMiniHeight = circleSize
    val stackedGap = 8.dp
    val inlineGap = 10.dp

    val containerHeight = if (hasTrack) {
        lerp(expandedNavHeight + stackedGap + expandedMiniHeight, collapsedNavHeight, collapseFraction)
    } else {
        lerp(expandedNavHeight, collapsedNavHeight, collapseFraction)
    }

    val scrimBottomColor = if (glassEnabled) {
        Color(0xFF050914).copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.background.copy(alpha = 0.90f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        scrimBottomColor.copy(alpha = scrimBottomColor.alpha * 0.45f),
                        scrimBottomColor,
                    ),
                ),
            )
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(containerHeight),
        ) {
            val fullWidth = maxWidth

            // 1. Floating Mini Player — glides down to sit inline beside the circular Home button
            if (hasTrack) {
                val collapsedMiniWidth = (fullWidth - circleSize - inlineGap).coerceAtLeast(160.dp)
                val miniWidth = lerp(fullWidth, collapsedMiniWidth, collapseFraction)
                val miniHeight = lerp(expandedMiniHeight, collapsedMiniHeight, collapseFraction)
                val miniOffsetX = lerp(0.dp, circleSize + inlineGap, collapseFraction)
                val miniOffsetYFromBottom = lerp(expandedNavHeight + stackedGap, 0.dp, collapseFraction)
                val miniCornerRadius = lerp(24.dp, miniHeight / 2f, collapseFraction)

                CollapsibleMiniPlayerPill(
                    playbackState = playbackState,
                    beatState = beatState,
                    paletteColors = paletteColors,
                    collapseFraction = collapseFraction,
                    cornerRadius = miniCornerRadius,
                    glassEnabled = glassEnabled,
                    onExpand = onExpandPlayer,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = miniOffsetX, y = -miniOffsetYFromBottom)
                        .width(miniWidth)
                        .height(miniHeight),
                )
            }

            // 2. Bottom Navigation Pill -> shrinks smoothly to the left into a round Home button
            val navWidth = lerp(fullWidth, circleSize, collapseFraction)
            val navHeight = lerp(expandedNavHeight, collapsedNavHeight, collapseFraction)
            val navCornerRadius = lerp(31.dp, circleSize / 2f, collapseFraction)
            val navShape = RoundedCornerShape(navCornerRadius)

            val tabsAlpha = (1f - collapseFraction * 2.15f).coerceIn(0f, 1f)
            val homeButtonAlpha = ((collapseFraction - 0.30f) / 0.70f).coerceIn(0f, 1f)
            val homeButtonScale = lerp(0.60f, 1f, homeButtonAlpha)

            val navSurfaceModifier = if (glassEnabled) {
                Modifier
                    .shadow(
                        elevation = 20.dp,
                        shape = navShape,
                        ambientColor = Color.Black.copy(alpha = 0.65f),
                        spotColor = paletteColors.accent.copy(alpha = 0.32f),
                    )
                    .liquidGlass(shape = navShape, strong = true)
            } else {
                Modifier
                    .shadow(
                        elevation = 14.dp,
                        shape = navShape,
                        ambientColor = Color.Black.copy(alpha = 0.55f),
                        spotColor = paletteColors.accent.copy(alpha = 0.22f),
                    )
                    .clip(navShape)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                        shape = navShape,
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = navShape,
                    )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(navWidth)
                    .height(navHeight)
                    .then(navSurfaceModifier),
                contentAlignment = Alignment.Center,
            ) {
                // Expanded 5-tab bar content
                if (tabsAlpha > 0.02f) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = tabsAlpha }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEach { tab ->
                            val pillBg by animateColorAsState(
                                targetValue = if (tab.selected) {
                                    if (glassEnabled) {
                                        Color.White.copy(alpha = 0.20f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    }
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = tween(220),
                                label = "dock_tab_bg",
                            )
                            val contentTint by animateColorAsState(
                                targetValue = if (tab.selected) {
                                    if (glassEnabled) Color.White else MaterialTheme.colorScheme.onSurface
                                } else {
                                    if (glassEnabled) {
                                        Color.White.copy(alpha = 0.62f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                },
                                animationSpec = tween(220),
                                label = "dock_tab_tint",
                            )
                            val iconTint = if (tab.selected) {
                                if (glassEnabled) paletteColors.accent else MaterialTheme.colorScheme.primary
                            } else {
                                contentTint
                            }

                            val interactionSource = remember { MutableInteractionSource() }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(26.dp))
                                    .background(pillBg)
                                    .then(
                                        if (tab.selected) {
                                            Modifier.border(
                                                width = 0.75.dp,
                                                color = if (glassEnabled) {
                                                    Color.White.copy(alpha = 0.34f)
                                                } else {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                                },
                                                shape = RoundedCornerShape(26.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable(
                                        enabled = !collapsed,
                                        interactionSource = interactionSource,
                                        indication = ripple(bounded = true),
                                        onClick = tab.onClick,
                                    )
                                    .padding(vertical = 5.dp, horizontal = 4.dp)
                                    .testTag(tab.tag),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = if (tab.selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                    tint = iconTint,
                                    modifier = Modifier.size(21.dp),
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 10.5.sp,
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

                // Collapsed circular Home expand button (Apple iOS 26 style)
                if (homeButtonAlpha > 0.02f) {
                    val expandDesc = stringResource(R.string.dock_expand_navigation)
                    val buttonInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .clickable(
                                enabled = collapsed,
                                interactionSource = buttonInteraction,
                                indication = ripple(bounded = true),
                                role = Role.Button,
                                onClick = onExpandDock,
                            )
                            .semantics { contentDescription = expandDesc }
                            .testTag("dock_expand_home_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .graphicsLayer {
                                    alpha = homeButtonAlpha
                                    scaleX = homeButtonScale
                                    scaleY = homeButtonScale
                                }
                                .clip(CircleShape)
                                .background(
                                    if (glassEnabled) {
                                        Color.White.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    },
                                )
                                .border(
                                    width = 0.85.dp,
                                    color = if (glassEnabled) {
                                        Color.White.copy(alpha = 0.32f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                                    },
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = expandDesc,
                                tint = if (glassEnabled) Color.White else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleMiniPlayerPill(
    playbackState: PlaybackUiState,
    beatState: AudioBeatState,
    paletteColors: DynamicAlbumColors,
    collapseFraction: Float,
    cornerRadius: Dp,
    glassEnabled: Boolean,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val miniBassScale by animateFloatAsState(
        targetValue = if (playbackState.isPlaying) 1f + beatState.bassLevel * 0.065f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "collapsible_mini_bass_scale",
    )
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val shape = RoundedCornerShape(cornerRadius)
    val artworkSize = lerp(44.dp, 40.dp, collapseFraction)
    // Concentric Apple corner radius: transitions from sleek rounded square to smooth circle
    val artworkCorner = lerp(12.dp, artworkSize / 2f, collapseFraction)
    val startPad = lerp(10.dp, 8.dp, collapseFraction)
    val endPad = lerp(6.dp, 4.dp, collapseFraction)
    val progressHorizontalInset = lerp(18.dp, 22.dp, collapseFraction)

    val containerModifier = if (glassEnabled) {
        Modifier
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.58f),
                spotColor = paletteColors.accent.copy(alpha = 0.28f),
            )
            .liquidGlass(
                shape = shape,
                strong = true,
                accentTint = paletteColors.topGlow,
            )
    } else {
        Modifier
            .shadow(
                elevation = 12.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.50f),
                spotColor = paletteColors.topGlow.copy(alpha = 0.30f),
            )
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        paletteColors.topGlow.copy(alpha = 0.94f),
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.98f),
                    ),
                ),
                shape = shape,
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.26f),
                        Color.White.copy(alpha = 0.08f),
                    ),
                ),
                shape = shape,
            )
    }

    Box(
        modifier = modifier
            .then(containerModifier)
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = startPad, end = endPad, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArtwork(
                url = track.thumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier
                    .size(artworkSize)
                    .graphicsLayer {
                        scaleX = miniBassScale
                        scaleY = miniBassScale
                    },
                cornerRadius = artworkCorner,
            )
            Spacer(modifier = Modifier.width(lerp(11.dp, 9.dp, collapseFraction)))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = track.title,
                        style = if (collapseFraction > 0.5f) {
                            MaterialTheme.typography.titleSmall
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (playbackState.isPlaying && collapseFraction < 0.65f) {
                        MiniBeatIndicatorBars(
                            isPlaying = true,
                            beatState = beatState,
                            paletteColors = paletteColors,
                        )
                    }
                }
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .testTag("mini_player_play_pause"),
            ) {
                if (playbackState.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.4.dp,
                        color = Color.White,
                    )
                } else {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (playbackState.isPlaying) R.string.player_pause else R.string.player_play,
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .testTag("mini_player_next"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.player_next),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Sleek inset pill progress bar tucked inside the rounded bottom edge
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = progressHorizontalInset, vertical = 2.5.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(paletteColors.accent),
            )
        }
    }
}
