package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.R
import com.example.commute.CommuteAlarmState
import com.example.commute.formatCommuteDistanceCompact
import com.example.data.lyrics.LrcParser
import com.example.domain.model.LyricLine
import com.example.domain.model.LyricsState
import com.example.domain.model.Track
import com.example.player.AudioBeatState
import com.example.player.PlaybackUiState
import com.example.player.SpatialAudioState
import com.example.ui.components.AlbumArtwork
import com.example.ui.components.BeatArtworkWithFadedVisualizer
import com.example.ui.components.LocalGlassUiEnabled
import com.example.ui.components.liquidGlass
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.util.DynamicAlbumColors
import com.example.ui.util.formatDuration

private enum class NowPlayingTab(val labelRes: Int) {
    PLAYER(R.string.player_now_playing),
    LYRICS(R.string.player_lyrics),
    QUEUE(R.string.player_queue),
}

@Composable
fun NowPlayingSheet(
    playbackState: PlaybackUiState,
    beatState: AudioBeatState,
    spatialAudioState: SpatialAudioState,
    lyricsState: LyricsState,
    commuteAlarmState: CommuteAlarmState,
    paletteColors: DynamicAlbumColors,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onImportLocalLrc: (Uri) -> Unit,
    onOpenManualLyricsSearch: () -> Unit,
    onOpenCustomLyricsEditor: () -> Unit,
    onOpenLyricsQuoteCard: () -> Unit = {},
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onToggleAudio8d: (Boolean) -> Unit,
    onOpenCommuteAlarm: () -> Unit,
    onShareTrack: (Track) -> Unit,
    onArtistClick: (Track) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onRefreshAutoplay: (Boolean) -> Unit = {},
    isGroupJamActive: Boolean = false,
    onOpenGroupJam: () -> Unit = {},
    onOpenStoryStudio: (Track) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    var activeTab by remember { mutableStateOf(NowPlayingTab.PLAYER) }

    BackHandler(onBack = onCollapse)

    val lrcPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportLocalLrc(uri)
    }

    val backdropBass = if (playbackState.isPlaying && beatState.bassLevel.isFinite()) {
        beatState.bassLevel.coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            paletteColors.topGlow,
                            paletteColors.midTone,
                            paletteColors.bottomCanvas,
                        ),
                    ),
                )
                val glowRadius = (size.width * (0.84f + backdropBass * 0.18f)).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            paletteColors.accent.copy(alpha = (0.22f + backdropBass * 0.24f).coerceIn(0f, 0.50f)),
                            paletteColors.secondaryAccent.copy(alpha = (0.10f + backdropBass * 0.14f).coerceIn(0f, 0.28f)),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.24f),
                        radius = glowRadius,
                    ),
                )
            }
            .testTag("now_playing_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
        ) {
            // Top bar with collapse button & view switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("player_collapse_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.player_collapse),
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }

                val glassEnabled = LocalGlassUiEnabled.current
                val tabPillShape = RoundedCornerShape(24.dp)
                Surface(
                    shape = tabPillShape,
                    color = if (glassEnabled) Color.Transparent else Color.Black.copy(alpha = 0.30f),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(if (glassEnabled) Modifier.liquidGlass(shape = tabPillShape, strong = true) else Modifier),
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        NowPlayingTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Surface(
                                onClick = { activeTab = tab },
                                shape = RoundedCornerShape(20.dp),
                                color = if (selected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                                modifier = Modifier.testTag("now_playing_tab_${tab.name.lowercase()}"),
                            ) {
                                Text(
                                    text = stringResource(tab.labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenGroupJam,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("player_group_jam_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = stringResource(R.string.jam_title),
                            tint = if (isGroupJamActive) Color(0xFFD8B4FE) else Color.White.copy(alpha = 0.88f),
                        )
                    }
                    IconButton(
                        onClick = { onAddToPlaylist(track) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("player_add_playlist_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = stringResource(R.string.playlist_add_to),
                            tint = Color.White,
                        )
                    }
                }
            }

            // Tab Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (activeTab) {
                    NowPlayingTab.PLAYER -> PlayerMainBody(
                        track = track,
                        playbackState = playbackState,
                        beatState = beatState,
                        spatialAudioState = spatialAudioState,
                        commuteAlarmState = commuteAlarmState,
                        paletteColors = paletteColors,
                        isFavorite = isFavorite,
                        isDownloaded = isDownloaded,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekTo = onSeekTo,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onToggleDownload = { onToggleDownload(track) },
                        onOpenSleepTimer = onOpenSleepTimer,
                        onOpenEqualizer = onOpenEqualizer,
                        onToggleSlowedReverb = onToggleSlowedReverb,
                        onToggleAudio8d = onToggleAudio8d,
                        onOpenCommuteAlarm = onOpenCommuteAlarm,
                        onShareTrack = { onShareTrack(track) },
                        onOpenStoryStudio = { onOpenStoryStudio(track) },
                        onArtistClick = { onArtistClick(track) },
                    )

                    NowPlayingTab.LYRICS -> SyncedLyricsBody(
                        lyricsState = lyricsState,
                        positionMs = playbackState.positionMs,
                        accentColor = paletteColors.accent,
                        onSeekToLine = onSeekTo,
                        onPickLocalLrc = {
                            lrcPickerLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                        },
                        onOpenManualSearch = onOpenManualLyricsSearch,
                        onOpenPasteEditor = onOpenCustomLyricsEditor,
                        onOpenQuoteCard = onOpenLyricsQuoteCard,
                    )

                    NowPlayingTab.QUEUE -> UpNextQueueBody(
                        queue = playbackState.queue,
                        currentIndex = playbackState.currentIndex,
                        autoplayEnabled = playbackState.autoplayEnabled,
                        isLoadingAutoplay = playbackState.isLoadingAutoplay,
                        autoplayStatusMessage = playbackState.autoplayStatusMessage,
                        accentColor = paletteColors.accent,
                        onToggleAutoplay = onToggleAutoplay,
                        onRefreshAutoplay = onRefreshAutoplay,
                        onPlayIndex = onPlayQueueIndex,
                        onMoveItem = onMoveQueueItem,
                        onRemoveItem = onRemoveQueueItem,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerMainBody(
    track: Track,
    playbackState: PlaybackUiState,
    beatState: AudioBeatState,
    spatialAudioState: SpatialAudioState,
    commuteAlarmState: CommuteAlarmState,
    paletteColors: DynamicAlbumColors,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onToggleAudio8d: (Boolean) -> Unit,
    onOpenCommuteAlarm: () -> Unit,
    onShareTrack: () -> Unit,
    onOpenStoryStudio: () -> Unit,
    onArtistClick: () -> Unit,
) {
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val durationMs = playbackState.durationMs.coerceAtLeast(1L)
    val displayedPositionMs = if (isDraggingSlider) {
        dragPositionMs.toLong()
    } else {
        playbackState.positionMs.coerceIn(0L, durationMs)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && maxHeight < 560.dp
        val isCompactHeight = maxHeight < 620.dp
        val horizontalPad = if (maxWidth < 360.dp) 18.dp else 26.dp

        if (isLandscape) {
            // Responsive 2-column landscape layout for phones in horizontal mode
            val artSize = (maxHeight * 0.56f).coerceIn(112.dp, 204.dp)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    modifier = Modifier.width(artSize + 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BeatArtworkWithFadedVisualizer(
                        artworkUrl = track.thumbnailUrl,
                        contentDescription = track.title,
                        artSize = artSize,
                        cornerRadius = 22.dp,
                        isPlaying = playbackState.isPlaying,
                        beatState = beatState,
                        paletteColors = paletteColors,
                        modifier = Modifier.width(artSize + 44.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    PlayerControlsStack(
                        track = track,
                        playbackState = playbackState,
                        spatialAudioState = spatialAudioState,
                        commuteAlarmState = commuteAlarmState,
                        paletteColors = paletteColors,
                        isFavorite = isFavorite,
                        isDownloaded = isDownloaded,
                        displayedPositionMs = displayedPositionMs,
                        durationMs = durationMs,
                        playButtonSize = 60.dp,
                        onDragChange = { value ->
                            isDraggingSlider = true
                            dragPositionMs = value
                        },
                        onDragFinished = {
                            isDraggingSlider = false
                            onSeekTo(dragPositionMs.toLong())
                        },
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onToggleFavorite = onToggleFavorite,
                        onToggleDownload = onToggleDownload,
                        onOpenSleepTimer = onOpenSleepTimer,
                        onOpenEqualizer = onOpenEqualizer,
                        onToggleSlowedReverb = onToggleSlowedReverb,
                        onToggleAudio8d = onToggleAudio8d,
                        onOpenCommuteAlarm = onOpenCommuteAlarm,
                        onShareTrack = onShareTrack,
                        onOpenStoryStudio = onOpenStoryStudio,
                        onArtistClick = onArtistClick,
                    )
                }
            }
        } else {
            // Responsive portrait layout scaling smoothly from 320dp mini phones to large flagships
            val artSize = minOf(maxWidth - (horizontalPad * 2) - 18.dp, maxHeight * 0.40f)
                .coerceIn(156.dp, 296.dp)
            val playButtonSize = if (isCompactHeight) 62.dp else 72.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = horizontalPad, vertical = if (isCompactHeight) 4.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                BeatArtworkWithFadedVisualizer(
                    artworkUrl = track.thumbnailUrl,
                    contentDescription = track.title,
                    artSize = artSize,
                    cornerRadius = 24.dp,
                    isPlaying = playbackState.isPlaying,
                    beatState = beatState,
                    paletteColors = paletteColors,
                    modifier = Modifier.padding(bottom = if (isCompactHeight) 4.dp else 8.dp),
                )

                PlayerControlsStack(
                    track = track,
                    playbackState = playbackState,
                    spatialAudioState = spatialAudioState,
                    commuteAlarmState = commuteAlarmState,
                    paletteColors = paletteColors,
                    isFavorite = isFavorite,
                    isDownloaded = isDownloaded,
                    displayedPositionMs = displayedPositionMs,
                    durationMs = durationMs,
                    playButtonSize = playButtonSize,
                    onDragChange = { value ->
                        isDraggingSlider = true
                        dragPositionMs = value
                    },
                    onDragFinished = {
                        isDraggingSlider = false
                        onSeekTo(dragPositionMs.toLong())
                    },
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onToggleFavorite = onToggleFavorite,
                    onToggleDownload = onToggleDownload,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenEqualizer = onOpenEqualizer,
                    onToggleSlowedReverb = onToggleSlowedReverb,
                    onToggleAudio8d = onToggleAudio8d,
                    onOpenCommuteAlarm = onOpenCommuteAlarm,
                    onShareTrack = onShareTrack,
                    onOpenStoryStudio = onOpenStoryStudio,
                    onArtistClick = onArtistClick,
                )
            }
        }
    }
}

@Composable
private fun PlayerControlsStack(
    track: Track,
    playbackState: PlaybackUiState,
    spatialAudioState: SpatialAudioState,
    commuteAlarmState: CommuteAlarmState,
    paletteColors: DynamicAlbumColors,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    displayedPositionMs: Long,
    durationMs: Long,
    playButtonSize: androidx.compose.ui.unit.Dp,
    onDragChange: (Float) -> Unit,
    onDragFinished: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onToggleAudio8d: (Boolean) -> Unit,
    onOpenCommuteAlarm: () -> Unit,
    onShareTrack: () -> Unit,
    onOpenStoryStudio: () -> Unit,
    onArtistClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onArtistClick)
                        .padding(vertical = 2.dp)
                        .testTag("player_artist_button"),
                )
            }

            if (!track.isLocal) {
                IconButton(
                    onClick = onToggleDownload,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("player_download_button"),
                ) {
                    Icon(
                        imageVector = if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                        contentDescription = stringResource(R.string.player_download),
                        tint = if (isDownloaded) EmeraldSuccess else Color.White.copy(alpha = 0.85f),
                    )
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_favorite_button"),
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(R.string.player_favorite),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                )
            }
        }

        if (playbackState.errorMessage != null) {
            Text(
                text = playbackState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        PlayerSeekBar(
            value = displayedPositionMs.toFloat(),
            valueRange = 0f..durationMs.toFloat(),
            paletteColors = paletteColors,
            onValueChange = onDragChange,
            onValueChangeFinished = onDragFinished,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_seek_slider"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(displayedPositionMs),
                fontFamily = MonoFontFamily,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.72f),
            )
            Text(
                text = formatDuration(playbackState.durationMs),
                fontFamily = MonoFontFamily,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.72f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleShuffle,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_shuffle_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.player_shuffle),
                    tint = if (playbackState.shuffleEnabled) paletteColors.accent else Color.White.copy(alpha = 0.65f),
                )
            }

            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_previous_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous),
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }

            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = Color.White,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .size(playButtonSize)
                    .testTag("player_play_pause_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (playbackState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 3.dp,
                            color = Color.Black,
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) R.string.player_pause else R.string.player_play,
                            ),
                            tint = Color.Black,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_next_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.player_next),
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }

            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_repeat_button"),
            ) {
                val (icon, tint) = when (playbackState.repeatMode) {
                    Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne to paletteColors.accent
                    Player.REPEAT_MODE_ALL -> Icons.Rounded.Repeat to paletteColors.accent
                    else -> Icons.Rounded.Repeat to Color.White.copy(alpha = 0.65f)
                }
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(R.string.player_repeat),
                    tint = tint,
                )
            }
        }

        // 1-Tap Audio Vibe Bar: Slowed + Reverb & 8D Spatial Audio
        val glassEnabled = LocalGlassUiEnabled.current
        val slowedActive = spatialAudioState.slowedReverbEnabled
        val audio8dActive = spatialAudioState.audio8dEnabled
        val slowedViolet = Color(0xFFA855F7)
        val spatialCyan = Color(0xFF06B6D4)
        val pillShape = RoundedCornerShape(22.dp)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { onToggleSlowedReverb(!slowedActive) },
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else if (slowedActive) {
                    slowedViolet.copy(alpha = 0.32f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = slowedActive,
                                accentTint = if (slowedActive) slowedViolet else null,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_slowed_reverb_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.audio_fx_slowed_reverb),
                        tint = if (slowedActive) Color(0xFFE9D5FF) else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (slowedActive) "Slowed+Reverb ON" else "Slowed + Reverb",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (slowedActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (slowedActive) Color.White else Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Surface(
                onClick = { onToggleAudio8d(!audio8dActive) },
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else if (audio8dActive) {
                    spatialCyan.copy(alpha = 0.32f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = audio8dActive,
                                accentTint = if (audio8dActive) spatialCyan else null,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_8d_audio_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SurroundSound,
                        contentDescription = stringResource(R.string.audio_fx_8d_spatial),
                        tint = if (audio8dActive) Color(0xFFA5F3FC) else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (audio8dActive) "8D Audio ON" else "8D Audio",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (audio8dActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (audio8dActive) Color.White else Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            val storyPink = Color(0xFFEC4899)
            Surface(
                onClick = onOpenStoryStudio,
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else {
                    storyPink.copy(alpha = 0.26f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = true,
                                accentTint = storyPink,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_story_studio_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "Create Instagram Story or WhatsApp Status",
                        tint = Color(0xFFFBCFE8),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Story",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }

        // Utility Row: Stop Alarm, Sleep Timer, Equalizer/Speed, Share
        val commuteActive = commuteAlarmState.isActive
        val timerActive = playbackState.sleepTimerRemainingMs != null || playbackState.sleepTimerEndOfTrack
        val speedModified = kotlin.math.abs(playbackState.playbackSpeed - 1.0f) > 0.01f
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onOpenCommuteAlarm,
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else if (commuteActive) {
                    EmeraldSuccess.copy(alpha = 0.28f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = commuteActive,
                                accentTint = if (commuteActive) EmeraldSuccess else null,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_commute_alarm_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DirectionsBus,
                        contentDescription = stringResource(R.string.commute_title),
                        tint = if (commuteActive) EmeraldSuccess else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (commuteActive) {
                            commuteAlarmState.currentDistanceMeters
                                ?.let { formatCommuteDistanceCompact(it) } ?: "GPS"
                        } else {
                            "Stop"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = if (commuteActive) MonoFontFamily else OutfitFontFamily,
                        color = if (commuteActive) EmeraldSuccess else Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Surface(
                onClick = onOpenSleepTimer,
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else if (timerActive) {
                    paletteColors.accent.copy(alpha = 0.28f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = timerActive,
                                accentTint = if (timerActive) paletteColors.accent else null,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_sleep_timer_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = stringResource(R.string.player_sleep_timer),
                        tint = if (timerActive) paletteColors.accent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = when {
                            playbackState.sleepTimerEndOfTrack -> "End"
                            playbackState.sleepTimerRemainingMs != null -> formatDuration(playbackState.sleepTimerRemainingMs)
                            else -> "Timer"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = if (timerActive) MonoFontFamily else OutfitFontFamily,
                        color = if (timerActive) Color.White else Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Surface(
                onClick = onOpenEqualizer,
                shape = pillShape,
                color = if (glassEnabled) {
                    Color.Transparent
                } else if (speedModified) {
                    paletteColors.accent.copy(alpha = 0.28f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = pillShape,
                                strong = speedModified,
                                accentTint = if (speedModified) paletteColors.accent else null,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag("player_equalizer_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = stringResource(R.string.player_equalizer),
                        tint = if (speedModified) paletteColors.accent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (speedModified) "${playbackState.playbackSpeed}x" else "EQ",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Surface(
                onClick = onShareTrack,
                shape = pillShape,
                color = if (glassEnabled) Color.Transparent else Color.White.copy(alpha = 0.10f),
                modifier = Modifier
                    .then(if (glassEnabled) Modifier.liquidGlass(shape = pillShape) else Modifier)
                    .testTag("player_share_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.player_share),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Share",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncedLyricsBody(
    lyricsState: LyricsState,
    positionMs: Long,
    accentColor: Color,
    onSeekToLine: (Long) -> Unit,
    onPickLocalLrc: () -> Unit,
    onOpenManualSearch: () -> Unit,
    onOpenPasteEditor: () -> Unit,
    onOpenQuoteCard: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("synced_lyrics_view"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val badgeText = when (lyricsState) {
                is LyricsState.Synced -> "${stringResource(R.string.lyrics_synced_badge)} • ${lyricsState.source}"
                is LyricsState.Plain -> "${stringResource(R.string.lyrics_plain_badge)} • ${lyricsState.source}"
                else -> "LRCLIB • YouTube CC • Community"
            }
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.74f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (lyricsState is LyricsState.Synced || lyricsState is LyricsState.Plain) {
                    IconButton(
                        onClick = onOpenQuoteCard,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_quote_card_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = stringResource(R.string.lyrics_quote_card_title),
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onOpenManualSearch,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("lyrics_manual_search_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.lyrics_manual_search_title),
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onOpenPasteEditor,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("lyrics_paste_edit_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = stringResource(R.string.lyrics_add_edit_title),
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(
                    onClick = onPickLocalLrc,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("load_local_lrc_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.lyrics_load_local),
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (lyricsState) {
                LyricsState.Idle,
                LyricsState.Loading,
                -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(color = accentColor)
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.lyrics_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f),
                        )
                    }
                }

                is LyricsState.Synced -> {
                    SyncedLyricsList(
                        lines = lyricsState.lines,
                        positionMs = positionMs,
                        onSeekToLine = onSeekToLine,
                    )
                }

                is LyricsState.Plain -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 16.dp),
                    ) {
                        Text(
                            text = lyricsState.text,
                            fontFamily = OutfitFontFamily,
                            fontSize = 20.sp,
                            lineHeight = 32.sp,
                            color = Color.White.copy(alpha = 0.90f),
                        )
                    }
                }

                is LyricsState.NotFound -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_not_found),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.90f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Try searching with a shorter title, or paste lyrics once to save & share with everyone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.68f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalButton(
                                onClick = onOpenManualSearch,
                                modifier = Modifier.testTag("lyrics_empty_search_button"),
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Search Lyrics")
                            }
                            FilledTonalButton(
                                onClick = onOpenPasteEditor,
                                modifier = Modifier.testTag("lyrics_empty_paste_button"),
                            ) {
                                Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Lyrics")
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onPickLocalLrc,
                            modifier = Modifier.testTag("lyrics_empty_lrc_button"),
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.90f),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.lyrics_load_local),
                                color = Color.White.copy(alpha = 0.90f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedLyricsList(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeekToLine: (Long) -> Unit,
) {
    val activeIndex = remember(lines, positionMs) {
        LrcParser.findActiveLineIndex(lines, positionMs)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            val scrollTarget = (activeIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(scrollTarget)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 48.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(lines, key = { idx, line -> "${idx}_${line.timestampMs}" }) { index, line ->
            val isActive = index == activeIndex
            val textColor by animateColorAsState(
                targetValue = if (isActive) Color.White else Color.White.copy(alpha = 0.40f),
                animationSpec = tween(260),
                label = "lyric_color",
            )
            val scale by animateFloatAsState(
                targetValue = if (isActive) 1.04f else 1.0f,
                animationSpec = tween(260),
                label = "lyric_scale",
            )

            Text(
                text = line.text,
                fontFamily = OutfitFontFamily,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (isActive) 24.sp else 20.sp,
                lineHeight = 32.sp,
                color = textColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .scale(scale)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSeekToLine(line.timestampMs) }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("lyric_line_$index"),
            )
        }
    }
}

@Composable
private fun UpNextQueueBody(
    queue: List<Track>,
    currentIndex: Int,
    autoplayEnabled: Boolean,
    isLoadingAutoplay: Boolean,
    autoplayStatusMessage: String?,
    accentColor: Color,
    onToggleAutoplay: (Boolean) -> Unit,
    onRefreshAutoplay: (Boolean) -> Unit,
    onPlayIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
) {
    val safeCurrentIndex = currentIndex.coerceIn(-1, queue.lastIndex)
    val upNextCount = if (safeCurrentIndex >= 0) {
        (queue.lastIndex - safeCurrentIndex).coerceAtLeast(0)
    } else {
        queue.size
    }

    // Automatically ensure Up Next songs are populated when the Queue tab is opened
    LaunchedEffect(autoplayEnabled, queue.size, safeCurrentIndex) {
        if (autoplayEnabled && queue.isNotEmpty() && upNextCount < 2 && !isLoadingAutoplay && autoplayStatusMessage == null) {
            onRefreshAutoplay(false)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("queue_list"),
    ) {
        // Smart Autoplay (Endless Radio) Toggle Header
        item(key = "autoplay_header") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.30f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (autoplayEnabled) accentColor else Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.autoplay_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                            )
                            if (isLoadingAutoplay) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = accentColor,
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.autoplay_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = autoplayEnabled,
                        onCheckedChange = onToggleAutoplay,
                        modifier = Modifier.testTag("queue_autoplay_switch"),
                    )
                }
            }
        }

        if (queue.isEmpty()) {
            item(key = "queue_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.queue_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        } else {
            val playedAndCurrentEnd = if (safeCurrentIndex >= 0) safeCurrentIndex + 1 else 0
            val playedAndCurrent = queue.subList(0, playedAndCurrentEnd)
            val upNextTracks = queue.subList(playedAndCurrentEnd, queue.size)

            if (safeCurrentIndex >= 0) {
                item(key = "now_playing_section_header") {
                    Text(
                        text = stringResource(R.string.queue_now_playing_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.64f),
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }

            itemsIndexed(playedAndCurrent, key = { idx, track -> "cur_${idx}_${track.id}" }) { index, item ->
                QueueTrackRow(
                    item = item,
                    index = index,
                    totalCount = queue.size,
                    isCurrent = index == safeCurrentIndex,
                    accentColor = accentColor,
                    onPlayIndex = onPlayIndex,
                    onMoveItem = onMoveItem,
                    onRemoveItem = onRemoveItem,
                )
            }

            item(key = "up_next_section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, start = 4.dp, end = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (upNextCount > 0) {
                            stringResource(R.string.queue_up_next_count_format, upNextCount)
                        } else {
                            stringResource(R.string.queue_up_next_label)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor.copy(alpha = 0.95f),
                        letterSpacing = 1.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onRefreshAutoplay(true) },
                        enabled = !isLoadingAutoplay,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("queue_refresh_autoplay_button"),
                    ) {
                        if (isLoadingAutoplay) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = accentColor,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.queue_refresh_up_next_desc),
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (upNextTracks.isEmpty()) {
                item(key = "up_next_status_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.26f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isLoadingAutoplay) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.5.dp,
                                    color = accentColor,
                                )
                                Text(
                                    text = stringResource(R.string.queue_finding_similar),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.85f),
                                    textAlign = TextAlign.Center,
                                )
                            } else {
                                Text(
                                    text = autoplayStatusMessage ?: stringResource(R.string.queue_no_up_next_yet),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.78f),
                                    textAlign = TextAlign.Center,
                                )
                                FilledTonalButton(
                                    onClick = { onRefreshAutoplay(true) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_load_up_next_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.queue_load_similar_action))
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    upNextTracks,
                    key = { offset, track -> "next_${playedAndCurrentEnd + offset}_${track.id}" },
                ) { offset, item ->
                    val realIndex = playedAndCurrentEnd + offset
                    QueueTrackRow(
                        item = item,
                        index = realIndex,
                        totalCount = queue.size,
                        isCurrent = false,
                        accentColor = accentColor,
                        onPlayIndex = onPlayIndex,
                        onMoveItem = onMoveItem,
                        onRemoveItem = onRemoveItem,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    item: Track,
    index: Int,
    totalCount: Int,
    isCurrent: Boolean,
    accentColor: Color,
    onPlayIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) {
                    accentColor.copy(alpha = 0.24f)
                } else {
                    Color.Black.copy(alpha = 0.24f)
                },
            )
            .clickable { onPlayIndex(index) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumArtwork(
            url = item.thumbnailUrl,
            contentDescription = item.title,
            modifier = Modifier.size(46.dp),
            cornerRadius = 10.dp,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) accentColor else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.artist,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(
            onClick = { onMoveItem(index, index - 1) },
            enabled = index > 0,
            modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = stringResource(R.string.queue_move_up),
                tint = if (index > 0) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = { onMoveItem(index, index + 1) },
            enabled = index < totalCount - 1,
            modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowDownward,
                contentDescription = stringResource(R.string.queue_move_down),
                tint = if (index < totalCount - 1) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = { onRemoveItem(index) },
            modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.queue_remove),
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Sleek music seekbar replacing the tall Material 3 Expressive vertical bar thumb with a
 * small glowing circular orb and a slim, gapless artwork-gradient pill track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSeekBar(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    paletteColors: DynamicAlbumColors,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isDragged by interactionSource.collectIsDraggedAsState()

    val thumbDiameter by animateDpAsState(
        targetValue = if (isDragged) 16.dp else 12.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "seek_thumb_size",
    )
    val trackHeight by animateDpAsState(
        targetValue = if (isDragged) 6.dp else 4.5.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "seek_track_height",
    )

    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        interactionSource = interactionSource,
        thumb = {
            Box(
                modifier = Modifier.size(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(thumbDiameter)
                        .shadow(
                            elevation = if (isDragged) 8.dp else 5.dp,
                            shape = CircleShape,
                            ambientColor = paletteColors.accent,
                            spotColor = paletteColors.highlight,
                        )
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        },
        track = { sliderState ->
            val span = (sliderState.valueRange.endInclusive - sliderState.valueRange.start)
                .coerceAtLeast(1f)
            val fraction = ((sliderState.value - sliderState.valueRange.start) / span)
                .coerceIn(0f, 1f)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
            ) {
                val trackH = trackHeight.toPx()
                val topY = (size.height - trackH) / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)

                // Inactive slim pill track
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, trackH),
                    cornerRadius = corner,
                )

                // Active played gradient pill track (seamless right up to the small circular orb)
                val activeW = (size.width * fraction).coerceAtLeast(0f)
                if (activeW > 0.5f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                paletteColors.secondaryAccent,
                                paletteColors.accent,
                                paletteColors.highlight,
                            ),
                            startX = 0f,
                            endX = activeW.coerceAtLeast(1f),
                        ),
                        topLeft = Offset(0f, topY),
                        size = Size(activeW, trackH),
                        cornerRadius = corner,
                    )
                }
            }
        },
        modifier = modifier.height(34.dp),
    )
}

