package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.AutoVibePlaylist
import com.example.domain.model.Track
import com.example.domain.model.VibeTrackItem

@Composable
fun VibeMixCarouselCard(
    vibeMix: AutoVibePlaylist,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val startColor = Color(vibeMix.category.accentStartArgb)
    val endColor = Color(vibeMix.category.accentEndArgb)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    startColor.copy(alpha = 0.65f),
                    endColor.copy(alpha = 0.35f),
                ),
            ),
        ),
        shadowElevation = 6.dp,
        modifier = modifier
            .width(172.dp)
            .height(216.dp)
            .testTag("vibe_mix_card_${vibeMix.id}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 2x2 Album Art Collage Backdrop
            VibeArtCollage(
                coverUrls = vibeMix.coverArtUrls,
                startColor = startColor,
                endColor = endColor,
                modifier = Modifier.fillMaxSize(),
            )

            // Rich Atmospheric Gradient Scrim for Crisp Legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                startColor.copy(alpha = 0.38f),
                                Color(0xFF090D18).copy(alpha = 0.45f),
                                Color(0xFF070A12).copy(alpha = 0.92f),
                            ),
                        ),
                    ),
            )

            // Top Auto-Vibe Badge
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.56f),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = vibeMix.category.shortBadge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            letterSpacing = 0.7.sp,
                        ),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }

            // Floating Quick Play Button
            Surface(
                onClick = onQuickPlay,
                shape = CircleShape,
                color = startColor,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(36.dp)
                    .testTag("vibe_mix_quick_play_${vibeMix.id}"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.vibe_mix_play),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Bottom Title + Previously Heard Summary
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = vibeMix.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${vibeMix.tracks.size} songs • ${vibeMix.previouslyHeardCount} heard before",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VibeArtCollage(
    coverUrls: List<String>,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier,
) {
    when {
        coverUrls.size >= 4 -> {
            Column(modifier = modifier) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AlbumArtwork(
                        url = coverUrls[0],
                        contentDescription = "",
                        cornerRadius = 0.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    AlbumArtwork(
                        url = coverUrls[1],
                        contentDescription = "",
                        cornerRadius = 0.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AlbumArtwork(
                        url = coverUrls[2],
                        contentDescription = "",
                        cornerRadius = 0.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    AlbumArtwork(
                        url = coverUrls[3],
                        contentDescription = "",
                        cornerRadius = 0.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
        coverUrls.isNotEmpty() -> {
            AlbumArtwork(
                url = coverUrls.first(),
                contentDescription = "",
                cornerRadius = 0.dp,
                modifier = modifier,
            )
        }
        else -> {
            Box(
                modifier = modifier.background(
                    Brush.linearGradient(listOf(startColor, endColor)),
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VibeMixDetailSheet(
    vibeMix: AutoVibePlaylist,
    currentPlayingId: String?,
    isEnriching: Boolean,
    onDismiss: () -> Unit,
    onPlayAll: (Boolean) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onBlendFreshTracks: () -> Unit,
    onSaveAsPlaylist: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val startColor = Color(vibeMix.category.accentStartArgb)
    val endColor = Color(vibeMix.category.accentEndArgb)
    val allTracks = vibeMix.domainTracks

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("vibe_mix_detail_sheet"),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            // Gradient Hero Banner with 2x2 Collage
            item(key = "vibe_sheet_header") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    startColor.copy(alpha = 0.42f),
                                    endColor.copy(alpha = 0.30f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            ),
                        )
                        .padding(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                shadowElevation = 10.dp,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                modifier = Modifier.size(92.dp),
                            ) {
                                VibeArtCollage(
                                    coverUrls = vibeMix.coverArtUrls,
                                    startColor = startColor,
                                    endColor = endColor,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = startColor.copy(alpha = 0.85f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = vibeMix.category.shortBadge,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                        )
                                    }
                                }
                                Text(
                                    text = vibeMix.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = vibeMix.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Primary Action Row: Play Mix & Shuffle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onPlayAll(false) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = startColor,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vibe_mix_play_all_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.vibe_mix_play),
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            FilledTonalButton(
                                onClick = { onPlayAll(true) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vibe_mix_shuffle_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.vibe_mix_shuffle),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        // Secondary Actions: Blend More Matching Songs & Save as Permanent Playlist
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onBlendFreshTracks,
                                enabled = !isEnriching,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("vibe_mix_blend_fresh_button"),
                            ) {
                                if (isEnriching) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.vibe_mix_blend_fresh),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            OutlinedButton(
                                onClick = onSaveAsPlaylist,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("vibe_mix_save_playlist_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.vibe_mix_save),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Track Rows with "Heard Before" vs "Fresh Match" badges
            itemsIndexed(
                items = vibeMix.tracks,
                key = { idx, item -> "vibe_track_${vibeMix.id}_${idx}_${item.track.id}" },
            ) { _, item ->
                VibeTrackRow(
                    item = item,
                    isPlaying = item.track.id == currentPlayingId,
                    accentColor = startColor,
                    onClick = { onTrackClick(item.track, allTracks) },
                    onMoreClick = { onTrackMoreClick(item.track) },
                )
            }
        }
    }
}

@Composable
private fun VibeTrackRow(
    item: VibeTrackItem,
    isPlaying: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (isPlaying) {
            accentColor.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vibe_track_row_${item.track.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArtwork(
                url = item.track.thumbnailUrl,
                contentDescription = item.track.title,
                cornerRadius = 10.dp,
                modifier = Modifier
                    .size(50.dp)
                    .aspectRatio(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                    color = if (isPlaying) accentColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (item.isPreviouslyHeard) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = if (item.isPreviouslyHeard) Icons.Rounded.History else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (item.isPreviouslyHeard) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.size(10.dp),
                            )
                            Text(
                                text = if (item.isPreviouslyHeard) {
                                    if (item.playCount > 1) {
                                        "${stringResource(R.string.vibe_mix_heard_before)} • ${item.playCount}x"
                                    } else {
                                        stringResource(R.string.vibe_mix_heard_before)
                                    }
                                } else {
                                    stringResource(R.string.vibe_mix_fresh_match)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = if (item.isPreviouslyHeard) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
