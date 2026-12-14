package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.domain.model.Track
import com.example.player.AudioBeatState
import com.example.player.PlaybackUiState
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.util.DynamicAlbumColors
import com.example.ui.util.formatDuration
import com.example.util.ArtworkUrlNormalizer
import com.example.util.SmartArtworkTrimTransformation

private object SharedDefaultAlbumArtwork {
    @Volatile
    private var cachedPainter: androidx.compose.ui.graphics.painter.Painter? = null

    fun getOrCreate(context: android.content.Context): androidx.compose.ui.graphics.painter.Painter? {
        cachedPainter?.let { return it }
        return synchronized(this) {
            cachedPainter?.let { return@synchronized it }
            val decoded = runCatching {
                val res = context.applicationContext.resources
                val bounds = android.graphics.BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                android.graphics.BitmapFactory.decodeResource(
                    res,
                    R.drawable.img_default_album_1796538477878,
                    bounds,
                )
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > 256 || bounds.outHeight / sampleSize > 256) {
                    sampleSize *= 2
                }
                val opts = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(1)
                    inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                    inScaled = false
                }
                android.graphics.BitmapFactory.decodeResource(
                    res,
                    R.drawable.img_default_album_1796538477878,
                    opts,
                )
            }.getOrNull()
            decoded?.let { bmp ->
                androidx.compose.ui.graphics.painter.BitmapPainter(bmp.asImageBitmap()).also {
                    cachedPainter = it
                }
            }
        }
    }
}

@Composable
fun AlbumArtwork(
    url: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    maxDimension: Int = 512,
    showSubtleBorder: Boolean = true,
) {
    val context = LocalContext.current
    val safeMaxDim = maxDimension.coerceIn(128, 720)
    val normalizedUrl = androidx.compose.runtime.remember(url, safeMaxDim) {
        ArtworkUrlNormalizer.normalize(url, maxDimension = safeMaxDim)
    }
    val imageRequest = androidx.compose.runtime.remember(context, normalizedUrl, safeMaxDim) {
        ImageRequest.Builder(context)
            .data(normalizedUrl)
            .size(safeMaxDim)
            .transformations(SmartArtworkTrimTransformation)
            .crossfade(220)
            .build()
    }
    val defaultPainter = androidx.compose.runtime.remember(context) {
        SharedDefaultAlbumArtwork.getOrCreate(context)
    }
    val shape = RoundedCornerShape(cornerRadius)
    AsyncImage(
        model = imageRequest,
        contentDescription = contentDescription,
        placeholder = defaultPainter,
        error = defaultPainter,
        fallback = defaultPainter,
        contentScale = ContentScale.Crop,
        alignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF141824))
            .then(
                if (showSubtleBorder) {
                    Modifier.border(
                        width = 0.75.dp,
                        color = Color.White.copy(alpha = 0.12f),
                        shape = shape,
                    )
                } else {
                    Modifier
                },
            ),
    )
}

