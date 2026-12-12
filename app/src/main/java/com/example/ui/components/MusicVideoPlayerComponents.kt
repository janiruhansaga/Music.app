package com.example.ui.components

import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.Track
import com.example.player.MusicVideoUiState
import com.example.player.PlaybackUiState
import com.example.ui.util.DynamicAlbumColors
import com.example.ui.util.formatDuration

/**
 * YouTube Music-style **Song | Video** segmented pill placed right above the artwork/video stage.
 */
@Composable
fun SongVideoModeTogglePill(
    isVideoMode: Boolean,
    onSelectVideoMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val pillShape = RoundedCornerShape(999.dp)
    Surface(
        shape = pillShape,
        color = if (glassEnabled) Color.Transparent else Color.Black.copy(alpha = 0.34f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier.then(
            if (glassEnabled) Modifier.liquidGlass(shape = pillShape, strong = true) else Modifier,
        ),
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeToggleChip(
                selected = !isVideoMode,
                icon = Icons.Rounded.MusicNote,
                label = stringResource(R.string.player_mode_song),
                onClick = { onSelectVideoMode(false) },
                testTag = "player_mode_song",
            )
            ModeToggleChip(
                selected = isVideoMode,
                icon = Icons.Rounded.OndemandVideo,
                label = stringResource(R.string.player_mode_video),
                onClick = { onSelectVideoMode(true) },
                testTag = "player_mode_video",
            )
        }
    }
}

@Composable
private fun ModeToggleChip(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) Color.White.copy(alpha = 0.24f) else Color.Transparent,
        modifier = Modifier.testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
            )
        }
    }
}

/**
 * Cinema rounded Music Video stage embedded inside [NowPlayingSheet].
 * Renders hardware-accelerated video via [TextureView] with blurred artwork fallback while loading,
 * quality pill, Official MV quick-switch, and Fullscreen toggle.
 */
@Composable
fun MusicVideoStageCard(
    track: Track,
    videoState: MusicVideoUiState,
    paletteColors: DynamicAlbumColors,
    onAttachTextureView: (TextureView?) -> Unit,
    onDetachTextureView: (TextureView) -> Unit,
    onRetryVideo: () -> Unit,
    onSwitchToOfficialMv: () -> Unit,
    onEnterFullScreen: () -> Unit,
    cornerRadius: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(cornerRadius)
    var currentTextureView by remember { mutableStateOf<TextureView?>(null) }

    DisposableEffect(currentTextureView) {
        val tv = currentTextureView
        if (tv != null) {
            onAttachTextureView(tv)
        }
        onDispose {
            if (tv != null) {
                onDetachTextureView(tv)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .shadow(
                elevation = 20.dp,
                shape = shape,
                ambientColor = paletteColors.accent.copy(alpha = 0.55f),
                spotColor = paletteColors.accent.copy(alpha = 0.65f),
            )
            .clip(shape)
            .background(Color.Black)
            .testTag("music_video_stage"),
        contentAlignment = Alignment.Center,
    ) {
        // Real hardware video rendering surface (respects exact video aspect ratio inside 16:9 frame)
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also { tv ->
                    currentTextureView = tv
                }
            },
            update = { tv ->
                if (currentTextureView !== tv) {
                    currentTextureView = tv
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .aspectRatio(videoState.aspectRatio, matchHeightConstraintsFirst = videoState.aspectRatio < 1.7f),
        )

        // Show dimmed album artwork underneath while video is loading or errored (no ugly black flash)
        if (!videoState.isReady || videoState.errorMessage != null) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f)),
            )
        }

        // Loading / Buffering / Official MV searching indicator
        if (videoState.isLoading || videoState.isBuffering || videoState.isSearchingOfficialMv) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.8.dp,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    text = if (videoState.isSearchingOfficialMv) {
                        stringResource(R.string.player_video_finding_mv)
                    } else {
                        stringResource(R.string.player_video_loading)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.90f),
                )
            }
        }

        // Inline Error + Retry / Official MV actions (audio keeps playing untouched!)
        if (!videoState.errorMessage.isNullOrBlank() && !videoState.isLoading && !videoState.isSearchingOfficialMv) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = videoState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onRetryVideo,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("music_video_retry_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.player_video_retry))
                    }
                    FilledTonalButton(
                        onClick = onSwitchToOfficialMv,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("music_video_error_official_mv_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.player_video_official_mv))
                    }
                }
            }
        }

        // Top-left Quality Badge
        if (videoState.isReady && !videoState.qualityLabel.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Text(
                    text = videoState.qualityLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        // Bottom-right Overlay Controls: Official MV switch + Fullscreen expand
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onSwitchToOfficialMv,
                enabled = !videoState.isSearchingOfficialMv,
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                modifier = Modifier.testTag("music_video_official_mv_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.player_video_official_mv),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }

            IconButton(
                onClick = onEnterFullScreen,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("music_video_fullscreen_button"),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = stringResource(R.string.player_video_fullscreen),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Edge-to-edge Fullscreen Cinema Music Video Overlay with tap-to-toggle transport controls.
 */
@Composable
fun FullScreenMusicVideoOverlay(
    track: Track,
    playbackState: PlaybackUiState,
    videoState: MusicVideoUiState,
    onAttachTextureView: (TextureView?) -> Unit,
    onDetachTextureView: (TextureView) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSwitchToOfficialMv: () -> Unit,
    onExitFullScreen: () -> Unit,
) {
    BackHandler(onBack = onExitFullScreen)

    var showControls by remember { mutableStateOf(true) }
    var currentTextureView by remember { mutableStateOf<TextureView?>(null) }

    DisposableEffect(currentTextureView) {
        val tv = currentTextureView
        if (tv != null) {
            onAttachTextureView(tv)
        }
        onDispose {
            if (tv != null) {
                onDetachTextureView(tv)
            }
        }
    }

    val durationMs = playbackState.durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val shownPosMs = if (isDragging) dragPos.toLong() else playbackState.positionMs.coerceIn(0L, durationMs)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                showControls = !showControls
            }
            .testTag("music_video_fullscreen_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also { tv -> currentTextureView = tv }
            },
            update = { tv ->
                if (currentTextureView !== tv) currentTextureView = tv
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(videoState.aspectRatio),
        )

        if (videoState.isLoading || videoState.isBuffering || videoState.isSearchingOfficialMv) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(42.dp),
            )
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.70f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.82f),
                            ),
                        ),
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                // Top Bar: Song Info + Official MV + Exit Fullscreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = onSwitchToOfficialMv,
                        enabled = !videoState.isSearchingOfficialMv,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("music_video_fs_official_mv"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.player_video_official_mv))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onExitFullScreen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("music_video_exit_fullscreen_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = stringResource(R.string.player_video_exit_fullscreen),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Center Transport Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("music_video_fs_prev"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.player_previous),
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("music_video_fs_play_pause"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = if (playbackState.isPlaying) {
                                    stringResource(R.string.player_pause)
                                } else {
                                    stringResource(R.string.player_play)
                                },
                                tint = Color.White,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("music_video_fs_next"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next),
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                // Bottom Seekbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                ) {
                    Slider(
                        value = shownPosMs.toFloat(),
                        onValueChange = { v ->
                            isDragging = true
                            dragPos = v
                        },
                        onValueChangeFinished = {
                            isDragging = false
                            onSeekTo(dragPos.toLong())
                        },
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("music_video_fs_seekbar"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDuration(shownPosMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Text(
                            text = formatDuration(durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }
}
