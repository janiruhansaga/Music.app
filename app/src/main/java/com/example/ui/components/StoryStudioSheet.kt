package com.example.ui.components

import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.domain.model.Track
import com.example.story.CardOnlyBackdrop
import com.example.story.StoryAiLanguage
import com.example.story.StoryBackdropTheme
import com.example.story.StoryCanvasRenderer
import com.example.story.StoryCardStyle
import com.example.story.StoryExportMode
import com.example.story.StoryLyricAnimation
import com.example.story.StoryPhotoEffect
import com.example.story.StoryShareTarget
import com.example.story.StoryStudioTab
import com.example.story.StoryStudioUiState
import com.example.story.StoryTimedLine
import com.example.ui.util.formatDuration
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class StoryGestureLayer {
    STICKER,
    LYRICS,
    PHOTO,
}

@Composable
fun StoryStudioOverlay(
    state: StoryStudioUiState,
    currentTrackId: String? = null,
    isAudioPlaying: Boolean = false,
    audioPositionMs: Long = 0L,
    onClose: () -> Unit,
    onClipStartChange: (Long) -> Unit,
    onNudgeClipStart: (Long) -> Unit,
    onClipDurationChange: (Int) -> Unit,
    onCustomBackgroundPicked: (String?) -> Unit,
    onDragOrScalePhoto: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    onSetPhotoScale: (Float) -> Unit,
    onResetPhotoTransform: () -> Unit,
    onPhotoEffectSelected: (StoryPhotoEffect) -> Unit,
    onPhotoEffectIntensityChange: (Float) -> Unit,
    onExportModeSelected: (StoryExportMode) -> Unit,
    onCardOnlyBackdropSelected: (CardOnlyBackdrop) -> Unit,
    onSaveCardPngAndAudio: () -> Unit,
    onBackdropThemeSelected: (StoryBackdropTheme) -> Unit,
    onCardStyleSelected: (StoryCardStyle) -> Unit,
    onDragOrScaleSticker: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    onSetStickerScale: (Float) -> Unit,
    onDragOrScaleLyrics: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    onResetPlacement: () -> Unit,
    onToggleShowLyrics: (Boolean) -> Unit,
    onLyricAnimationSelected: (StoryLyricAnimation) -> Unit,
    onAiLanguageSelected: (StoryAiLanguage) -> Unit,
    onGenerateAiLyrics: () -> Unit,
    onRestoreSongLyrics: () -> Unit,
    onSaveManualLyrics: (String) -> Unit,
    onNudgeLyricSync: (Long) -> Unit = {},
    onResetLyricSync: () -> Unit = {},
    onToggleAudioPreview: () -> Unit,
    onIsrcQueryChange: (String) -> Unit,
    onSearchIsrc: () -> Unit,
    onIsrcCopied: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onCancelExport: () -> Unit,
    onExportAndShare: (StoryShareTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isOpen) return

    val track = state.track
    var activeTab by remember(track?.id, state.initialTab) {
        mutableStateOf(if (track == null) StoryStudioTab.ISRC else state.initialTab)
    }
    var showEditLyricsDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            onCustomBackgroundPicked(uri.toString())
        }
    }

    // Audio-locked live preview clock: stays 1:1 synced with real playback position when
    // playing/previewing (with 30fps monotonic interpolation), and smoothly loops when paused.
    val latestAudioPosMs by rememberUpdatedState(audioPositionMs)
    val latestIsAudioPlaying by rememberUpdatedState(isAudioPlaying)
    val latestCurrentTrackId by rememberUpdatedState(currentTrackId)
    val latestClipStartMs by rememberUpdatedState(state.clipStartMs)
    val latestClipDurationMs by rememberUpdatedState(state.clipDurationMs)
    val latestIsPreviewPlaying by rememberUpdatedState(state.isPreviewPlayingAudio)

    var previewElapsedMs by remember(track?.id, state.clipStartMs, state.clipDurationSec) {
        mutableLongStateOf(0L)
    }
    var anchorAudioPosMs by remember(track?.id) { mutableLongStateOf(audioPositionMs) }
    var anchorRealtimeMs by remember(track?.id) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(audioPositionMs, isAudioPlaying, currentTrackId, track?.id) {
        if (currentTrackId == track?.id) {
            anchorAudioPosMs = audioPositionMs
            anchorRealtimeMs = SystemClock.elapsedRealtime()
        }
    }

    LaunchedEffect(track?.id, state.clipDurationMs, state.isExporting, activeTab) {
        if (track == null || state.isExporting || activeTab == StoryStudioTab.ISRC) return@LaunchedEffect
        val stepMs = 33L
        while (true) {
            delay(stepMs)
            val clipDur = latestClipDurationMs.coerceAtLeast(1000L)
            val clipStart = latestClipStartMs
            val sameTrackPlaying = latestIsAudioPlaying && latestCurrentTrackId == track.id
            if (sameTrackPlaying) {
                val now = SystemClock.elapsedRealtime()
                val interpolatedSongPos = anchorAudioPosMs + (now - anchorRealtimeMs).coerceIn(0L, 600L)
                val inClipWindow = interpolatedSongPos in (clipStart - 400L)..(clipStart + clipDur + 400L)
                if (latestIsPreviewPlaying || inClipWindow) {
                    previewElapsedMs = (interpolatedSongPos - clipStart).coerceIn(0L, clipDur)
                } else {
                    previewElapsedMs = (previewElapsedMs + stepMs) % clipDur
                }
            } else if (latestIsPreviewPlaying) {
                // Waiting for Media3 seek/buffer right after tapping Hear — stay anchored instead of drifting
                previewElapsedMs = (latestAudioPosMs - clipStart).coerceIn(0L, clipDur)
            } else {
                previewElapsedMs = (previewElapsedMs + stepMs) % clipDur
            }
        }
    }

    val accentColor = Color(state.backdropTheme.accentArgb)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0D0F18), Color(0xFF08090F)),
                ),
            )
            .testTag("story_studio_overlay"),
    ) {
        val isExpandedWidth = maxWidth >= 600.dp
        val isCompactNarrow = maxWidth < 360.dp
        val availableHeight = maxHeight

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = if (isExpandedWidth) 960.dp else 600.dp)
                .align(Alignment.TopCenter),
        ) {
            // Compact Responsive Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("story_studio_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Story Studio",
                        tint = Color.White,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (track == null) "IG ISRC Finder" else "Story & Status Studio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            track == null -> "Search songs & copy isrc: code for Instagram"
                            activeTab == StoryStudioTab.ISRC -> "Copy isrc: code → paste in IG Music sticker"
                            state.exportMode == StoryExportMode.CARD_AUDIO_ONLY -> "Song Card only (no outer background) + song audio"
                            !state.customBackgroundUri.isNullOrBlank() -> "Pinch/drag photo or sticker • Apply IG effects"
                            else -> "Drag & pinch sticker anywhere on story"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (track != null) {
                    Surface(
                        onClick = onToggleAudioPreview,
                        shape = RoundedCornerShape(20.dp),
                        color = if (state.isPreviewPlayingAudio) accentColor else Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.testTag("story_preview_audio_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = if (state.isPreviewPlayingAudio) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Preview clip audio",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (state.isPreviewPlayingAudio) "Stop" else "Hear",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            // Main Responsive Body
            if (track == null) {
                // Standalone Full-Screen IG ISRC Finder Mode (reachable from Home Quick-Tools!)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    StoryIsrcFinderPanel(
                        state = state,
                        accentColor = accentColor,
                        onQueryChange = onIsrcQueryChange,
                        onSearch = onSearchIsrc,
                        onIsrcCopied = onIsrcCopied,
                        onShowMessage = onShowMessage,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            } else if (isExpandedWidth) {
                // Tablet / Foldable Landscape: Canonical Side-by-Side 2-Pane Layout
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // Left Pane: Interactive 9:16 Stage OR Compact Card+Audio Only Preview
                    Box(
                        modifier = Modifier
                            .weight(0.44f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.exportMode == StoryExportMode.CARD_AUDIO_ONLY) {
                            CardOnlyLivePreview(
                                track = track,
                                state = state,
                                elapsedMs = previewElapsedMs,
                                accentColor = accentColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                                    .testTag("story_card_only_preview"),
                            )
                        } else {
                            LiveStoryPreviewCanvas(
                                track = track,
                                state = state,
                                elapsedMs = previewElapsedMs,
                                onDragOrScaleSticker = onDragOrScaleSticker,
                                onDragOrScaleLyrics = onDragOrScaleLyrics,
                                onDragOrScalePhoto = onDragOrScalePhoto,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(9f / 16f)
                                    .clip(RoundedCornerShape(22.dp))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(22.dp))
                                    .testTag("story_live_preview"),
                            )
                        }
                    }

                    // Right Pane: Tabs + Scrollable Controls
                    Column(
                        modifier = Modifier
                            .weight(0.56f)
                            .fillMaxHeight(),
                    ) {
                        StoryStudioTabBar(
                            activeTab = activeTab,
                            accentColor = accentColor,
                            isCompactNarrow = false,
                            onSelectTab = { activeTab = it },
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            StoryStudioTabContent(
                                activeTab = activeTab,
                                state = state,
                                accentColor = accentColor,
                                onExportModeSelected = onExportModeSelected,
                                onCardOnlyBackdropSelected = onCardOnlyBackdropSelected,
                                onSaveCardPngAndAudio = onSaveCardPngAndAudio,
                                onSetPhotoScale = onSetPhotoScale,
                                onResetPhotoTransform = onResetPhotoTransform,
                                onPhotoEffectSelected = onPhotoEffectSelected,
                                onPhotoEffectIntensityChange = onPhotoEffectIntensityChange,
                                onPickPhoto = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onClearPhoto = { onCustomBackgroundPicked(null) },
                                onCardStyleSelected = onCardStyleSelected,
                                onSetStickerScale = onSetStickerScale,
                                onResetPlacement = onResetPlacement,
                                onBackdropThemeSelected = onBackdropThemeSelected,
                                onToggleShowLyrics = onToggleShowLyrics,
                                onLyricAnimationSelected = onLyricAnimationSelected,
                                onAiLanguageSelected = onAiLanguageSelected,
                                onGenerateAiLyrics = onGenerateAiLyrics,
                                onRestoreSongLyrics = onRestoreSongLyrics,
                                onOpenEditDialog = { showEditLyricsDialog = true },
                                onNudgeLyricSync = onNudgeLyricSync,
                                onResetLyricSync = onResetLyricSync,
                                onClipDurationChange = onClipDurationChange,
                                onClipStartChange = onClipStartChange,
                                onNudgeClipStart = onNudgeClipStart,
                                onToggleAudioPreview = onToggleAudioPreview,
                                onIsrcQueryChange = onIsrcQueryChange,
                                onSearchIsrc = onSearchIsrc,
                                onIsrcCopied = onIsrcCopied,
                                onShowMessage = onShowMessage,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }
            } else {
                // Portrait Mobile Responsive Layout (zero overlap, zero clipping, keyboard-friendly!)
                val showStage = activeTab != StoryStudioTab.ISRC
                val stageHeight = (availableHeight * 0.34f).coerceIn(190.dp, 300.dp)

                // Tab bar ALWAYS pinned cleanly at top for instant 1-tap switching!
                StoryStudioTabBar(
                    activeTab = activeTab,
                    accentColor = accentColor,
                    isCompactNarrow = isCompactNarrow,
                    onSelectTab = { activeTab = it },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )

                if (showStage) {
                    if (state.exportMode == StoryExportMode.CARD_AUDIO_ONLY) {
                        val cardStageHeight = if (state.cardStyle == StoryCardStyle.IG_ALBUM_CARD) {
                            (availableHeight * 0.25f).coerceIn(160.dp, 212.dp)
                        } else {
                            (availableHeight * 0.14f).coerceIn(96.dp, 120.dp)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(cardStageHeight)
                                .padding(horizontal = 18.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CardOnlyLivePreview(
                                track = track,
                                state = state,
                                elapsedMs = previewElapsedMs,
                                accentColor = accentColor,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .testTag("story_card_only_preview"),
                            )
                        }
                    } else {
                        // FIXED Interactive 9:16 Preview Stage (outside verticalScroll so drag & pinch NEVER conflict!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(stageHeight)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Spacer(modifier = Modifier.width(if (isCompactNarrow) 0.dp else 44.dp))

                            LiveStoryPreviewCanvas(
                                track = track,
                                state = state,
                                elapsedMs = previewElapsedMs,
                                onDragOrScaleSticker = onDragOrScaleSticker,
                                onDragOrScaleLyrics = onDragOrScaleLyrics,
                                onDragOrScalePhoto = onDragOrScalePhoto,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(9f / 16f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                                    .testTag("story_live_preview"),
                            )

                            Spacer(modifier = Modifier.width(10.dp))

                            // Clean non-overlapping quick action buttons beside the 9:16 stage
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Surface(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("story_stage_pick_photo_button"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Image,
                                            contentDescription = "Pick background photo",
                                            tint = Color.White,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }

                                Surface(
                                    onClick = onResetPlacement,
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("story_stage_reset_position_button"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.RestartAlt,
                                            contentDescription = "Reset sticker position and size",
                                            tint = Color.White.copy(alpha = 0.90f),
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Scrollable Controls Area
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    StoryStudioTabContent(
                        activeTab = activeTab,
                        state = state,
                        accentColor = accentColor,
                        onExportModeSelected = onExportModeSelected,
                        onCardOnlyBackdropSelected = onCardOnlyBackdropSelected,
                        onSaveCardPngAndAudio = onSaveCardPngAndAudio,
                        onSetPhotoScale = onSetPhotoScale,
                        onResetPhotoTransform = onResetPhotoTransform,
                        onPhotoEffectSelected = onPhotoEffectSelected,
                        onPhotoEffectIntensityChange = onPhotoEffectIntensityChange,
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onClearPhoto = { onCustomBackgroundPicked(null) },
                        onCardStyleSelected = onCardStyleSelected,
                        onSetStickerScale = onSetStickerScale,
                        onResetPlacement = onResetPlacement,
                        onBackdropThemeSelected = onBackdropThemeSelected,
                        onToggleShowLyrics = onToggleShowLyrics,
                        onLyricAnimationSelected = onLyricAnimationSelected,
                        onAiLanguageSelected = onAiLanguageSelected,
                        onGenerateAiLyrics = onGenerateAiLyrics,
                        onRestoreSongLyrics = onRestoreSongLyrics,
                        onOpenEditDialog = { showEditLyricsDialog = true },
                        onNudgeLyricSync = onNudgeLyricSync,
                        onResetLyricSync = onResetLyricSync,
                        onClipDurationChange = onClipDurationChange,
                        onClipStartChange = onClipStartChange,
                        onNudgeClipStart = onNudgeClipStart,
                        onToggleAudioPreview = onToggleAudioPreview,
                        onIsrcQueryChange = onIsrcQueryChange,
                        onSearchIsrc = onSearchIsrc,
                        onIsrcCopied = onIsrcCopied,
                        onShowMessage = onShowMessage,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }

            // Sticky Bottom Export & Share Dock (shown whenever a track is loaded)
            if (track != null) {
                StoryExportDock(
                    state = state,
                    accentColor = accentColor,
                    isCompactNarrow = isCompactNarrow,
                    onCancelExport = onCancelExport,
                    onExportAndShare = onExportAndShare,
                )
            }
        }
    }

    if (showEditLyricsDialog) {
        var editableText by remember(state.lyricLines) {
            mutableStateOf(state.lyricLines.joinToString("\n") { it.text })
        }
        AlertDialog(
            onDismissRequest = { showEditLyricsDialog = false },
            containerColor = Color(0xFF151926),
            title = {
                Text(
                    text = "Edit Story Lyrics",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter one lyric line per row. Lines animate automatically across your ${state.clipDurationSec}s story.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                    OutlinedTextField(
                        value = editableText,
                        onValueChange = { editableText = it },
                        minLines = 5,
                        maxLines = 9,
                        placeholder = { Text("Paste or type your favorite lyric lines…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("story_manual_lyrics_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveManualLyrics(editableText)
                        showEditLyricsDialog = false
                    },
                    modifier = Modifier.testTag("story_save_manual_lyrics_button"),
                ) {
                    Text("Apply Lyrics")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditLyricsDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StoryStudioTabBar(
    activeTab: StoryStudioTab,
    accentColor: Color,
    isCompactNarrow: Boolean,
    onSelectTab: (StoryStudioTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        StoryStudioTab.entries.forEach { tab ->
            val selected = activeTab == tab
            val icon = when (tab) {
                StoryStudioTab.ISRC -> Icons.Rounded.Tag
                StoryStudioTab.STYLE -> Icons.Rounded.Palette
                StoryStudioTab.LYRICS -> Icons.Rounded.Lyrics
                StoryStudioTab.CLIP -> Icons.Rounded.ContentCut
            }
            Surface(
                onClick = { onSelectTab(tab) },
                shape = RoundedCornerShape(11.dp),
                color = if (selected) accentColor.copy(alpha = 0.30f) else Color.Transparent,
                border = if (selected) BorderStroke(1.dp, accentColor.copy(alpha = 0.70f)) else null,
                modifier = Modifier
                    .weight(1f)
                    .testTag("story_tab_${tab.name.lowercase()}"),
            ) {
                Row(
                    modifier = Modifier.padding(
                        vertical = 8.dp,
                        horizontal = if (isCompactNarrow) 3.dp else 6.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tab.shortLabel,
                        tint = if (selected) Color.White else Color.White.copy(alpha = 0.62f),
                        modifier = Modifier.size(if (isCompactNarrow) 14.dp else 15.dp),
                    )
                    Spacer(modifier = Modifier.width(if (isCompactNarrow) 3.dp else 4.dp))
                    Text(
                        text = tab.shortLabel,
                        fontSize = if (isCompactNarrow) 11.sp else 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryStudioTabContent(
    activeTab: StoryStudioTab,
    state: StoryStudioUiState,
    accentColor: Color,
    onExportModeSelected: (StoryExportMode) -> Unit,
    onCardOnlyBackdropSelected: (CardOnlyBackdrop) -> Unit,
    onSaveCardPngAndAudio: () -> Unit,
    onSetPhotoScale: (Float) -> Unit,
    onResetPhotoTransform: () -> Unit,
    onPhotoEffectSelected: (StoryPhotoEffect) -> Unit,
    onPhotoEffectIntensityChange: (Float) -> Unit,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onCardStyleSelected: (StoryCardStyle) -> Unit,
    onSetStickerScale: (Float) -> Unit,
    onResetPlacement: () -> Unit,
    onBackdropThemeSelected: (StoryBackdropTheme) -> Unit,
    onToggleShowLyrics: (Boolean) -> Unit,
    onLyricAnimationSelected: (StoryLyricAnimation) -> Unit,
    onAiLanguageSelected: (StoryAiLanguage) -> Unit,
    onGenerateAiLyrics: () -> Unit,
    onRestoreSongLyrics: () -> Unit,
    onOpenEditDialog: () -> Unit,
    onNudgeLyricSync: (Long) -> Unit,
    onResetLyricSync: () -> Unit,
    onClipDurationChange: (Int) -> Unit,
    onClipStartChange: (Long) -> Unit,
    onNudgeClipStart: (Long) -> Unit,
    onToggleAudioPreview: () -> Unit,
    onIsrcQueryChange: (String) -> Unit,
    onSearchIsrc: () -> Unit,
    onIsrcCopied: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    when (activeTab) {
        StoryStudioTab.ISRC -> StoryIsrcFinderPanel(
            state = state,
            accentColor = accentColor,
            onQueryChange = onIsrcQueryChange,
            onSearch = onSearchIsrc,
            onIsrcCopied = onIsrcCopied,
            onShowMessage = onShowMessage,
        )

        StoryStudioTab.STYLE -> StyleAndPhotoControls(
            state = state,
            accentColor = accentColor,
            onExportModeSelected = onExportModeSelected,
            onCardOnlyBackdropSelected = onCardOnlyBackdropSelected,
            onSaveCardPngAndAudio = onSaveCardPngAndAudio,
            onSetPhotoScale = onSetPhotoScale,
            onResetPhotoTransform = onResetPhotoTransform,
            onPhotoEffectSelected = onPhotoEffectSelected,
            onPhotoEffectIntensityChange = onPhotoEffectIntensityChange,
            onPickPhoto = onPickPhoto,
            onClearPhoto = onClearPhoto,
            onCardStyleSelected = onCardStyleSelected,
            onSetStickerScale = onSetStickerScale,
            onResetPlacement = onResetPlacement,
            onBackdropThemeSelected = onBackdropThemeSelected,
        )

        StoryStudioTab.LYRICS -> LyricsStudioControls(
            state = state,
            accentColor = accentColor,
            onToggleShowLyrics = onToggleShowLyrics,
            onLyricAnimationSelected = onLyricAnimationSelected,
            onAiLanguageSelected = onAiLanguageSelected,
            onGenerateAiLyrics = onGenerateAiLyrics,
            onRestoreSongLyrics = onRestoreSongLyrics,
            onOpenEditDialog = onOpenEditDialog,
            onNudgeLyricSync = onNudgeLyricSync,
            onResetLyricSync = onResetLyricSync,
            onToggleAudioPreview = onToggleAudioPreview,
        )

        StoryStudioTab.CLIP -> ClipTrimmerControls(
            state = state,
            accentColor = accentColor,
            onClipDurationChange = onClipDurationChange,
            onClipStartChange = onClipStartChange,
            onNudgeClipStart = onNudgeClipStart,
            onToggleAudioPreview = onToggleAudioPreview,
        )
    }
}

@Composable
private fun StoryExportDock(
    state: StoryStudioUiState,
    accentColor: Color,
    isCompactNarrow: Boolean,
    onCancelExport: () -> Unit,
    onExportAndShare: (StoryShareTarget) -> Unit,
) {
    Surface(
        color = Color(0xFF121521),
        tonalElevation = 8.dp,
        shadowElevation = 14.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.isExporting) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.exportStageLabel.ifBlank { "Rendering MP4 Story…" },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = onCancelExport,
                        modifier = Modifier.testTag("story_cancel_export_button"),
                    ) {
                        Text("Cancel", color = Color(0xFFFB7185))
                    }
                }
                LinearProgressIndicator(
                    progress = { state.exportProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(50)),
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.14f),
                )
            } else {
                if (!state.exportErrorMessage.isNullOrBlank()) {
                    Text(
                        text = state.exportErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFB7185),
                        maxLines = 2,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Instagram Story Song Clip CTA
                    Surface(
                        onClick = { onExportAndShare(StoryShareTarget.INSTAGRAM_STORY) },
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color(0xFFF58529), Color(0xFFDD2A7B), Color(0xFF8134AF)),
                                ),
                            )
                            .testTag("story_share_instagram_button"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = "Share song to Instagram Story",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when {
                                    state.exportMode == StoryExportMode.CARD_AUDIO_ONLY && isCompactNarrow -> "IG Card"
                                    state.exportMode == StoryExportMode.CARD_AUDIO_ONLY -> "IG Card"
                                    isCompactNarrow -> "IG Clip"
                                    else -> "IG Story"
                                },
                                fontSize = if (isCompactNarrow) 12.sp else 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // WhatsApp Status CTA
                    Surface(
                        onClick = { onExportAndShare(StoryShareTarget.WHATSAPP_STATUS) },
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF1FAF54),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("story_share_whatsapp_button"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = "Share to WhatsApp Status",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when {
                                    state.exportMode == StoryExportMode.CARD_AUDIO_ONLY && isCompactNarrow -> "WA"
                                    state.exportMode == StoryExportMode.CARD_AUDIO_ONLY -> "WA Card"
                                    isCompactNarrow -> "WA"
                                    else -> "WA Status"
                                },
                                fontSize = if (isCompactNarrow) 12.sp else 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // Save to Gallery
                    Surface(
                        onClick = { onExportAndShare(StoryShareTarget.SAVE_GALLERY) },
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("story_save_gallery_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Save Story video to Gallery",
                                tint = Color.White,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }

                    // Generic Share
                    Surface(
                        onClick = { onExportAndShare(StoryShareTarget.MORE_SHARE) },
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("story_share_more_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share Story video to other apps",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleAndPhotoControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onExportModeSelected: (StoryExportMode) -> Unit,
    @Suppress("UNUSED_PARAMETER") onCardOnlyBackdropSelected: (CardOnlyBackdrop) -> Unit,
    onSaveCardPngAndAudio: () -> Unit,
    onSetPhotoScale: (Float) -> Unit,
    onResetPhotoTransform: () -> Unit,
    onPhotoEffectSelected: (StoryPhotoEffect) -> Unit,
    onPhotoEffectIntensityChange: (Float) -> Unit,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onCardStyleSelected: (StoryCardStyle) -> Unit,
    onSetStickerScale: (Float) -> Unit,
    onResetPlacement: () -> Unit,
    onBackdropThemeSelected: (StoryBackdropTheme) -> Unit,
) {
    val isCardOnly = state.exportMode == StoryExportMode.CARD_AUDIO_ONLY
    val hasCustomPhoto = !state.customBackgroundUri.isNullOrBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // Export Mode Switcher: Full 9:16 Story vs Song Card + Audio Only
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StoryExportMode.entries.forEach { mode ->
                val selected = state.exportMode == mode
                Surface(
                    onClick = { onExportModeSelected(mode) },
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) accentColor else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("story_export_mode_${mode.name.lowercase()}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (isCardOnly) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.36f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Pure Song Card + Audio (Zero Background)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "Exports ONLY the Song Card edge-to-edge with no extra outer background + your trimmed song audio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
            }

            // 1-Tap Transparent Card PNG + Trimmed M4A Audio saver
            Button(
                onClick = onSaveCardPngAndAudio,
                enabled = !state.isExporting,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("story_save_card_png_audio_button"),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Save Transparent Card PNG + Audio (.m4a)",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onPickPhoto,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("story_pick_photo_button"),
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hasCustomPhoto) "Change Photo" else "Add Story Photo",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                if (hasCustomPhoto) {
                    OutlinedButton(
                        onClick = onClearPhoto,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("story_clear_photo_button"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset background", modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset", maxLines = 1)
                    }
                }
            }

            if (hasCustomPhoto) {
                // Photo Resize & Reposition Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Photo Size (${(state.transform.photoScale * 100).roundToInt()}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                            TextButton(
                                onClick = onResetPhotoTransform,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.testTag("story_reset_photo_transform_button"),
                            ) {
                                Text("Reset Photo", fontSize = 12.sp, color = accentColor)
                            }
                        }

                        Slider(
                            value = state.transform.photoScale,
                            onValueChange = onSetPhotoScale,
                            valueRange = 0.55f..2.60f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = accentColor,
                                inactiveTrackColor = Color.White.copy(alpha = 0.20f),
                            ),
                            modifier = Modifier.testTag("story_photo_scale_slider"),
                        )

                        // Quick 1-tap photo size presets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "Fit" to 0.75f,
                                "Fill" to 1.00f,
                                "Zoom" to 1.35f,
                                "Close" to 1.75f,
                            ).forEach { (label, presetScale) ->
                                val isClose = kotlin.math.abs(state.transform.photoScale - presetScale) < 0.06f
                                Surface(
                                    onClick = { onSetPhotoScale(presetScale) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isClose) accentColor.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.08f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isClose) accentColor else Color.White.copy(alpha = 0.14f),
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .testTag("story_photo_preset_${label.lowercase()}"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            fontWeight = if (isClose) FontWeight.Bold else FontWeight.Medium,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Tip: Pinch or drag your photo directly on the preview to resize & frame it.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.62f),
                        )
                    }
                }

                // Instagram Story Photo Effects Carousel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Instagram Photo Effects",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.90f),
                        )
                    }
                    if (state.photoEffect != StoryPhotoEffect.ORIGINAL) {
                        Text(
                            text = state.photoEffect.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(StoryPhotoEffect.entries) { effect ->
                        val selected = state.photoEffect == effect
                        val chipColorFilter = remember(effect) {
                            if (effect == StoryPhotoEffect.ORIGINAL) {
                                null
                            } else {
                                ColorFilter.colorMatrix(
                                    ColorMatrix(StoryCanvasRenderer.buildPhotoEffectColorMatrix(effect, 0.90f)),
                                )
                            }
                        }
                        Surface(
                            onClick = { onPhotoEffectSelected(effect) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) accentColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
                            ),
                            modifier = Modifier.testTag("story_photo_effect_${effect.name.lowercase()}"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(68.dp)
                                    .padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(effect.previewAccentArgb).copy(alpha = 0.25f)),
                                ) {
                                    AsyncImage(
                                        model = state.customBackgroundUri,
                                        contentDescription = effect.displayName,
                                        contentScale = ContentScale.Crop,
                                        colorFilter = chipColorFilter,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (effect == StoryPhotoEffect.DREAM_BLUR && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                    Modifier.blur(4.dp)
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                    )
                                }
                                Text(
                                    text = effect.displayName,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (state.photoEffect != StoryPhotoEffect.ORIGINAL) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.05f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${state.photoEffect.displayName} Intensity",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                                Text(
                                    text = "${(state.photoEffectIntensity * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor,
                                )
                            }
                            Slider(
                                value = state.photoEffectIntensity,
                                onValueChange = onPhotoEffectIntensityChange,
                                valueRange = 0.10f..1.00f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = accentColor,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.20f),
                                ),
                                modifier = Modifier.testTag("story_photo_effect_intensity_slider"),
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = "Instagram Music Card Style",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.88f),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StoryCardStyle.entries) { style ->
                val selected = state.cardStyle == style
                FilterChip(
                    selected = selected,
                    onClick = { onCardStyleSelected(style) },
                    label = { Text(style.displayName, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accentColor.copy(alpha = 0.30f),
                        selectedLabelColor = Color.White,
                        labelColor = Color.White.copy(alpha = 0.72f),
                    ),
                    modifier = Modifier.testTag("story_card_style_${style.name.lowercase()}"),
                )
            }
        }

        if (!isCardOnly) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.06f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenWith,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Sticker Size (${(state.transform.stickerScale * 100).roundToInt()}%)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                        TextButton(
                            onClick = onResetPlacement,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("story_reset_transform_button"),
                        ) {
                            Text("Reset", fontSize = 12.sp, color = accentColor)
                        }
                    }
                    Slider(
                        value = state.transform.stickerScale,
                        onValueChange = onSetStickerScale,
                        valueRange = 0.55f..1.65f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = accentColor,
                            inactiveTrackColor = Color.White.copy(alpha = 0.20f),
                        ),
                        modifier = Modifier.testTag("story_sticker_scale_slider"),
                    )
                }
            }
        }

        Text(
            text = if (isCardOnly || state.customBackgroundUri != null) "Sticker Meter Accent" else "Backdrop Mood & Accent",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.88f),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StoryBackdropTheme.entries) { theme ->
                val selected = state.backdropTheme == theme
                Surface(
                    onClick = { onBackdropThemeSelected(theme) },
                    shape = RoundedCornerShape(14.dp),
                    color = Color(theme.startArgb),
                    border = BorderStroke(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                    ),
                    modifier = Modifier.testTag("story_theme_${theme.name.lowercase()}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(theme.accentArgb)),
                        )
                        Text(
                            text = theme.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsStudioControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onToggleShowLyrics: (Boolean) -> Unit,
    onLyricAnimationSelected: (StoryLyricAnimation) -> Unit,
    onAiLanguageSelected: (StoryAiLanguage) -> Unit,
    onGenerateAiLyrics: () -> Unit,
    onRestoreSongLyrics: () -> Unit,
    onOpenEditDialog: () -> Unit,
    onNudgeLyricSync: (Long) -> Unit,
    onResetLyricSync: () -> Unit,
    onToggleAudioPreview: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = 0.06f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Animated Lyrics Overlay",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = when {
                            state.isLoadingLyrics -> "Checking synced lyrics…"
                            state.lyricsSourceLabel.isNotBlank() -> "${state.lyricsSourceLabel} (${state.lyricLines.size} lines)"
                            else -> "Optional — drag lyrics separately on preview"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
                Switch(
                    checked = state.showLyrics,
                    onCheckedChange = onToggleShowLyrics,
                    modifier = Modifier.testTag("story_toggle_lyrics_switch"),
                )
            }
        }

        // Lyric Sync Fine-Tune Card: lets user align lyrics to the exact millisecond with the song!
        if (state.lyricLines.isNotEmpty()) {
            val offsetSec = state.lyricSyncOffsetMs / 1000.0
            val offsetLabel = when {
                state.lyricSyncOffsetMs == 0L -> "0.0s"
                state.lyricSyncOffsetMs > 0L -> "+${String.format(java.util.Locale.US, "%.1f", offsetSec)}s"
                else -> "${String.format(java.util.Locale.US, "%.1f", offsetSec)}s"
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = "Sync lyrics with audio",
                                tint = accentColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Sync Lyrics Timing",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        Surface(
                            onClick = onToggleAudioPreview,
                            shape = RoundedCornerShape(12.dp),
                            color = if (state.isPreviewPlayingAudio) accentColor else accentColor.copy(alpha = 0.22f),
                            modifier = Modifier.testTag("story_lyrics_sync_hear_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (state.isPreviewPlayingAudio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = "Test audio and lyrics sync",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (state.isPreviewPlayingAudio) "Stop Sync Test" else "Test Sync",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = { onNudgeLyricSync(-500L) },
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.10f),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("story_sync_earlier_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("-0.5s Earlier", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                        }
                        Surface(
                            onClick = onResetLyricSync,
                            shape = RoundedCornerShape(10.dp),
                            color = if (state.lyricSyncOffsetMs != 0L) accentColor.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(1.dp, if (state.lyricSyncOffsetMs != 0L) accentColor else Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("story_sync_reset_button"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            ) {
                                Text(offsetLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        Surface(
                            onClick = { onNudgeLyricSync(500L) },
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.10f),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("story_sync_later_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+0.5s Later", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                        }
                    }

                    Text(
                        text = "Tap Test Sync to hear your clip live — adjust -0.5s / +0.5s if the video intro differs.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF18152C),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Auto Lyrics",
                            tint = Color(0xFFE879F9),
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "Auto Lyrics (AI)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (state.rawSyncedLyricsAvailable) {
                            TextButton(
                                onClick = onRestoreSongLyrics,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Synced", fontSize = 12.sp, color = Color(0xFF38BDF8))
                            }
                        }
                        TextButton(
                            onClick = onOpenEditDialog,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("story_edit_lyrics_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit lyrics",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Edit", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(StoryAiLanguage.entries) { lang ->
                        val selected = state.aiLanguage == lang
                        FilterChip(
                            selected = selected,
                            onClick = { onAiLanguageSelected(lang) },
                            label = { Text(lang.label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accentColor.copy(alpha = 0.32f),
                                selectedLabelColor = Color.White,
                                labelColor = Color.White.copy(alpha = 0.72f),
                            ),
                            modifier = Modifier.testTag("story_ai_lang_${lang.name.lowercase()}"),
                        )
                    }
                }

                Button(
                    onClick = onGenerateAiLyrics,
                    enabled = !state.isGeneratingAiLyrics,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("story_generate_ai_lyrics_button"),
                ) {
                    if (state.isGeneratingAiLyrics) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Generating Timed Lyrics…", fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = if (state.lyricLines.isEmpty()) {
                                "Auto-Generate Timed Lyrics"
                            } else {
                                "Regenerate AI Lyrics (${state.aiLanguage.label})"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                AnimatedVisibility(visible = !state.aiErrorMessage.isNullOrBlank()) {
                    Text(
                        text = state.aiErrorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFB7185),
                    )
                }
            }
        }

        Text(
            text = "Lyric Animation Style",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.88f),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StoryLyricAnimation.entries) { anim ->
                val selected = state.lyricAnimation == anim
                Surface(
                    onClick = { onLyricAnimationSelected(anim) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) accentColor.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selected) accentColor else Color.White.copy(alpha = 0.14f),
                    ),
                    modifier = Modifier.testTag("story_anim_${anim.name.lowercase()}"),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Text(
                            text = anim.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = anim.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipTrimmerControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onClipDurationChange: (Int) -> Unit,
    onClipStartChange: (Long) -> Unit,
    onNudgeClipStart: (Long) -> Unit,
    onToggleAudioPreview: () -> Unit,
) {
    val startMs = state.clipStartMs
    val endMs = (startMs + state.clipDurationMs).coerceAtMost(state.effectiveDurationMs)
    val maxStart = state.maxClipStartMs
    val canTrim = maxStart > 0L

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.06f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Story Clip Length",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = if (state.isResolvingDuration) {
                            "Detecting exact song length…"
                        } else {
                            "Total song: ${formatDuration(state.effectiveDurationMs)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30).forEach { sec ->
                        val selected = state.clipDurationSec == sec
                        FilterChip(
                            selected = selected,
                            onClick = { onClipDurationChange(sec) },
                            label = { Text("${sec}s", fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accentColor.copy(alpha = 0.35f),
                                selectedLabelColor = Color.White,
                                labelColor = Color.White.copy(alpha = 0.72f),
                            ),
                            modifier = Modifier.testTag("story_duration_${sec}s"),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Selected Segment",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Text(
                    text = "${formatDuration(startMs)} – ${formatDuration(endMs)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                )
            }

            if (canTrim) {
                Slider(
                    value = startMs.toFloat().coerceIn(0f, maxStart.toFloat()),
                    onValueChange = { onClipStartChange(it.toLong()) },
                    valueRange = 0f..maxStart.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = Color.White.copy(alpha = 0.20f),
                    ),
                    modifier = Modifier.testTag("story_clip_start_slider"),
                )

                // Quick -5s / +5s precision steppers for easy one-handed trimming
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onNudgeClipStart(-5_000L) },
                        enabled = startMs > 0L,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("story_trim_back_5s"),
                    ) {
                        Text("-5 sec", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onNudgeClipStart(5_000L) },
                        enabled = startMs < maxStart,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("story_trim_fwd_5s"),
                    ) {
                        Text("+5 sec", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Text(
                    text = "Full track selected (shorter than ${state.clipDurationSec}s).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.70f),
                )
            }

            OutlinedButton(
                onClick = onToggleAudioPreview,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("story_trim_preview_button"),
            ) {
                Icon(
                    imageVector = if (state.isPreviewPlayingAudio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (state.isPreviewPlayingAudio) "Stop Audio Preview" else "Preview This ${state.clipDurationSec}s Clip",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Interactive 9:16 Live Story Preview matching [com.example.story.StoryCanvasRenderer] 1:1.
 */
@Composable
private fun LiveStoryPreviewCanvas(
    track: Track,
    state: StoryStudioUiState,
    elapsedMs: Long,
    onDragOrScaleSticker: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    onDragOrScaleLyrics: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    onDragOrScalePhoto: (dxFrac: Float, dyFrac: Float, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = state.backdropTheme
    val accent = Color(theme.accentArgb)
    val hasCustomPhoto = !state.customBackgroundUri.isNullOrBlank()
    val hasLyrics = state.showLyrics && state.lyricLines.isNotEmpty()

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var stickerSize by remember { mutableStateOf(IntSize.Zero) }
    var lyricsSize by remember { mutableStateOf(IntSize.Zero) }
    var activeGestureLayer by remember { mutableStateOf<StoryGestureLayer?>(null) }

    val latestTransform by rememberUpdatedState(state.transform)
    val latestHasLyrics by rememberUpdatedState(hasLyrics)
    val latestHasPhoto by rememberUpdatedState(hasCustomPhoto)
    val latestOnSticker by rememberUpdatedState(onDragOrScaleSticker)
    val latestOnLyrics by rememberUpdatedState(onDragOrScaleLyrics)
    val latestOnPhoto by rememberUpdatedState(onDragOrScalePhoto)

    val livePhotoColorFilter = remember(state.photoEffect, state.photoEffectIntensity) {
        if (state.photoEffect == StoryPhotoEffect.ORIGINAL || state.photoEffectIntensity <= 0.01f) {
            null
        } else {
            ColorFilter.colorMatrix(
                ColorMatrix(StoryCanvasRenderer.buildPhotoEffectColorMatrix(state.photoEffect, state.photoEffectIntensity)),
            )
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(theme.startArgb), Color(theme.midArgb), Color(theme.endArgb)),
                ),
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)

                    val t = latestTransform
                    val stickerCenter = Offset(t.stickerX * w, t.stickerY * h)
                    val lyricsCenter = Offset(t.lyricsX * w, t.lyricsY * h)
                    val distToSticker = hypot(
                        firstDown.position.x - stickerCenter.x,
                        firstDown.position.y - stickerCenter.y,
                    )
                    val distToLyrics = hypot(
                        firstDown.position.x - lyricsCenter.x,
                        firstDown.position.y - lyricsCenter.y,
                    )
                    val stickerHitRadius = h * 0.14f * t.stickerScale.coerceIn(0.8f, 1.5f)
                    val lyricsHitRadius = h * 0.14f * t.lyricsScale.coerceIn(0.8f, 1.5f)

                    val targetLayer = when {
                        latestHasLyrics && distToLyrics < distToSticker && distToLyrics < lyricsHitRadius ->
                            StoryGestureLayer.LYRICS
                        distToSticker < stickerHitRadius ->
                            StoryGestureLayer.STICKER
                        latestHasPhoto ->
                            StoryGestureLayer.PHOTO
                        latestHasLyrics && distToLyrics < distToSticker ->
                            StoryGestureLayer.LYRICS
                        else ->
                            StoryGestureLayer.STICKER
                    }
                    activeGestureLayer = targetLayer

                    var pastTouchSlop = false
                    var accumulatedPan = Offset.Zero
                    var accumulatedZoom = 1f
                    val touchSlop = viewConfiguration.touchSlop

                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)

                            if (!pastTouchSlop) {
                                accumulatedZoom *= zoomChange
                                accumulatedPan += panChange
                                val centroidSize = if (centroid != Offset.Unspecified) 1f else 0f
                                val zoomMotion = kotlin.math.abs(1f - accumulatedZoom) * (w * 0.25f) * centroidSize
                                val panMotion = accumulatedPan.getDistance()
                                if (zoomMotion > touchSlop * 0.5f || panMotion > touchSlop * 0.4f || event.changes.size > 1) {
                                    pastTouchSlop = true
                                }
                            }

                            if (pastTouchSlop && (panChange != Offset.Zero || zoomChange != 1f)) {
                                val dxFrac = panChange.x / w
                                val dyFrac = panChange.y / h
                                when (targetLayer) {
                                    StoryGestureLayer.STICKER -> latestOnSticker(dxFrac, dyFrac, zoomChange)
                                    StoryGestureLayer.LYRICS -> latestOnLyrics(dxFrac, dyFrac, zoomChange)
                                    StoryGestureLayer.PHOTO -> latestOnPhoto(dxFrac, dyFrac, zoomChange)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    } while (!canceled && event.changes.any { it.pressed })

                    activeGestureLayer = null
                }
            },
    ) {
        if (hasCustomPhoto) {
            val blurModifier = if (
                state.photoEffect == StoryPhotoEffect.DREAM_BLUR &&
                state.photoEffectIntensity > 0.05f &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                Modifier.blur((state.photoEffectIntensity * 12f).dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = state.customBackgroundUri,
                contentDescription = "Your story photo",
                contentScale = ContentScale.Crop,
                colorFilter = livePhotoColorFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = state.transform.photoScale
                        scaleY = state.transform.photoScale
                        translationX = state.transform.photoOffsetX * canvasSize.width
                        translationY = state.transform.photoOffsetY * canvasSize.height
                    }
                    .then(blurModifier),
            )
            LivePhotoEffectOverlay(
                effect = state.photoEffect,
                intensity = state.photoEffectIntensity,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.18f),
                            0.18f to Color.Transparent,
                            0.80f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.24f),
                        ),
                    ),
            )
        } else {
            if (theme == StoryBackdropTheme.ALBUM_GLOW && !track.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.42f,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0x88060810), Color(0x4A080A12), Color(0xAE05060C)),
                        ),
                    ),
            )
        }

        if (activeGestureLayer == StoryGestureLayer.PHOTO) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, accent.copy(alpha = 0.85f), RoundedCornerShape(20.dp)),
            )
        }

        if (canvasSize.width > 0 && canvasSize.height > 0) {
            val stickerCx = state.transform.stickerX * canvasSize.width
            val stickerCy = state.transform.stickerY * canvasSize.height
            val isEditingSticker = activeGestureLayer == StoryGestureLayer.STICKER

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { stickerSize = it }
                    .offset {
                        IntOffset(
                            x = (stickerCx - stickerSize.width / 2f).roundToInt(),
                            y = (stickerCy - stickerSize.height / 2f).roundToInt(),
                        )
                    }
                    .graphicsLayer {
                        scaleX = state.transform.stickerScale
                        scaleY = state.transform.stickerScale
                    }
                    .then(
                        if (isEditingSticker) {
                            Modifier.border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                        } else {
                            Modifier
                        },
                    ),
            ) {
                UnifiedInstagramMusicStickerPreview(
                    track = track,
                    cardStyle = state.cardStyle,
                    accent = accent,
                    elapsedMs = elapsedMs,
                    previewWidthPx = canvasSize.width,
                )
            }

            if (hasLyrics) {
                val lyricsCx = state.transform.lyricsX * canvasSize.width
                val lyricsCy = state.transform.lyricsY * canvasSize.height
                val isEditingLyrics = activeGestureLayer == StoryGestureLayer.LYRICS

                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth(0.84f)
                        .onSizeChanged { lyricsSize = it }
                        .offset {
                            IntOffset(
                                x = (lyricsCx - lyricsSize.width / 2f).roundToInt(),
                                y = (lyricsCy - lyricsSize.height / 2f).roundToInt(),
                            )
                        }
                        .graphicsLayer {
                            scaleX = state.transform.lyricsScale
                            scaleY = state.transform.lyricsScale
                        }
                        .then(
                            if (isEditingLyrics) {
                                Modifier.border(1.dp, accent.copy(alpha = 0.90f), RoundedCornerShape(10.dp))
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LiveAnimatedLyricsPreview(
                        lines = state.lyricLines,
                        animation = state.lyricAnimation,
                        elapsedMs = elapsedMs,
                        clipDurationMs = state.clipDurationMs,
                        accent = accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun LivePhotoEffectOverlay(
    effect: StoryPhotoEffect,
    intensity: Float,
    modifier: Modifier = Modifier,
) {
    val t = intensity.coerceIn(0f, 1f)
    if (effect == StoryPhotoEffect.ORIGINAL || t <= 0.01f) return

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (effect) {
            StoryPhotoEffect.PARIS -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFE8F5).copy(alpha = 0.22f * t), Color.Transparent),
                        center = Offset(w * 0.50f, h * 0.25f),
                        radius = w * 0.95f,
                    ),
                )
            }

            StoryPhotoEffect.LOS_ANGELES -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFC65C).copy(alpha = 0.38f * t),
                            Color(0xFFFF8C3C).copy(alpha = 0.12f * t),
                            Color.Transparent,
                        ),
                        center = Offset(w * 0.14f, h * 0.12f),
                        radius = w * 1.15f,
                    ),
                )
            }

            StoryPhotoEffect.TOKYO -> {
                drawRect(
                    brush = Brush.radialGradient(
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.48f * t),
                        center = Offset(w * 0.50f, h * 0.48f),
                        radius = maxOf(w, h) * 0.68f,
                    ),
                )
            }

            StoryPhotoEffect.RIO -> {
                drawRect(
                    brush = Brush.linearGradient(
                        0.0f to Color(0xFFFF5C8A).copy(alpha = 0.16f * t),
                        0.52f to Color.Transparent,
                        1.0f to Color(0xFFFFB848).copy(alpha = 0.18f * t),
                    ),
                )
            }

            StoryPhotoEffect.MELBOURNE -> {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color(0xFFBAE6FD).copy(alpha = 0.18f * t),
                        0.50f to Color(0xFFE9D5FF).copy(alpha = 0.10f * t),
                        1.0f to Color.Transparent,
                    ),
                )
            }

            StoryPhotoEffect.VINTAGE_90S -> {
                drawRect(
                    brush = Brush.radialGradient(
                        0.50f to Color.Transparent,
                        1.0f to Color(0xFF2E180A).copy(alpha = 0.38f * t),
                        center = Offset(w * 0.50f, h * 0.50f),
                        radius = maxOf(w, h) * 0.72f,
                    ),
                )
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFF8A42).copy(alpha = 0.32f * t), Color.Transparent),
                        start = Offset.Zero,
                        end = Offset(w * 0.42f, h * 0.35f),
                    ),
                )
            }

            StoryPhotoEffect.CINEMA -> {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color(0xFFFB923C).copy(alpha = 0.18f * t),
                        0.48f to Color.Transparent,
                        1.0f to Color(0xFF0D9488).copy(alpha = 0.26f * t),
                    ),
                )
            }

            StoryPhotoEffect.NEON -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFE879F9).copy(alpha = 0.32f * t), Color.Transparent),
                        center = Offset(w * 0.15f, h * 0.18f),
                        radius = w * 0.92f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF22D3EE).copy(alpha = 0.32f * t), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.82f),
                        radius = w * 0.92f,
                    ),
                )
            }

            StoryPhotoEffect.DREAM_BLUR -> {
                drawRect(
                    brush = Brush.radialGradient(
                        0.35f to Color.White.copy(alpha = 0.10f * t),
                        1.0f to Color(0xFF0A0816).copy(alpha = 0.28f * t),
                        center = Offset(w * 0.50f, h * 0.45f),
                        radius = maxOf(w, h) * 0.72f,
                    ),
                )
            }

            StoryPhotoEffect.ORIGINAL -> Unit
        }
    }
}

