package com.example.story

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.MusicRepository
import com.example.domain.model.LyricLine
import com.example.domain.model.LyricsState
import com.example.domain.model.Track
import com.example.player.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "StoryStudioVM"

@HiltViewModel
class StoryStudioViewModel @Inject constructor(
    private val repository: MusicRepository,
    private val playbackController: PlaybackController,
    private val aiStoryLyricsGenerator: AiStoryLyricsGenerator,
    private val storyVideoExporter: StoryVideoExporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StoryStudioUiState())
    val uiState: StateFlow<StoryStudioUiState> = _uiState.asStateFlow()

    private var cachedSyncedLines: List<LyricLine> = emptyList()
    private var cachedPlainLyrics: String? = null
    private var usingSyncedSource: Boolean = false

    private var loadLyricsJob: Job? = null
    private var aiLyricsJob: Job? = null
    private var exportJob: Job? = null
    private var previewTimerJob: Job? = null

    fun openForTrack(
        track: Track,
        existingLyrics: LyricsState? = null,
        currentPlaybackPositionMs: Long = 0L,
    ) {
        cancelRunningJobs()
        cachedSyncedLines = emptyList()
        cachedPlainLyrics = null
        usingSyncedSource = false

        val defaultDurationSec = 15
        val clipLenMs = defaultDurationSec * 1000L
        val maxStart = if (track.durationMs > clipLenMs) track.durationMs - clipLenMs else 0L
        val smartStartMs = when {
            currentPlaybackPositionMs in 1_000L..maxStart -> currentPlaybackPositionMs
            track.durationMs >= 60_000L -> 30_000L.coerceAtMost(maxStart)
            else -> 0L
        }

        _uiState.value = StoryStudioUiState(
            track = track,
            clipStartMs = smartStartMs,
            clipDurationSec = defaultDurationSec,
            isLoadingLyrics = true,
        )

        if (existingLyrics is LyricsState.Synced || existingLyrics is LyricsState.Plain) {
            applyFetchedLyricsState(existingLyrics)
        } else {
            loadLyricsJob = viewModelScope.launch {
                val fetched = runCatching { repository.getLyrics(track) }
                    .getOrDefault(LyricsState.NotFound())
                applyFetchedLyricsState(fetched)
            }
        }
    }

    fun closeStudio() {
        stopAudioPreview()
        cancelRunningJobs()
        _uiState.value = StoryStudioUiState()
    }

    private fun applyFetchedLyricsState(lyricsState: LyricsState) {
        val state = _uiState.value
        when (lyricsState) {
            is LyricsState.Synced -> {
                cachedSyncedLines = lyricsState.lines
                cachedPlainLyrics = lyricsState.lines.joinToString("\n") { it.text }
                usingSyncedSource = true
                val sliced = sliceSyncedLinesForWindow(
                    lines = lyricsState.lines,
                    clipStartMs = state.clipStartMs,
                    clipDurationMs = state.clipDurationMs,
                )
                _uiState.update {
                    it.copy(
                        lyricLines = sliced,
                        rawSyncedLyricsAvailable = lyricsState.lines.isNotEmpty(),
                        lyricsSourceLabel = "Synced • ${lyricsState.source}",
                        isLoadingLyrics = false,
                        aiErrorMessage = null,
                    )
                }
            }

            is LyricsState.Plain -> {
                cachedSyncedLines = emptyList()
                cachedPlainLyrics = lyricsState.text
                usingSyncedSource = false
                val distributed = distributePlainLines(
                    rawText = lyricsState.text,
                    clipDurationMs = state.clipDurationMs,
                )
                _uiState.update {
                    it.copy(
                        lyricLines = distributed,
                        rawSyncedLyricsAvailable = false,
                        lyricsSourceLabel = "Lyrics • ${lyricsState.source}",
                        isLoadingLyrics = false,
                        aiErrorMessage = null,
                    )
                }
            }

            else -> {
                cachedSyncedLines = emptyList()
                cachedPlainLyrics = null
                usingSyncedSource = false
                _uiState.update {
                    it.copy(
                        lyricLines = emptyList(),
                        rawSyncedLyricsAvailable = false,
                        lyricsSourceLabel = "",
                        isLoadingLyrics = false,
                    )
                }
            }
        }
    }

    fun setClipStartMs(startMs: Long) {
        _uiState.update { current ->
            val clamped = startMs.coerceIn(0L, current.maxClipStartMs)
            val updatedLines = if (usingSyncedSource && cachedSyncedLines.isNotEmpty()) {
                sliceSyncedLinesForWindow(cachedSyncedLines, clamped, current.clipDurationMs)
            } else {
                current.lyricLines
            }
            current.copy(
                clipStartMs = clamped,
                lyricLines = updatedLines,
                lastExportedFilePath = null,
            )
        }
    }

    fun setClipDurationSec(durationSec: Int) {
        val safeDuration = if (durationSec >= 30) 30 else 15
        _uiState.update { current ->
            val clipMs = safeDuration * 1000L
            val maxStart = ((current.track?.durationMs ?: 0L) - clipMs).coerceAtLeast(0L)
            val clampedStart = current.clipStartMs.coerceIn(0L, maxStart)
            val updatedLines = when {
                usingSyncedSource && cachedSyncedLines.isNotEmpty() ->
                    sliceSyncedLinesForWindow(cachedSyncedLines, clampedStart, clipMs)
                current.lyricLines.isNotEmpty() ->
                    rescaleTimedLines(current.lyricLines, clipMs)
                else -> current.lyricLines
            }
            current.copy(
                clipDurationSec = safeDuration,
                clipStartMs = clampedStart,
                lyricLines = updatedLines,
                lastExportedFilePath = null,
            )
        }
    }

    fun setCustomBackgroundUri(uriString: String?) {
        _uiState.update {
            it.copy(
                customBackgroundUri = uriString,
                lastExportedFilePath = null,
            )
        }
    }

    fun setBackdropTheme(theme: StoryBackdropTheme) {
        _uiState.update {
            it.copy(
                backdropTheme = theme,
                lastExportedFilePath = null,
            )
        }
    }

    fun setCardStyle(style: StoryCardStyle) {
        _uiState.update {
            it.copy(
                cardStyle = style,
                lastExportedFilePath = null,
            )
        }
    }

    fun updateStickerTransform(deltaXFrac: Float, deltaYFrac: Float, zoomMultiplier: Float) {
        _uiState.update { current ->
            val t = current.transform
            val nextScale = (t.stickerScale * zoomMultiplier).coerceIn(0.55f, 1.65f)
            val nextX = (t.stickerX + deltaXFrac).coerceIn(0.12f, 0.88f)
            val nextY = (t.stickerY + deltaYFrac).coerceIn(0.08f, 0.92f)
            current.copy(
                transform = t.copy(
                    stickerX = nextX,
                    stickerY = nextY,
                    stickerScale = nextScale,
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun setStickerScale(scale: Float) {
        _uiState.update { current ->
            current.copy(
                transform = current.transform.copy(
                    stickerScale = scale.coerceIn(0.55f, 1.65f),
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun updateLyricsTransform(deltaXFrac: Float, deltaYFrac: Float, zoomMultiplier: Float) {
        _uiState.update { current ->
            val t = current.transform
            val nextScale = (t.lyricsScale * zoomMultiplier).coerceIn(0.60f, 1.60f)
            val nextX = (t.lyricsX + deltaXFrac).coerceIn(0.14f, 0.86f)
            val nextY = (t.lyricsY + deltaYFrac).coerceIn(0.10f, 0.90f)
            current.copy(
                transform = t.copy(
                    lyricsX = nextX,
                    lyricsY = nextY,
                    lyricsScale = nextScale,
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun resetPlacement() {
        _uiState.update { current ->
            current.copy(
                transform = StoryTransform(),
                lastExportedFilePath = null,
            )
        }
    }

    fun setShowLyrics(show: Boolean) {
        _uiState.update {
            it.copy(
                showLyrics = show,
                lastExportedFilePath = null,
            )
        }
    }

    fun setLyricAnimation(animation: StoryLyricAnimation) {
        _uiState.update {
            it.copy(
                lyricAnimation = animation,
                showLyrics = true,
                lastExportedFilePath = null,
            )
        }
    }

    fun setAiLanguage(language: StoryAiLanguage) {
        _uiState.update { it.copy(aiLanguage = language) }
    }

    fun restoreSongSyncedLyrics() {
        val state = _uiState.value
        if (cachedSyncedLines.isNotEmpty()) {
            usingSyncedSource = true
            _uiState.update {
                it.copy(
                    lyricLines = sliceSyncedLinesForWindow(
                        cachedSyncedLines,
                        state.clipStartMs,
                        state.clipDurationMs,
                    ),
                    lyricsSourceLabel = "Synced Song Lyrics",
                    showLyrics = true,
                    aiErrorMessage = null,
                    lastExportedFilePath = null,
                )
            }
        } else if (!cachedPlainLyrics.isNullOrBlank()) {
            usingSyncedSource = false
            _uiState.update {
                it.copy(
                    lyricLines = distributePlainLines(cachedPlainLyrics!!, state.clipDurationMs),
                    lyricsSourceLabel = "Song Lyrics",
                    showLyrics = true,
                    aiErrorMessage = null,
                    lastExportedFilePath = null,
                )
            }
        }
    }

    fun applyManualCustomLyrics(rawMultilineText: String) {
        val state = _uiState.value
        val distributed = distributePlainLines(rawMultilineText, state.clipDurationMs)
        usingSyncedSource = false
        _uiState.update {
            it.copy(
                lyricLines = distributed,
                lyricsSourceLabel = if (distributed.isNotEmpty()) "Custom Lyrics" else "",
                showLyrics = distributed.isNotEmpty(),
                aiErrorMessage = null,
                lastExportedFilePath = null,
            )
        }
    }

    fun generateAiLyrics() {
        val state = _uiState.value
        val track = state.track ?: return
        aiLyricsJob?.cancel()
        aiLyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGeneratingAiLyrics = true,
                    aiErrorMessage = null,
                    showLyrics = true,
                )
            }
            try {
                val generated = aiStoryLyricsGenerator.generateTimedStoryLyrics(
                    track = track,
                    clipDurationSec = state.clipDurationSec,
                    language = state.aiLanguage,
                    existingLyricsSnippet = cachedPlainLyrics,
                )
                usingSyncedSource = false
                _uiState.update {
                    it.copy(
                        lyricLines = generated,
                        lyricsSourceLabel = "AI Timed Lyrics • ${state.aiLanguage.label}",
                        showLyrics = true,
                        isGeneratingAiLyrics = false,
                        aiErrorMessage = null,
                        lastExportedFilePath = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI story lyrics generation failed", e)
                _uiState.update {
                    it.copy(
                        isGeneratingAiLyrics = false,
                        aiErrorMessage = e.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Could not generate AI lyrics. Please check your connection and try again.",
                    )
                }
            }
        }
    }

    fun toggleAudioPreview() {
        val state = _uiState.value
        val track = state.track ?: return
        if (state.isPreviewPlayingAudio) {
            stopAudioPreview()
            return
        }

        previewTimerJob?.cancel()
        val currentPlayingTrack = playbackController.state.value.currentTrack
        if (currentPlayingTrack?.id == track.id) {
            playbackController.seekTo(state.clipStartMs)
            if (!playbackController.state.value.isPlaying) {
                playbackController.togglePlayPause()
            }
        } else {
            playbackController.playTrack(track, listOf(track))
            viewModelScope.launch {
                delay(650L)
                if (_uiState.value.isPreviewPlayingAudio && state.clipStartMs > 0L) {
                    playbackController.seekTo(state.clipStartMs)
                }
            }
        }

        _uiState.update { it.copy(isPreviewPlayingAudio = true) }
        previewTimerJob = viewModelScope.launch {
            delay(state.clipDurationMs)
            stopAudioPreview()
        }
    }

    fun stopAudioPreview() {
        previewTimerJob?.cancel()
        previewTimerJob = null
        if (_uiState.value.isPreviewPlayingAudio) {
            if (playbackController.state.value.isPlaying) {
                playbackController.togglePlayPause()
            }
            _uiState.update { it.copy(isPreviewPlayingAudio = false) }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _uiState.update {
            it.copy(
                isExporting = false,
                exportProgress = 0f,
                exportStageLabel = "",
                activeShareTarget = null,
            )
        }
    }

    fun exportAndDeliver(
        context: Context,
        target: StoryShareTarget,
        onMessage: (String) -> Unit,
    ) {
        val state = _uiState.value
        val track = state.track ?: return
        if (state.isExporting) return

        stopAudioPreview()
        exportJob?.cancel()

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.03f,
                    exportStageLabel = "Starting Story Studio export…",
                    exportErrorMessage = null,
                    activeShareTarget = target,
                )
            }
            try {
                val existingFile = state.lastExportedFilePath?.let { java.io.File(it) }
                val videoFile = if (existingFile != null && existingFile.exists() && existingFile.length() > 16_384L) {
                    existingFile
                } else {
                    storyVideoExporter.exportStoryMp4(
                        track = track,
                        clipStartMs = state.clipStartMs,
                        clipDurationSec = state.clipDurationSec,
                        backdropTheme = state.backdropTheme,
                        cardStyle = state.cardStyle,
                        transform = state.transform,
                        showLyrics = state.showLyrics,
                        lyricAnimation = state.lyricAnimation,
                        lyricLines = state.lyricLines,
                        customBackgroundUri = state.customBackgroundUri,
                        onProgress = { progress, stage ->
                            _uiState.update {
                                it.copy(
                                    exportProgress = progress,
                                    exportStageLabel = stage,
                                )
                            }
                        },
                    )
                }

                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                        lastExportedFilePath = videoFile.absolutePath,
                        activeShareTarget = null,
                    )
                }

                when (target) {
                    StoryShareTarget.INSTAGRAM_STORY -> {
                        val msg = StoryVideoExporter.shareToInstagramStory(context, videoFile)
                        onMessage(msg)
                    }
                    StoryShareTarget.WHATSAPP_STATUS -> {
                        val msg = StoryVideoExporter.shareToWhatsAppStatus(context, videoFile, track.title)
                        onMessage(msg)
                    }
                    StoryShareTarget.SAVE_GALLERY -> {
                        val saved = StoryVideoExporter.saveToGallery(context, videoFile, track.title)
                        onMessage(
                            if (saved) {
                                "Saved to Gallery (Movies/JH Music Stories)!"
                            } else {
                                "Could not save Story video to Gallery"
                            },
                        )
                    }
                    StoryShareTarget.MORE_SHARE -> {
                        StoryVideoExporter.shareToAnyApp(context, videoFile, "Share ${track.title} Story")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Story export failed", e)
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not export Story video"
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        exportErrorMessage = msg,
                        activeShareTarget = null,
                    )
                }
                onMessage(msg)
            }
        }
    }

    private fun sliceSyncedLinesForWindow(
        lines: List<LyricLine>,
        clipStartMs: Long,
        clipDurationMs: Long,
    ): List<StoryTimedLine> {
        if (lines.isEmpty()) return emptyList()
        val clipEndMs = clipStartMs + clipDurationMs
        val inWindow = lines.filter { it.timestampMs in clipStartMs..clipEndMs && it.text.isNotBlank() }
        if (inWindow.isNotEmpty()) {
            return inWindow.map { line ->
                StoryTimedLine(
                    offsetMs = (line.timestampMs - clipStartMs).coerceIn(0L, clipDurationMs - 800L),
                    text = line.text.trim(),
                )
            }
        }
        // Fallback: take nearest lines starting right around clipStartMs and distribute cleanly
        val startIdx = lines.indexOfLast { it.timestampMs <= clipStartMs }.coerceAtLeast(0)
        val count = if (clipDurationMs >= 25_000L) 8 else 5
        val slice = lines.drop(startIdx).map { it.text.trim() }.filter { it.isNotBlank() }.take(count)
        return distributeList(slice, clipDurationMs)
    }

    private fun distributePlainLines(rawText: String, clipDurationMs: Long): List<StoryTimedLine> {
        val count = if (clipDurationMs >= 25_000L) 8 else 6
        val cleaned = rawText
            .replace(Regex("""\[\d{1,2}:\d{2}(?:\.\d{1,3})?\]\s*"""), "")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") }
            .take(count)
            .toList()
        return distributeList(cleaned, clipDurationMs)
    }

    private fun distributeList(lines: List<String>, clipDurationMs: Long): List<StoryTimedLine> {
        if (lines.isEmpty()) return emptyList()
        val usableMs = (clipDurationMs - 1400L).coerceAtLeast(2000L)
        val step = usableMs / lines.size.coerceAtLeast(1)
        return lines.mapIndexed { idx, text ->
            StoryTimedLine(
                offsetMs = 400L + idx * step,
                text = text,
            )
        }
    }

    private fun rescaleTimedLines(lines: List<StoryTimedLine>, newDurationMs: Long): List<StoryTimedLine> {
        if (lines.isEmpty()) return emptyList()
        val texts = lines.map { it.text }
        return distributeList(texts, newDurationMs)
    }

    private fun cancelRunningJobs() {
        loadLyricsJob?.cancel()
        aiLyricsJob?.cancel()
        exportJob?.cancel()
        previewTimerJob?.cancel()
    }

    override fun onCleared() {
        stopAudioPreview()
        cancelRunningJobs()
        super.onCleared()
    }
}