@Composable
fun TrackRowItem(
    track: Track,
    isPlaying: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val containerColor = when {
        isPlaying && glassEnabled -> Color.White.copy(alpha = 0.16f)
        isPlaying -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        glassEnabled -> Color.White.copy(alpha = 0.06f)
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = if (glassEnabled) 2.dp else 0.dp)
            .clip(RoundedCornerShape(if (glassEnabled) 16.dp else 14.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            AlbumArtwork(
                url = track.thumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(52.dp),
                cornerRadius = 10.dp,
                maxDimension = 256,
            )
            if (isPlaying) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.player_now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isDownloaded) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.player_downloaded),
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(14.dp),
                    )
                } else if (track.isLocal) {
                    Icon(
                        imageVector = Icons.Rounded.SdStorage,
                        contentDescription = stringResource(R.string.library_tab_local),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = buildString {
                        append(track.artist)
                        if (track.durationMs > 0L) {
                            append(" • ")
                            append(formatDuration(track.durationMs))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isFavorite) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = stringResource(R.string.library_tab_favorites),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(16.dp),
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("track_more_${track.id}"),
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.player_more_options),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun TrackSquareCard(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(148.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
            .testTag("track_card_${track.id}"),
    ) {
        Box(modifier = Modifier.size(140.dp)) {
            AlbumArtwork(
                url = track.thumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(140.dp),
                cornerRadius = 16.dp,
            )
            Surface(
                shape = CircleShape,
                color = if (isPlaying) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Black.copy(alpha = 0.62f)
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.player_play),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun JHMusicMiniPlayer(
    playbackState: PlaybackUiState,
    paletteColors: DynamicAlbumColors,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    beatState: AudioBeatState = AudioBeatState.SILENT,
) {
    val track = playbackState.currentTrack ?: return
    val glassEnabled = LocalGlassUiEnabled.current
    val miniBassScale by animateFloatAsState(
        targetValue = if (playbackState.isPlaying) 1f + beatState.bassLevel * 0.065f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "mini_bass_scale",
    )
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val miniShape = RoundedCornerShape(if (glassEnabled) 28.dp else 26.dp)

    Surface(
        shape = miniShape,
        tonalElevation = if (glassEnabled) 0.dp else 8.dp,
        shadowElevation = if (glassEnabled) 14.dp else 10.dp,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (glassEnabled) 14.dp else 12.dp, vertical = 6.dp)
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlass(
                        shape = miniShape,
                        strong = true,
                        accentTint = paletteColors.topGlow,
                    )
                } else {
                    Modifier
                        .clip(miniShape)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    paletteColors.topGlow.copy(alpha = 0.92f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                                ),
                            ),
                        )
                },
            )
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier
                        .size(46.dp)
                        .graphicsLayer {
                            scaleX = miniBassScale
                            scaleY = miniBassScale
                        },
                    cornerRadius = 14.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (playbackState.isPlaying) {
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
                        color = Color.White.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_play_pause"),
                ) {
                    if (playbackState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White,
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) R.string.player_pause else R.string.player_play,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_next"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.player_next),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp)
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsBottomSheet(
    track: Track,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onGoToArtist: () -> Unit,
    onStartRadio: () -> Unit,
    onShareTrack: () -> Unit,
    onPlayInLeftEarbud: (() -> Unit)? = null,
    onPlayInRightEarbud: (() -> Unit)? = null,
    onAddToGroupJam: (() -> Unit)? = null,
    onCreateStoryStatus: (() -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.size(56.dp),
                    cornerRadius = 12.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            SheetOptionRow(
                icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                label = if (isFavorite) "Remove from Favorites" else "Add to Favorites",
                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    onToggleFavorite()
                    onDismiss()
                },
            )
            SheetOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = stringResource(R.string.playlist_add_to),
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                },
            )
            SheetOptionRow(
                icon = Icons.Rounded.PlaylistPlay,
                label = stringResource(R.string.player_play_next),
                onClick = {
                    onPlayNext()
                    onDismiss()
                },
            )
            SheetOptionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = stringResource(R.string.player_add_queue),
                onClick = {
                    onAddToQueue()
                    onDismiss()
                },
            )
            SheetOptionRow(
                icon = Icons.Rounded.Person,
                label = "${stringResource(R.string.artist_go_to)} • ${track.artist}",
                onClick = {
                    onDismiss()
                    onGoToArtist()
                },
            )
            if (!track.isLocal) {
                SheetOptionRow(
                    icon = if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                    label = if (isDownloaded) "Remove Offline Download" else stringResource(R.string.player_download),
                    tint = if (isDownloaded) EmeraldSuccess else MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        onToggleDownload()
                        onDismiss()
                    },
                )
                SheetOptionRow(
                    icon = Icons.Rounded.Radio,
                    label = "Start Radio Mix",
                    onClick = {
                        onStartRadio()
                        onDismiss()
                    },
                )
            }
            if (onAddToGroupJam != null && !track.isLocal) {
                SheetOptionRow(
                    icon = Icons.Rounded.Groups,
                    label = stringResource(R.string.jam_add_song_title),
                    tint = Color(0xFFD8B4FE),
                    onClick = {
                        onAddToGroupJam()
                        onDismiss()
                    },
                )
            }
            if (onPlayInLeftEarbud != null) {
                SheetOptionRow(
                    icon = Icons.Rounded.Headphones,
                    label = stringResource(R.string.dual_earbud_send_left),
                    tint = Color(0xFF38BDF8),
                    onClick = {
                        onPlayInLeftEarbud()
                        onDismiss()
                    },
                )
            }
            if (onPlayInRightEarbud != null) {
                SheetOptionRow(
                    icon = Icons.Rounded.Headphones,
                    label = stringResource(R.string.dual_earbud_send_right),
                    tint = Color(0xFFFB7185),
                    onClick = {
                        onPlayInRightEarbud()
                        onDismiss()
                    },
                )
            }
            if (onCreateStoryStatus != null) {
                SheetOptionRow(
                    icon = Icons.Rounded.CameraAlt,
                    label = "Create IG Story / WA Status",
                    tint = Color(0xFFF472B6),
                    onClick = {
                        onDismiss()
                        onCreateStoryStatus()
                    },
                )
            }
            SheetOptionRow(
                icon = Icons.Rounded.Share,
                label = stringResource(R.string.player_share),
                onClick = {
                    onShareTrack()
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun SheetOptionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
        )
    }
}