@Composable
private fun CardOnlyLivePreview(
    track: Track,
    state: StoryStudioUiState,
    elapsedMs: Long,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val isSquareCover = state.cardStyle == StoryCardStyle.IG_ALBUM_CARD
    val aspect = if (isSquareCover) 448f / 544f else 544f / 144f

    // Edge-to-edge pure Song Card preview — ZERO extra outer background box!
    if (isSquareCover) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF14161E),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
            modifier = modifier
                .aspectRatio(aspect)
                .shadow(12.dp, RoundedCornerShape(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.12f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist,
                            color = Color.White.copy(alpha = 0.76f),
                            fontSize = 9.5.sp,
                            lineHeight = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MiniAudioMeter(
                        accent = accentColor,
                        elapsedMs = elapsedMs,
                        modifier = Modifier.size(width = 16.dp, height = 14.dp),
                    )
                }
            }
        }
    } else {
        val isLight = state.cardStyle == StoryCardStyle.IG_LIGHT
        val isMini = state.cardStyle == StoryCardStyle.IG_GLASS_MINI
        val cardBg = when (state.cardStyle) {
            StoryCardStyle.IG_LIGHT -> Color(0xFFFFFFFF)
            StoryCardStyle.IG_GLASS_MINI -> Color(0xE210131D)
            else -> Color(0xFF14161F)
        }
        val borderClr = if (isLight) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.28f)
        val titleClr = if (isLight) Color(0xFF111318) else Color.White
        val artistClr = if (isLight) Color(0xFF525866) else Color.White.copy(alpha = 0.78f)
        val corner = if (isMini) 50.dp else 16.dp
        val artCorner = if (isMini) 50.dp else 10.dp

        Surface(
            shape = RoundedCornerShape(corner),
            color = cardBg,
            border = BorderStroke(1.dp, borderClr),
            modifier = modifier
                .aspectRatio(aspect)
                .shadow(12.dp, RoundedCornerShape(corner)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(artCorner))
                        .background(accentColor.copy(alpha = 0.30f)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = titleClr,
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        color = artistClr,
                        fontSize = 11.sp,
                        lineHeight = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MiniAudioMeter(
                    accent = accentColor,
                    elapsedMs = elapsedMs,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(width = 18.dp, height = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun UnifiedInstagramMusicStickerPreview(
    track: Track,
    cardStyle: StoryCardStyle,
    accent: Color,
    elapsedMs: Long,
    previewWidthPx: Int,
) {
    val density = LocalDensity.current
    val previewWidthDp = with(density) { previewWidthPx.toDp() }

    when (cardStyle) {
        StoryCardStyle.IG_DARK -> {
            InstagramHorizontalStickerCard(
                track = track,
                cardWidth = previewWidthDp * 0.64f,
                bgColor = Color(0xDA12141C),
                borderColor = Color.White.copy(alpha = 0.23f),
                titleColor = Color.White,
                artistColor = Color.White.copy(alpha = 0.75f),
                cornerRadius = 9.dp,
                artCornerRadius = 5.dp,
                artSize = 24.dp,
                isMini = false,
                accent = accent,
                elapsedMs = elapsedMs,
            )
        }

        StoryCardStyle.IG_LIGHT -> {
            InstagramHorizontalStickerCard(
                track = track,
                cardWidth = previewWidthDp * 0.64f,
                bgColor = Color(0xF2FFFFFF),
                borderColor = Color.Black.copy(alpha = 0.10f),
                titleColor = Color(0xFF111318),
                artistColor = Color(0xFF525866),
                cornerRadius = 9.dp,
                artCornerRadius = 5.dp,
                artSize = 24.dp,
                isMini = false,
                accent = accent,
                elapsedMs = elapsedMs,
            )
        }

        StoryCardStyle.IG_ALBUM_CARD -> {
            val cardWidth = previewWidthDp * 0.44f
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xE414161E),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.24f)),
                modifier = Modifier
                    .width(cardWidth)
                    .shadow(6.dp, RoundedCornerShape(10.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.12f)),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontSize = 7.5.sp,
                                lineHeight = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.74f),
                                fontSize = 6.sp,
                                lineHeight = 7.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        MiniAudioMeter(
                            accent = accent,
                            elapsedMs = elapsedMs,
                            modifier = Modifier.size(width = 10.dp, height = 8.dp),
                        )
                    }
                }
            }
        }

        StoryCardStyle.IG_GLASS_MINI -> {
            InstagramHorizontalStickerCard(
                track = track,
                cardWidth = previewWidthDp * 0.56f,
                bgColor = Color(0x9E0C0E16),
                borderColor = Color.White.copy(alpha = 0.34f),
                titleColor = Color.White,
                artistColor = Color.White.copy(alpha = 0.78f),
                cornerRadius = 50.dp,
                artCornerRadius = 50.dp,
                artSize = 20.dp,
                isMini = true,
                accent = accent,
                elapsedMs = elapsedMs,
            )
        }
    }
}

