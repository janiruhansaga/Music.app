package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.Track
import com.example.player.DualEarbudUiState
import com.example.player.EarbudChannelSide
import com.example.player.EarbudDeckState
import com.example.ui.theme.EmeraldSuccess
import kotlin.math.roundToInt

private val LeftChannelAccent = Color(0xFF38BDF8)  // Electric Cyan for Left Earbud (L)
private val RightChannelAccent = Color(0xFFFB7185) // Coral Rose for Right Earbud (R)

private enum class DualPickerSource(val label: String) {
    SEARCH("Search"),
    HISTORY("History"),
    FAVORITES("Favorites"),
    LOCAL("Local"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualEarbudStudioSheet(
    state: DualEarbudUiState,
    historyTracks: List<Track>,
    favoriteTracks: List<Track>,
    localTracks: List<Track>,
    pickerSearchResults: List<Track>,
    isSearchingPicker: Boolean,
    onSearchPicker: (String) -> Unit,
    onRefreshGear: () -> Unit,
    onPickTrackForSide: (EarbudChannelSide, Track) -> Unit,
    onTogglePlayPause: (EarbudChannelSide) -> Unit,
    onTogglePlayPauseBoth: () -> Unit,
    onSeekTo: (EarbudChannelSide, Long) -> Unit,
    onVolumeChange: (EarbudChannelSide, Float) -> Unit,
    onToggleLoop: (EarbudChannelSide) -> Unit,
    onClearDeck: (EarbudChannelSide) -> Unit,
    onSwapSides: () -> Unit,
    onStopAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pickingForSide by remember { mutableStateOf<EarbudChannelSide?>(null) }

    LaunchedEffect(Unit) {
        onRefreshGear()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .testTag("dual_earbud_studio_sheet"),
        ) {
            // Top Studio Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.dual_earbud_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.dual_earbud_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dual_earbud_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Live Earbud / Neckband Hardware Connection Pill
                item(key = "gear_banner") {
                    val gear = state.audioGear
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (gear.isStereoHeadsetConnected) {
                            EmeraldSuccess.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (gear.isStereoHeadsetConnected) {
                                EmeraldSuccess.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (gear.isBluetooth) {
                                    Icons.Rounded.BluetoothAudio
                                } else {
                                    Icons.Rounded.Headphones
                                },
                                contentDescription = null,
                                tint = if (gear.isStereoHeadsetConnected) {
                                    EmeraldSuccess
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = if (gear.isStereoHeadsetConnected) {
                                    stringResource(
                                        R.string.dual_earbud_gear_connected_format,
                                        gear.deviceName ?: "Stereo Earbuds / Neckband",
                                    )
                                } else {
                                    stringResource(R.string.dual_earbud_gear_disconnected)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (gear.isStereoHeadsetConnected) {
                                    EmeraldSuccess
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Master Dual Controls: Play/Pause Both + Instant Swap L/R + Stop All
                item(key = "master_controls") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onTogglePlayPauseBoth,
                            enabled = state.hasAnyTrack,
                            modifier = Modifier
                                .weight(1.3f)
                                .minimumInteractiveComponentSize()
                                .testTag("dual_earbud_play_both_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isAnyPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isAnyPlaying) {
                                    stringResource(R.string.dual_earbud_pause_both)
                                } else {
                                    stringResource(R.string.dual_earbud_play_both)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        FilledTonalButton(
                            onClick = onSwapSides,
                            enabled = state.hasAnyTrack,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("dual_earbud_swap_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.dual_earbud_swap_lr),
                                maxLines = 1,
                            )
                        }

                        FilledTonalIconButton(
                            onClick = onStopAll,
                            enabled = state.hasAnyTrack,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dual_earbud_stop_all_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = stringResource(R.string.dual_earbud_stop_all),
                            )
                        }
                    }
                }

                // Responsive Dual Decks (Side-by-side on wide tablets, stacked on phones)
                item(key = "dual_decks") {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 600.dp
                        if (sideBySide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                EarbudDeckCard(
                                    deck = state.leftDeck,
                                    accentColor = LeftChannelAccent,
                                    channelBadge = "L",
                                    channelTitle = stringResource(R.string.dual_earbud_left_title),
                                    onPickSong = { pickingForSide = EarbudChannelSide.LEFT },
                                    onTogglePlayPause = { onTogglePlayPause(EarbudChannelSide.LEFT) },
                                    onSeekTo = { onSeekTo(EarbudChannelSide.LEFT, it) },
                                    onVolumeChange = { onVolumeChange(EarbudChannelSide.LEFT, it) },
                                    onToggleLoop = { onToggleLoop(EarbudChannelSide.LEFT) },
                                    onClear = { onClearDeck(EarbudChannelSide.LEFT) },
                                    modifier = Modifier.weight(1f),
                                )
                                EarbudDeckCard(
                                    deck = state.rightDeck,
                                    accentColor = RightChannelAccent,
                                    channelBadge = "R",
                                    channelTitle = stringResource(R.string.dual_earbud_right_title),
                                    onPickSong = { pickingForSide = EarbudChannelSide.RIGHT },
                                    onTogglePlayPause = { onTogglePlayPause(EarbudChannelSide.RIGHT) },
                                    onSeekTo = { onSeekTo(EarbudChannelSide.RIGHT, it) },
                                    onVolumeChange = { onVolumeChange(EarbudChannelSide.RIGHT, it) },
                                    onToggleLoop = { onToggleLoop(EarbudChannelSide.RIGHT) },
                                    onClear = { onClearDeck(EarbudChannelSide.RIGHT) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                EarbudDeckCard(
                                    deck = state.leftDeck,
                                    accentColor = LeftChannelAccent,
                                    channelBadge = "L",
                                    channelTitle = stringResource(R.string.dual_earbud_left_title),
                                    onPickSong = { pickingForSide = EarbudChannelSide.LEFT },
                                    onTogglePlayPause = { onTogglePlayPause(EarbudChannelSide.LEFT) },
                                    onSeekTo = { onSeekTo(EarbudChannelSide.LEFT, it) },
                                    onVolumeChange = { onVolumeChange(EarbudChannelSide.LEFT, it) },
                                    onToggleLoop = { onToggleLoop(EarbudChannelSide.LEFT) },
                                    onClear = { onClearDeck(EarbudChannelSide.LEFT) },
                                )
                                EarbudDeckCard(
                                    deck = state.rightDeck,
                                    accentColor = RightChannelAccent,
                                    channelBadge = "R",
                                    channelTitle = stringResource(R.string.dual_earbud_right_title),
                                    onPickSong = { pickingForSide = EarbudChannelSide.RIGHT },
                                    onTogglePlayPause = { onTogglePlayPause(EarbudChannelSide.RIGHT) },
                                    onSeekTo = { onSeekTo(EarbudChannelSide.RIGHT, it) },
                                    onVolumeChange = { onVolumeChange(EarbudChannelSide.RIGHT, it) },
                                    onToggleLoop = { onToggleLoop(EarbudChannelSide.RIGHT) },
                                    onClear = { onClearDeck(EarbudChannelSide.RIGHT) },
                                )
                            }
                        }
                    }
                }

                // Helpful Stereo Tip Card for Earbuds & Neckbands
                item(key = "stereo_tip") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.dual_earbud_stereo_tip),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    // Track Picker Bottom Sheet for Left or Right Earbud
    pickingForSide?.let { targetSide ->
        DualEarbudTrackPickerDialog(
            side = targetSide,
            historyTracks = historyTracks,
            favoriteTracks = favoriteTracks,
            localTracks = localTracks,
            searchResults = pickerSearchResults,
            isSearching = isSearchingPicker,
            onSearch = onSearchPicker,
            onSelectTrack = { track ->
                onPickTrackForSide(targetSide, track)
                pickingForSide = null
            },
            onDismiss = { pickingForSide = null },
        )
    }
}

@Composable
private fun EarbudDeckCard(
    deck: EarbudDeckState,
    accentColor: Color,
    channelBadge: String,
    channelTitle: String,
    onPickSong: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLoop: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sideTag = if (deck.side == EarbudChannelSide.LEFT) "left" else "right"
    val borderColor = if (deck.isPlaying) {
        accentColor.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (deck.isPlaying) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("dual_earbud_deck_$sideTag"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (deck.isPlaying) 0.16f else 0.08f),
                            Color.Transparent,
                        ),
                    ),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Deck Header Row (L / R Badge + Title + Actions)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentColor,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = channelBadge,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF06101B),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channelTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (deck.isPlaying) {
                            stringResource(R.string.dual_earbud_channel_active)
                        } else if (deck.isBuffering) {
                            stringResource(R.string.dual_earbud_channel_loading)
                        } else {
                            stringResource(R.string.dual_earbud_channel_isolated)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (deck.isPlaying) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (deck.track != null) {
                    IconButton(
                        onClick = onToggleLoop,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dual_earbud_loop_$sideTag"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RepeatOne,
                            contentDescription = stringResource(R.string.dual_earbud_loop_toggle),
                            tint = if (deck.isLooping) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dual_earbud_clear_$sideTag"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.dual_earbud_clear_deck),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val track = deck.track
            if (track == null) {
                // Empty Deck CTA
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onPickSong)
                        .testTag("dual_earbud_pick_empty_$sideTag"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.dual_earbud_pick_song_prompt, channelBadge),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else {
                // Loaded Track Info + Artwork + Play/Pause
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AlbumArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(62.dp),
                            cornerRadius = 14.dp,
                        )
                        if (deck.isBuffering) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    color = accentColor,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        } else if (deck.isPlaying) {
                            Surface(
                                shape = CircleShape,
                                color = accentColor,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .size(20.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = Color(0xFF06101B),
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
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
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onPickSong,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("dual_earbud_change_song_$sideTag"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.dual_earbud_change_song),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    FilledTonalIconButton(
                        onClick = onTogglePlayPause,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = accentColor,
                            contentColor = Color(0xFF06101B),
                        ),
                        modifier = Modifier
                            .size(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("dual_earbud_play_pause_$sideTag"),
                    ) {
                        Icon(
                            imageVector = if (deck.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (deck.isPlaying) {
                                stringResource(R.string.player_pause)
                            } else {
                                stringResource(R.string.player_play)
                            },
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                // Error Message (if any)
                AnimatedVisibility(visible = !deck.errorMessage.isNullOrBlank()) {
                    Text(
                        text = deck.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // Independent Seek Bar
                val safeDuration = deck.durationMs.coerceAtLeast(1L)
                var isDraggingSeek by remember(track.id) { mutableStateOf(false) }
                var dragSeekFraction by remember(track.id) { mutableFloatStateOf(0f) }
                val sliderValue = if (isDraggingSeek) {
                    dragSeekFraction
                } else {
                    (deck.positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = sliderValue,
                        onValueChange = { frac ->
                            isDraggingSeek = true
                            dragSeekFraction = frac
                        },
                        onValueChangeFinished = {
                            isDraggingSeek = false
                            onSeekTo((dragSeekFraction * safeDuration).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = accentColor,
                            activeTrackColor = accentColor,
                            inactiveTrackColor = accentColor.copy(alpha = 0.22f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dual_earbud_seek_$sideTag"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val shownPosMs = if (isDraggingSeek) {
                            (dragSeekFraction * safeDuration).toLong()
                        } else {
                            deck.positionMs
                        }
                        Text(
                            text = formatDurationMs(shownPosMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatDurationMs(deck.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Independent Volume Slider for Left or Right Earbud
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            onVolumeChange(if (deck.volume > 0.05f) 0f else 1f)
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("dual_earbud_mute_$sideTag"),
                    ) {
                        Icon(
                            imageVector = if (deck.volume <= 0.01f) {
                                Icons.Rounded.VolumeOff
                            } else {
                                Icons.Rounded.VolumeUp
                            },
                            contentDescription = stringResource(R.string.dual_earbud_volume_desc),
                            tint = accentColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Slider(
                        value = deck.volume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = accentColor,
                            activeTrackColor = accentColor,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dual_earbud_volume_$sideTag"),
                    )
                    Text(
                        text = "${(deck.volume * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DualEarbudTrackPickerDialog(
    side: EarbudChannelSide,
    historyTracks: List<Track>,
    favoriteTracks: List<Track>,
    localTracks: List<Track>,
    searchResults: List<Track>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onSelectTrack: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSource by remember {
        mutableStateOf(
            if (historyTracks.isNotEmpty()) DualPickerSource.HISTORY else DualPickerSource.SEARCH,
        )
    }
    var query by remember { mutableStateOf("") }

    val sideBadge = if (side == EarbudChannelSide.LEFT) "L" else "R"
    val accent = if (side == EarbudChannelSide.LEFT) LeftChannelAccent else RightChannelAccent

    val displayedTracks = when (selectedSource) {
        DualPickerSource.SEARCH -> searchResults
        DualPickerSource.HISTORY -> historyTracks
        DualPickerSource.FAVORITES -> favoriteTracks
        DualPickerSource.LOCAL -> localTracks
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .testTag("dual_earbud_track_picker"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = sideBadge,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF06101B),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (side == EarbudChannelSide.LEFT) {
                        stringResource(R.string.dual_earbud_picker_title_left)
                    } else {
                        stringResource(R.string.dual_earbud_picker_title_right)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                    )
                }
            }

            // Online Search Input
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.dual_earbud_search_placeholder)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotBlank()) {
                        IconButton(
                            onClick = {
                                selectedSource = DualPickerSource.SEARCH
                                onSearch(query)
                            },
                            modifier = Modifier.testTag("dual_earbud_search_submit"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.dual_earbud_search_action),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (query.isNotBlank()) {
                            selectedSource = DualPickerSource.SEARCH
                            onSearch(query)
                        }
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dual_earbud_search_input"),
            )

            // Source Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DualPickerSource.entries.forEach { src ->
                    FilterChip(
                        selected = selectedSource == src,
                        onClick = { selectedSource = src },
                        label = { Text(src.label) },
                        modifier = Modifier.testTag("dual_earbud_source_${src.name.lowercase()}"),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (selectedSource == DualPickerSource.SEARCH && isSearching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = accent)
                }
            } else if (displayedTracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (selectedSource) {
                            DualPickerSource.SEARCH -> stringResource(R.string.dual_earbud_empty_search)
                            DualPickerSource.HISTORY -> stringResource(R.string.dual_earbud_empty_history)
                            DualPickerSource.FAVORITES -> stringResource(R.string.dual_earbud_empty_favorites)
                            DualPickerSource.LOCAL -> stringResource(R.string.dual_earbud_empty_local)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(
                        items = displayedTracks,
                        key = { "${selectedSource.name}_${it.id}" },
                    ) { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectTrack(track) }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .testTag("dual_earbud_pick_item_${track.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AlbumArtwork(
                                url = track.thumbnailUrl,
                                contentDescription = track.title,
                                modifier = Modifier.size(48.dp),
                                cornerRadius = 10.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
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
                            Surface(
                                shape = CircleShape,
                                color = accent.copy(alpha = 0.20f),
                                modifier = Modifier.size(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = sideBadge,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
