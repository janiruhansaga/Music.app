package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.domain.model.Track
import com.example.story.StoryAiLanguage
import com.example.story.StoryBackdropTheme
import com.example.story.StoryCardStyle
import com.example.story.StoryLyricAnimation
import com.example.story.StoryShareTarget
import com.example.story.StoryStudioUiState
import com.example.story.StoryTimedLine
import com.example.ui.util.formatDuration
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private enum class StoryControlTab(val label: String) {
    LYRICS("Lyrics & AI"),
    STYLE("Photo & Style"),
    CLIP("Clip Trim"),
}

@Composable
fun StoryStudioOverlay(
    state: StoryStudioUiState,
    onClose: () -> Unit,
    onClipStartChange: (Long) -> Unit,
    onClipDurationChange: (Int) -> Unit,
    onCustomBackgroundPicked: (String?) -> Unit,
    onBackdropThemeSelected: (StoryBackdropTheme) -> Unit,
    onCardStyleSelected: (StoryCardStyle) -> Unit,
    onToggleShowLyrics: (Boolean) -> Unit,
    onLyricAnimationSelected: (StoryLyricAnimation) -> Unit,
    onAiLanguageSelected: (StoryAiLanguage) -> Unit,
    onGenerateAiLyrics: () -> Unit,
    onRestoreSongLyrics: () -> Unit,
    onSaveManualLyrics: (String) -> Unit,
    onToggleAudioPreview: () -> Unit,
    onCancelExport: () -> Unit,
    onExportAndShare: (StoryShareTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.track ?: return
    var activeTab by remember { mutableStateOf(StoryControlTab.LYRICS) }
    var showEditLyricsDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    // Zero-permission Android Photo Picker (Google Play policy compliant!)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            onCustomBackgroundPicked(uri.toString())
        }
    }

    // Live 30fps preview animation clock looping smoothly across clipDurationMs
    var previewElapsedMs by remember(track.id, state.clipDurationSec) { mutableLongStateOf(0L) }
    LaunchedEffect(track.id, state.clipDurationMs, state.isExporting) {
        if (state.isExporting) return@LaunchedEffect
        val stepMs = 40L
        while (true) {
            delay(stepMs)
            previewElapsedMs = (previewElapsedMs + stepMs) % state.clipDurationMs.coerceAtLeast(1000L)
        }
    }

    val accentColor = Color(state.backdropTheme.accentArgb)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D0F18),
                        Color(0xFF08090F),
                    ),
                ),
            )
            .testTag("story_studio_overlay"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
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

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Story & Status Studio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "Instagram Story • WhatsApp Status • 9:16 MP4",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }

                Surface(
                    onClick = onToggleAudioPreview,
                    shape = RoundedCornerShape(20.dp),
                    color = if (state.isPreviewPlayingAudio) accentColor else Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.testTag("story_preview_audio_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isPreviewPlayingAudio) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Preview clip audio",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (state.isPreviewPlayingAudio) "Stop" else "Hear",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }

            // Scrollable Studio Body (Live 9:16 Preview + Editor Tabs)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(4.dp))

                // Live 9:16 Animated Story Preview Card
                LiveStoryPreviewCanvas(
                    track = track,
                    state = state,
                    elapsedMs = previewElapsedMs,
                    modifier = Modifier
                        .height(326.dp)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(24.dp))
                        .border(
                            width = 1.5.dp,
                            color = Color.White.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(24.dp),
                        )
                        .testTag("story_live_preview"),
                )

                Spacer(modifier = Modifier.height(14.dp))

                // 3 Studio Control Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StoryControlTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val icon = when (tab) {
                            StoryControlTab.LYRICS -> Icons.Rounded.Lyrics
                            StoryControlTab.STYLE -> Icons.Rounded.Palette
                            StoryControlTab.CLIP -> Icons.Rounded.ContentCut
                        }
                        Surface(
                            onClick = { activeTab = tab },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) accentColor.copy(alpha = 0.28f) else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, accentColor.copy(alpha = 0.65f)) else null,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("story_tab_${tab.name.lowercase()}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) Color.White else Color.White.copy(alpha = 0.62f),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                when (activeTab) {
                    StoryControlTab.LYRICS -> LyricsStudioControls(
                        state = state,
                        accentColor = accentColor,
                        onToggleShowLyrics = onToggleShowLyrics,
                        onLyricAnimationSelected = onLyricAnimationSelected,
                        onAiLanguageSelected = onAiLanguageSelected,
                        onGenerateAiLyrics = onGenerateAiLyrics,
                        onRestoreSongLyrics = onRestoreSongLyrics,
                        onOpenEditDialog = { showEditLyricsDialog = true },
                    )

                    StoryControlTab.STYLE -> StyleAndPhotoControls(
                        state = state,
                        accentColor = accentColor,
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onClearPhoto = { onCustomBackgroundPicked(null) },
                        onCardStyleSelected = onCardStyleSelected,
                        onBackdropThemeSelected = onBackdropThemeSelected,
                    )

                    StoryControlTab.CLIP -> ClipTrimmerControls(
                        state = state,
                        accentColor = accentColor,
                        onClipDurationChange = onClipDurationChange,
                        onClipStartChange = onClipStartChange,
                        onToggleAudioPreview = onToggleAudioPreview,
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
            }

            // Sticky Bottom Export & Share Dock
            Surface(
                color = Color(0xFF121521),
                tonalElevation = 8.dp,
                shadowElevation = 14.dp,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Instagram Story CTA
                            Surface(
                                onClick = { onExportAndShare(StoryShareTarget.INSTAGRAM_STORY) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color(0xFFF58529), Color(0xFFDD2A7B), Color(0xFF8134AF)),
                                        ),
                                    )
                                    .testTag("story_share_instagram_button"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = "Share to Instagram Story",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "IG Story",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }

                            // WhatsApp Status CTA
                            Surface(
                                onClick = { onExportAndShare(StoryShareTarget.WHATSAPP_STATUS) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF1FAF54),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(50.dp)
                                    .testTag("story_share_whatsapp_button"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = "Share to WhatsApp Status",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "WA Status",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }

                            // Save to Gallery
                            Surface(
                                onClick = { onExportAndShare(StoryShareTarget.SAVE_GALLERY) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .size(50.dp)
                                    .testTag("story_save_gallery_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Save Story video to Gallery",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }

                            // Generic Share
                            Surface(
                                onClick = { onExportAndShare(StoryShareTarget.MORE_SHARE) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .size(50.dp)
                                    .testTag("story_share_more_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Share Story video to other apps",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }
                }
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
                        text = "Enter one lyric line per row. Lines will animate automatically across your ${state.clipDurationSec}s story.",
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
private fun LyricsStudioControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onToggleShowLyrics: (Boolean) -> Unit,
    onLyricAnimationSelected: (StoryLyricAnimation) -> Unit,
    onAiLanguageSelected: (StoryAiLanguage) -> Unit,
    onGenerateAiLyrics: () -> Unit,
    onRestoreSongLyrics: () -> Unit,
    onOpenEditDialog: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Show Lyrics switch + status badge
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = 0.06f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                            else -> "Tap Auto-Generate AI Lyrics below!"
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

        // Auto-Generate Lyrics (AI) Panel
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF18152C),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Auto Lyrics Generator (AI)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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

                // AI Language selector chips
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
                        .height(48.dp)
                        .testTag("story_generate_ai_lyrics_button"),
                ) {
                    if (state.isGeneratingAiLyrics) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Generating Timed Story Lyrics…", fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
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

        // Lyric Animation Style Picker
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
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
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
private fun StyleAndPhotoControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onCardStyleSelected: (StoryCardStyle) -> Unit,
    onBackdropThemeSelected: (StoryBackdropTheme) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Custom Background Photo Picker (Zero-permission Photo Picker)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onPickPhoto,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("story_pick_photo_button"),
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.customBackgroundUri != null) "Change My Photo" else "Add Background Photo",
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (state.customBackgroundUri != null) {
                OutlinedButton(
                    onClick = onClearPhoto,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("story_clear_photo_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Use Album Art", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Album Art")
                }
            }
        }

        // Music Sticker Card Style
        Text(
            text = "Music Sticker Layout",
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

        // Backdrop Glow Theme Swatches
        Text(
            text = "Backdrop Mood & Accent",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.88f),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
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
private fun ClipTrimmerControls(
    state: StoryStudioUiState,
    accentColor: Color,
    onClipDurationChange: (Int) -> Unit,
    onClipStartChange: (Long) -> Unit,
    onToggleAudioPreview: () -> Unit,
) {
    val startMs = state.clipStartMs
    val endMs = startMs + state.clipDurationMs
    val maxStart = state.maxClipStartMs.coerceAtLeast(1L)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.06f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Story Clip Length",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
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
            ) {
                Text(
                    text = "Selected Segment",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.70f),
                )
                Text(
                    text = "${formatDuration(startMs)} – ${formatDuration(endMs)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                )
            }

            Slider(
                value = startMs.toFloat().coerceIn(0f, maxStart.toFloat()),
                onValueChange = { onClipStartChange(it.toLong()) },
                valueRange = 0f..maxStart.toFloat(),
                enabled = state.maxClipStartMs > 0L,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("story_clip_start_slider"),
            )

            OutlinedButton(
                onClick = onToggleAudioPreview,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Icon(
                    imageVector = if (state.isPreviewPlayingAudio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isPreviewPlayingAudio) "Stop Audio Preview" else "Preview Selected ${state.clipDurationSec}s Clip",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LiveStoryPreviewCanvas(
    track: Track,
    state: StoryStudioUiState,
    elapsedMs: Long,
    modifier: Modifier = Modifier,
) {
    val accent = Color(state.backdropTheme.accentArgb)
    val clipDurationMs = state.clipDurationMs.coerceAtLeast(1000L)
    val clipProgress = (elapsedMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)

    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    val vinylRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "vinyl_deg",
    )

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    Color(state.backdropTheme.startArgb),
                    Color(state.backdropTheme.midArgb),
                    Color(state.backdropTheme.endArgb),
                ),
            ),
        ),
    ) {
        // Background photo or blurred album glow
        val bgUrl: Any? = state.customBackgroundUri
            ?: if (state.backdropTheme == StoryBackdropTheme.ALBUM_GLOW) track.thumbnailUrl else null
        if (bgUrl != null) {
            AsyncImage(
                model = bgUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.04f + clipProgress * 0.05f),
                alpha = if (state.customBackgroundUri != null) 0.92f else 0.42f,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.56f),
                                Color.Black.copy(alpha = 0.28f),
                                Color.Black.copy(alpha = 0.72f),
                            ),
                        ),
                    ),
            )
        }

        // Music Sticker Card Preview
        when (state.cardStyle) {
            StoryCardStyle.GLASS_CARD -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0E101C).copy(alpha = 0.65f),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.26f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 24.dp, start = 14.dp, end = 14.dp)
                        .fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AlbumArtwork(
                                url = track.thumbnailUrl,
                                contentDescription = track.title,
                                modifier = Modifier.size(38.dp),
                                cornerRadius = 8.dp,
                                maxDimension = 160,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 8.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                PreviewWaveformBars(elapsedMs = elapsedMs, color = accent)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.20f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(clipProgress)
                                    .height(2.dp)
                                    .background(accent),
                            )
                        }
                    }
                }
            }

            StoryCardStyle.VINYL_DISC -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 22.dp, start = 14.dp, end = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .rotate(vinylRotation)
                            .clip(CircleShape)
                            .background(Color(0xFF10121A))
                            .border(2.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        AlbumArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape),
                            cornerRadius = 19.dp,
                            maxDimension = 128,
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF0A0B10)),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.55f),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 7.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            StoryCardStyle.LYRICS_FOCUS -> {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.50f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp, start = 16.dp, end = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(22.dp),
                            cornerRadius = 11.dp,
                            maxDimension = 96,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.70f),
                                fontSize = 7.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            StoryCardStyle.MINIMAL_PILL -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 32.dp, start = 14.dp, end = 14.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(24.dp),
                            cornerRadius = 6.dp,
                            maxDimension = 96,
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 7.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PreviewWaveformBars(elapsedMs = elapsedMs, color = accent, barCount = 4)
                    }
                }
            }
        }

        // Live Animated Lyrics Preview Layer
        if (state.showLyrics) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(
                        top = when (state.cardStyle) {
                            StoryCardStyle.GLASS_CARD -> 44.dp
                            StoryCardStyle.VINYL_DISC -> 74.dp
                            else -> 0.dp
                        },
                        start = 14.dp,
                        end = 14.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (state.lyricLines.isEmpty()) {
                    Text(
                        text = if (state.isGeneratingAiLyrics) "✨ Writing AI Lyrics…" else "Tap Auto-Generate AI Lyrics",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    PreviewAnimatedLyricText(
                        lines = state.lyricLines,
                        elapsedMs = elapsedMs,
                        clipDurationMs = clipDurationMs,
                        animation = state.lyricAnimation,
                        accentColor = accent,
                    )
                }
            }
        }

        // Subtle JH Music Story watermark
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp),
        ) {
            Text(
                text = "♪ JH Music Story",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 7.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun PreviewAnimatedLyricText(
    lines: List<StoryTimedLine>,
    elapsedMs: Long,
    clipDurationMs: Long,
    animation: StoryLyricAnimation,
    accentColor: Color,
) {
    var activeIdx = 0
    for (i in lines.indices) {
        if (lines[i].offsetMs <= elapsedMs) activeIdx = i else break
    }
    val active = lines[activeIdx]
    val next = lines.getOrNull(activeIdx + 1)
    val startMs = active.offsetMs
    val endMs = (next?.offsetMs ?: clipDurationMs).coerceAtLeast(startMs + 1200L)
    val lineProgress = ((elapsedMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0f, 1f)

    when (animation) {
        StoryLyricAnimation.KARAOKE_GLOW -> {
            val words = active.text.split(Regex("\\s+")).filter { it.isNotBlank() }
            val litCount = (words.size * (lineProgress * 1.15f)).toInt().coerceIn(1, words.size.coerceAtLeast(1))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = buildAnnotatedString {
                        words.forEachIndexed { idx, w ->
                            if (idx > 0) append(" ")
                            withStyle(
                                SpanStyle(
                                    color = if (idx < litCount) Color.White else Color.White.copy(alpha = 0.42f),
                                    shadow = if (idx < litCount) Shadow(accentColor, Offset.Zero, 14f) else null,
                                ),
                            ) {
                                append(w)
                            }
                        }
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(lineProgress)
                            .height(2.5.dp)
                            .background(accentColor),
                    )
                }
            }
        }

        StoryLyricAnimation.KINETIC_SLIDE -> {
            val ease = 1f - (1f - min(1f, lineProgress * 3.8f)).pow(3)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                lines.getOrNull(activeIdx - 1)?.let { prev ->
                    Text(
                        text = prev.text,
                        color = Color.White.copy(alpha = 0.34f),
                        fontSize = 9.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = active.text,
                    color = Color.White.copy(alpha = ease.coerceIn(0.2f, 1f)),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                    style = TextStyle(shadow = Shadow(accentColor.copy(alpha = 0.6f), Offset(0f, 2f), 10f)),
                )
                next?.let { nxt ->
                    Text(
                        text = nxt.text,
                        color = Color.White.copy(alpha = 0.38f),
                        fontSize = 9.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        StoryLyricAnimation.TYPEWRITER -> {
            val reveal = (lineProgress / 0.68f).coerceIn(0f, 1f)
            val count = (active.text.length * reveal).toInt().coerceIn(1, active.text.length.coerceAtLeast(1))
            val cursor = if ((elapsedMs / 360L) % 2L == 0L) "▍" else ""
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.55f),
                border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.6f)),
            ) {
                Text(
                    text = active.text.take(count) + cursor,
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }

        StoryLyricAnimation.NEON_POP -> {
            val t = min(1f, lineProgress * 4.5f)
            val popScale = if (t < 0.65f) 0.80f + (t / 0.65f) * 0.28f else 1.08f - ((t - 0.65f) / 0.35f) * 0.08f
            Text(
                text = active.text,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                style = TextStyle(shadow = Shadow(accentColor, Offset.Zero, 18f)),
                modifier = Modifier.scale(popScale),
            )
        }

        StoryLyricAnimation.MINIMAL_FADE -> {
            val alpha = min(1f, lineProgress * 3.5f)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(1.5.dp)
                        .background(accentColor.copy(alpha = alpha)),
                )
                Text(
                    text = active.text,
                    color = Color.White.copy(alpha = alpha),
                    fontFamily = FontFamily.Serif,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                )
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(1.5.dp)
                        .background(accentColor.copy(alpha = alpha)),
                )
            }
        }
    }
}

@Composable
private fun PreviewWaveformBars(
    elapsedMs: Long,
    color: Color,
    barCount: Int = 8,
) {
    Canvas(
        modifier = Modifier
            .width((barCount * 5).dp)
            .height(10.dp),
    ) {
        val phase = elapsedMs / 160f
        val barW = size.width / (barCount * 1.8f)
        val step = size.width / barCount
        for (i in 0 until barCount) {
            val wave = (sin(phase + i * 0.85f) * 0.5f + 0.5f) * 0.72f +
                (cos(phase * 1.4f - i * 0.5f) * 0.5f + 0.5f) * 0.28f
            val h = (size.height * (0.28f + wave * 0.72f)).coerceAtLeast(2f)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * step, (size.height - h) * 0.5f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
            )
        }
    }
}