@Composable
private fun InstagramHorizontalStickerCard(
    track: Track,
    cardWidth: Dp,
    bgColor: Color,
    borderColor: Color,
    titleColor: Color,
    artistColor: Color,
    cornerRadius: Dp,
    artCornerRadius: Dp,
    artSize: Dp,
    isMini: Boolean,
    accent: Color,
    elapsedMs: Long,
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = bgColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier
            .width(cardWidth)
            .shadow(6.dp, RoundedCornerShape(cornerRadius)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (isMini) 5.dp else 6.dp, vertical = if (isMini) 4.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(artSize)
                    .clip(RoundedCornerShape(artCornerRadius))
                    .background(accent.copy(alpha = 0.30f)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = titleColor,
                    fontSize = if (isMini) 7.sp else 8.sp,
                    lineHeight = if (isMini) 8.5.sp else 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    color = artistColor,
                    fontSize = if (isMini) 5.8.sp else 6.5.sp,
                    lineHeight = if (isMini) 7.sp else 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MiniAudioMeter(
                accent = accent,
                elapsedMs = elapsedMs,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(width = 10.dp, height = if (isMini) 8.dp else 9.dp),
            )
        }
    }
}

@Composable
private fun MiniAudioMeter(
    accent: Color,
    elapsedMs: Long,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val barCount = 3
        val gap = size.width * 0.14f
        val barW = (size.width - gap * (barCount - 1)) / barCount
        val phase = elapsedMs / 155f
        for (i in 0 until barCount) {
            val wave = (sin(phase + i * 0.95f) * 0.5f + 0.5f) * 0.72f +
                (cos(phase * 1.4f - i * 0.55f) * 0.5f + 0.5f) * 0.28f
            val h = (size.height * (0.30f + wave * 0.70f)).coerceAtLeast(2f)
            val x = i * (barW + gap)
            drawRoundRect(
                color = accent,
                topLeft = Offset(x, (size.height - h) * 0.5f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun LiveAnimatedLyricsPreview(
    lines: List<StoryTimedLine>,
    animation: StoryLyricAnimation,
    elapsedMs: Long,
    clipDurationMs: Long,
    accent: Color,
) {
    if (lines.isEmpty()) return
    if (elapsedMs < lines.first().offsetMs) {
        Text(
            text = lines.first().text,
            textAlign = TextAlign.Center,
            fontSize = 8.5.sp,
            lineHeight = 10.5.sp,
            color = Color.White.copy(alpha = 0.48f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    var activeIdx = 0
    for (i in lines.indices) {
        if (lines[i].offsetMs <= elapsedMs) activeIdx = i else break
    }
    val activeLine = lines[activeIdx]
    val lineStart = activeLine.offsetMs
    val lineEnd = (lines.getOrNull(activeIdx + 1)?.offsetMs ?: clipDurationMs)
        .coerceAtLeast(lineStart + 900L)
    val progress = ((elapsedMs - lineStart).toFloat() / (lineEnd - lineStart).toFloat()).coerceIn(0f, 1f)

    when (animation) {
        StoryLyricAnimation.KARAOKE_GLOW -> {
            val words = activeLine.text.split(Regex("\\s+")).filter { it.isNotBlank() }
            val litCount = (words.size * (progress * 1.15f)).toInt().coerceIn(1, words.size.coerceAtLeast(1))
            val annotated = buildAnnotatedString {
                words.forEachIndexed { idx, w ->
                    withStyle(
                        SpanStyle(
                            color = if (idx < litCount) Color.White else Color.White.copy(alpha = 0.50f),
                            fontWeight = FontWeight.ExtraBold,
                        ),
                    ) {
                        append(w)
                    }
                    if (idx < words.lastIndex) append(" ")
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = annotated,
                    textAlign = TextAlign.Center,
                    fontSize = 11.sp,
                    lineHeight = 13.5.sp,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 2f), 6f)),
                    maxLines = 3,
                )
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(2.dp)
                            .background(accent),
                    )
                }
                lines.getOrNull(activeIdx + 1)?.let { next ->
                    Text(
                        text = next.text,
                        textAlign = TextAlign.Center,
                        fontSize = 7.5.sp,
                        color = Color.White.copy(alpha = 0.50f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        StoryLyricAnimation.KINETIC_SLIDE -> {
            val ease = 1f - (1f - min(1f, progress * 3.8f)).pow(3)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                lines.getOrNull(activeIdx - 1)?.let { prev ->
                    Text(
                        text = prev.text,
                        textAlign = TextAlign.Center,
                        fontSize = 7.5.sp,
                        color = Color.White.copy(alpha = 0.45f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = activeLine.text,
                    textAlign = TextAlign.Center,
                    fontSize = 11.sp,
                    lineHeight = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White.copy(alpha = ease.coerceIn(0.25f, 1f)),
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 5f)),
                    maxLines = 3,
                )
                lines.getOrNull(activeIdx + 1)?.let { next ->
                    Text(
                        text = next.text,
                        textAlign = TextAlign.Center,
                        fontSize = 7.5.sp,
                        color = Color.White.copy(alpha = 0.48f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        StoryLyricAnimation.TYPEWRITER -> {
            val revealFrac = (progress / 0.68f).coerceIn(0f, 1f)
            val chars = (activeLine.text.length * revealFrac).toInt().coerceIn(1, activeLine.text.length.coerceAtLeast(1))
            val cursor = if (((elapsedMs / 360L) % 2L) == 0L) "▍" else ""
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0x96080A12),
                border = BorderStroke(0.8.dp, accent.copy(alpha = 0.65f)),
            ) {
                Text(
                    text = activeLine.text.take(chars) + cursor,
                    textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    lineHeight = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    maxLines = 3,
                )
            }
        }

        StoryLyricAnimation.NEON_POP -> {
            val t = min(1f, progress * 4.5f)
            val popScale = if (t < 0.65f) 0.80f + (t / 0.65f) * 0.28f else 1.08f - ((t - 0.65f) / 0.35f) * 0.08f
            Text(
                text = activeLine.text,
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                lineHeight = 14.5.sp,
                fontWeight = FontWeight.Black,
                color = Color.White,
                style = TextStyle(shadow = Shadow(accent, Offset(0f, 0f), 14f)),
                maxLines = 3,
                modifier = Modifier.graphicsLayer {
                    scaleX = popScale
                    scaleY = popScale
                },
            )
        }

        StoryLyricAnimation.MINIMAL_FADE -> {
            val fadeIn = min(1f, progress * 3.5f)
            val fadeOut = if (progress > 0.85f) (1f - (progress - 0.85f) / 0.15f).coerceIn(0f, 1f) else 1f
            val alpha = (fadeIn * fadeOut).coerceIn(0.1f, 1f)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(modifier = Modifier.width(22.dp).height(1.2.dp).background(accent.copy(alpha = alpha)))
                Text(
                    text = activeLine.text,
                    textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Serif,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = Color.White.copy(alpha = alpha),
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 4f)),
                    maxLines = 3,
                )
                Box(modifier = Modifier.width(22.dp).height(1.2.dp).background(accent.copy(alpha = alpha)))
            }
        }
    }
}
