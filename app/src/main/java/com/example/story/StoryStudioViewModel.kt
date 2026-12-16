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
    private val isrcFinderClient: IsrcFinderClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StoryStudioUiState())
    val uiState: StateFlow<StoryStudioUiState> = _uiState.asStateFlow()

    private var cachedSyncedLines: List<LyricLine> = emptyList()
    private var cachedPlainLyrics: String? = null
    private var usingSyncedSource: Boolean = false

    private var loadLyricsJob: Job? = null
    private var resolveDurationJob: Job? = null
    private var isrcSearchJob: Job? = null
    private var aiLyricsJob: Job? = null
    private var exportJob: Job? = null
    private var previewTimerJob: Job? = null

    fun openForTrack(
        track: Track,
        existingLyrics: LyricsState? = null,
        currentPlaybackPositionMs: Long = 0L,
        initialTab: StoryStudioTab = StoryStudioTab.ISRC,
    ) {
        cancelRunningJobs()
        cachedSyncedLines = emptyList()
        cachedPlainLyrics = null
        usingSyncedSource = false

        val playerState = playbackController.state.value
        val knownDurationMs = when {
            track.durationMs > 0L -> track.durationMs
            playerState.currentTrack?.id == track.id && playerState.durationMs > 0L -> playerState.durationMs
            else -> 0L
        }

        val defaultDurationSec = 15
        val clipLenMs = defaultDurationSec * 1000L
        val effectiveDur = if (knownDurationMs > 0L) knownDurationMs else 210_000L
        val maxStart = (effectiveDur - clipLenMs).coerceAtLeast(0L)
        val smartStartMs = when {
            currentPlaybackPositionMs in 1_000L..maxStart -> currentPlaybackPositionMs
            effectiveDur >= 60_000L -> 30_000L.coerceAtMost(maxStart)
            else -> 0L
        }

        val cleanIsrcQuery = isrcFinderClient.buildCleanSearchQuery(track.title, track.artist)

        _uiState.value = StoryStudioUiState(
            isOpen = true,
            track = track,
            initialTab = initialTab,
            resolvedDurationMs = knownDurationMs,
            isResolvingDuration = knownDurationMs <= 0L,
            clipStartMs = smartStartMs,
            clipDurationSec = defaultDurationSec,
            isLoadingLyrics = true,
            isrcQuery = cleanIsrcQuery,
            isSearchingIsrc = cleanIsrcQuery.isNotBlank(),
        )

        // 1) Resolve real audio duration asynchronously if the track came from Search/Home with durationMs == 0
        if (knownDurationMs <= 0L) {
            resolveDurationJob = viewModelScope.launch {
                val resolved = runCatching { storyVideoExporter.resolveRealDurationMs(track) }.getOrDefault(0L)
                _uiState.update { cur ->
                    if (cur.track?.id != track.id) return@update cur
                    val nextDur = if (resolved > 0L) resolved else cur.resolvedDurationMs
                    val nextMaxStart = ((if (nextDur > 0L) nextDur else cur.effectiveDurationMs) - cur.clipDurationMs)
                        .coerceAtLeast(0L)
                    cur.copy(
                        resolvedDurationMs = nextDur,
                        isResolvingDuration = false,
                        clipStartMs = cur.clipStartMs.coerceIn(0L, nextMaxStart),
                    )
                }
            }
        }

        // 2) Auto-lookup official ISRC code for Instagram Story Music Sticker right away!
        if (cleanIsrcQuery.isNotBlank()) {
            searchIsrcNow(cleanIsrcQuery)
        }

        // 3) Load synced/plain lyrics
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

    /**
     * Opens the Story Studio directly on the Instagram ISRC Finder tab — works even if no track
     * is currently playing so anyone can search any song and copy its `isrc:XXXXXXXXXXXX` code!
     */
    fun openIsrcFinder(currentTrack: Track? = null, existingLyrics: LyricsState? = null, positionMs: Long = 0L) {
        if (currentTrack != null) {
            openForTrack(
                track = currentTrack,
                existingLyrics = existingLyrics,
                currentPlaybackPositionMs = positionMs,
                initialTab = StoryStudioTab.ISRC,
            )
            return
        }
        cancelRunningJobs()
        _uiState.value = StoryStudioUiState(
            isOpen = true,
            track = null,
            initialTab = StoryStudioTab.ISRC,
        )
    }

    fun closeStudio() {
        stopAudioPreview()
        cancelRunningJobs()
        _uiState.value = StoryStudioUiState()
    }

    fun onIsrcQueryChange(query: String) {
        _uiState.update {
            it.copy(
                isrcQuery = query,
                isrcErrorMessage = null,
            )
        }
    }

    fun searchIsrcNow(queryOverride: String? = null) {
        val query = (queryOverride ?: _uiState.value.isrcQuery).trim()
        if (query.isBlank()) {
            _uiState.update {
                it.copy(
                    isrcResults = emptyList(),
                    isSearchingIsrc = false,
                    isrcErrorMessage = "Type a song name or artist to find its Instagram ISRC code.",
                )
            }
            return
        }

        isrcSearchJob?.cancel()
        isrcSearchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isrcQuery = query,
                    isSearchingIsrc = true,
                    isrcErrorMessage = null,
                )
            }
            try {
                val results = isrcFinderClient.searchIsrc(query)
                _uiState.update {
                    it.copy(
                        isrcResults = results,
                        isSearchingIsrc = false,
                        isrcErrorMessage = if (results.isEmpty()) {
                            "No official ISRC code found for \"$query\". Try searching with shorter keywords or export the song clip below."
                        } else {
                            null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "ISRC search failed", e)
                _uiState.update {
                    it.copy(
                        isSearchingIsrc = false,
                        isrcErrorMessage = "Could not reach ISRC catalog. Check your internet connection and retry.",
                    )
                }
            }
        }
    }

    fun markIsrcCopied(isrcQuery: String) {
        _uiState.update { it.copy(lastCopiedIsrc = isrcQuery) }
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
                    syncOffsetMs = state.lyricSyncOffsetMs,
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
        val current = _uiState.value
        val clamped = startMs.coerceIn(0L, current.maxClipStartMs)
        _uiState.update { state ->
            val updatedLines = if (usingSyncedSource && cachedSyncedLines.isNotEmpty()) {
                sliceSyncedLinesForWindow(
                    lines = cachedSyncedLines,
                    clipStartMs = clamped,
                    clipDurationMs = state.clipDurationMs,
                    syncOffsetMs = state.lyricSyncOffsetMs,
                )
            } else {
                state.lyricLines
            }
            state.copy(
                clipStartMs = clamped,
                lyricLines = updatedLines,
                lastExportedFilePath = null,
            )
        }
        // Keep preview audio locked to the newly selected trim start position
        if (_uiState.value.isPreviewPlayingAudio &&
            playbackController.state.value.currentTrack?.id == current.track?.id
        ) {
            playbackController.seekTo(clamped)
        }
    }

    fun nudgeClipStartMs(deltaMs: Long) {
        setClipStartMs(_uiState.value.clipStartMs + deltaMs)
    }

    fun nudgeLyricSyncOffset(deltaMs: Long) {
        applyLyricSyncOffset((_uiState.value.lyricSyncOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L))
    }

    fun resetLyricSyncOffset() {
        applyLyricSyncOffset(0L)
    }

    private fun applyLyricSyncOffset(newOffsetMs: Long) {
        _uiState.update { current ->
            val oldOffsetMs = current.lyricSyncOffsetMs
            val diffMs = newOffsetMs - oldOffsetMs
            val updatedLines = when {
                usingSyncedSource && cachedSyncedLines.isNotEmpty() ->
                    sliceSyncedLinesForWindow(
                        lines = cachedSyncedLines,
                        clipStartMs = current.clipStartMs,
                        clipDurationMs = current.clipDurationMs,
                        syncOffsetMs = newOffsetMs,
                    )
                current.lyricLines.isNotEmpty() && diffMs != 0L ->
                    current.lyricLines.map { line ->
                        line.copy(
                            offsetMs = (line.offsetMs + diffMs).coerceIn(0L, (current.clipDurationMs - 600L).coerceAtLeast(0L)),
                        )
                    }.sortedBy { it.offsetMs }
                else -> current.lyricLines
            }
            current.copy(
                lyricSyncOffsetMs = newOffsetMs,
                lyricLines = updatedLines,
                lastExportedFilePath = null,
            )
        }
    }

    fun setClipDurationSec(durationSec: Int) {
        val safeDuration = if (durationSec >= 30) 30 else 15
        _uiState.update { current ->
            val clipMs = safeDuration * 1000L
            val maxStart = (current.effectiveDurationMs - clipMs).coerceAtLeast(0L)
            val clampedStart = current.clipStartMs.coerceIn(0L, maxStart)
            val updatedLines = when {
                usingSyncedSource && cachedSyncedLines.isNotEmpty() ->
                    sliceSyncedLinesForWindow(
                        lines = cachedSyncedLines,
                        clipStartMs = clampedStart,
                        clipDurationMs = clipMs,
                        syncOffsetMs = current.lyricSyncOffsetMs,
                    )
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
        _uiState.update { current ->
            current.copy(
                customBackgroundUri = uriString,
                transform = current.transform.copy(
                    photoScale = 1.0f,
                    photoOffsetX = 0.0f,
                    photoOffsetY = 0.0f,
                ),
                photoEffect = if (uriString == null) StoryPhotoEffect.ORIGINAL else current.photoEffect,
                lastExportedFilePath = null,
            )
        }
    }

    fun updatePhotoTransform(deltaXFrac: Float, deltaYFrac: Float, zoomMultiplier: Float) {
        _uiState.update { current ->
            val t = current.transform
            val nextScale = (t.photoScale * zoomMultiplier).coerceIn(0.55f, 2.60f)
            val nextX = (t.photoOffsetX + deltaXFrac).coerceIn(-0.75f, 0.75f)
            val nextY = (t.photoOffsetY + deltaYFrac).coerceIn(-0.75f, 0.75f)
            current.copy(
                transform = t.copy(
                    photoScale = nextScale,
                    photoOffsetX = nextX,
                    photoOffsetY = nextY,
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun setPhotoScale(scale: Float) {
        _uiState.update { current ->
            current.copy(
                transform = current.transform.copy(
                    photoScale = scale.coerceIn(0.55f, 2.60f),
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun resetPhotoTransform() {
        _uiState.update { current ->
            current.copy(
                transform = current.transform.copy(
                    photoScale = 1.0f,
                    photoOffsetX = 0.0f,
                    photoOffsetY = 0.0f,
                ),
                lastExportedFilePath = null,
            )
        }
    }

    fun setPhotoEffect(effect: StoryPhotoEffect) {
        _uiState.update {
            it.copy(
                photoEffect = effect,
                lastExportedFilePath = null,
            )
        }
    }

    fun setPhotoEffectIntensity(intensity: Float) {
        _uiState.update {
            it.copy(
                photoEffectIntensity = intensity.coerceIn(0f, 1f),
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

    fun setExportMode(mode: StoryExportMode) {
        _uiState.update {
            it.copy(
                exportMode = mode,
                lastExportedFilePath = null,
            )
        }
    }

    fun setCardOnlyBackdrop(backdrop: CardOnlyBackdrop) {
        _uiState.update {
            it.copy(
                cardOnlyBackdrop = backdrop,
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
                        lines = cachedSyncedLines,
                        clipStartMs = state.clipStartMs,
                        clipDurationMs = state.clipDurationMs,
                        syncOffsetMs = state.lyricSyncOffsetMs,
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
        val needsTrackLoad = currentPlayingTrack?.id != track.id

        if (!needsTrackLoad) {
            playbackController.seekTo(state.clipStartMs)
            if (!playbackController.state.value.isPlaying) {
                playbackController.togglePlayPause()
            }
            val playerDur = playbackController.state.value.durationMs
            if (playerDur > 0L && state.resolvedDurationMs <= 0L) {
                _uiState.update { it.copy(resolvedDurationMs = playerDur, isResolvingDuration = false) }
            }
        } else {
            playbackController.playTrack(track, listOf(track))
        }

        _uiState.update { it.copy(isPreviewPlayingAudio = true) }

        // Keep audio playback cleanly locked inside [clipStartMs, clipStartMs + clipDurationMs]
        // and auto-loop seamlessly so lyrics and song stay 1:1 synced during preview!
        previewTimerJob = viewModelScope.launch {
            if (needsTrackLoad) {
                // Wait up to 8s for Media3 to prepare the track before seeking to clipStartMs
                var waitedMs = 0L
                while (waitedMs < 8_000L && _uiState.value.isPreviewPlayingAudio) {
                    val ps = playbackController.state.value
                    if (ps.currentTrack?.id == track.id && (ps.isPlaying || ps.durationMs > 0L)) {
                        if (ps.durationMs > 0L && _uiState.value.resolvedDurationMs <= 0L) {
                            _uiState.update { it.copy(resolvedDurationMs = ps.durationMs, isResolvingDuration = false) }
                        }
                        val targetStart = _uiState.value.clipStartMs
                        if (targetStart > 0L) {
                            playbackController.seekTo(targetStart)
                        }
                        break
                    }
                    delay(120L)
                    waitedMs += 120L
                }
            }

            var lastLoopSeekAtMs = 0L
            while (_uiState.value.isPreviewPlayingAudio) {
                delay(80L)
                val curState = _uiState.value
                val ps = playbackController.state.value
                if (ps.currentTrack?.id != track.id) {
                    _uiState.update { it.copy(isPreviewPlayingAudio = false) }
                    break
                }
                if (ps.durationMs > 0L && curState.resolvedDurationMs <= 0L) {
                    _uiState.update { it.copy(resolvedDurationMs = ps.durationMs, isResolvingDuration = false) }
                }
                val clipStart = curState.clipStartMs
                val clipEnd = clipStart + curState.clipDurationMs
                val now = android.os.SystemClock.elapsedRealtime()
                if (ps.isPlaying && ps.positionMs >= clipEnd - 90L && (now - lastLoopSeekAtMs) > 900L) {
                    playbackController.seekTo(clipStart)
                    lastLoopSeekAtMs = now
                }
            }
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

        // For Instagram Story in Full Story mode without custom photo/lyrics, keep canvas clean
        val cleanIgAudioMode = state.exportMode == StoryExportMode.FULL_STORY &&
            target == StoryShareTarget.INSTAGRAM_STORY &&
            state.customBackgroundUri.isNullOrBlank() &&
            !state.showLyrics

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.03f,
                    exportStageLabel = if (state.exportMode == StoryExportMode.CARD_AUDIO_ONLY) {
                        "Preparing Song Card + Audio…"
                    } else {
                        "Starting Story Studio export…"
                    },
                    exportErrorMessage = null,
                    activeShareTarget = target,
                )
            }
            try {
                val existingFile = if (!cleanIgAudioMode) {
                    state.lastExportedFilePath?.let { java.io.File(it) }
                } else {
                    null
                }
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
                        photoEffect = state.photoEffect,
                        photoEffectIntensity = state.photoEffectIntensity,
                        exportMode = state.exportMode,
                        cardOnlyBackdrop = state.cardOnlyBackdrop,
                        cleanAudioOnlyCanvas = cleanIgAudioMode,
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
                        lastExportedFilePath = if (!cleanIgAudioMode) videoFile.absolutePath else null,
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

    fun saveCardPngAndAudioClip(onMessage: (String) -> Unit) {
        val state = _uiState.value
        val track = state.track ?: return
        if (state.isExporting) return

        stopAudioPreview()
        exportJob?.cancel()

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.05f,
                    exportStageLabel = "Preparing Transparent Card PNG + Audio…",
                    exportErrorMessage = null,
                )
            }
            try {
                val (pngSaved, audioSaved) = storyVideoExporter.exportTransparentCardPngAndAudio(
                    track = track,
                    clipStartMs = state.clipStartMs,
                    clipDurationSec = state.clipDurationSec,
                    backdropTheme = state.backdropTheme,
                    cardStyle = state.cardStyle,
                    onProgress = { p, label ->
                        _uiState.update { it.copy(exportProgress = p, exportStageLabel = label) }
                    },
                )
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                    )
                }
                val msg = when {
                    pngSaved && audioSaved -> "Saved Transparent Card PNG (Pictures) + Audio Clip (Music)!"
                    pngSaved -> "Saved Transparent Card PNG to Pictures/JH Music Cards!"
                    audioSaved -> "Saved Trimmed Audio Clip to Music/JH Music Clips!"
                    else -> "Could not save Card PNG & Audio clip"
                }
                onMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Transparent Card PNG + Audio export failed", e)
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not save Card PNG & Audio"
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        exportErrorMessage = msg,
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
        syncOffsetMs: Long = 0L,
    ): List<StoryTimedLine> {
        if (lines.isEmpty()) return emptyList()
        val clipEndMs = clipStartMs + clipDurationMs
        val shifted = lines.mapNotNull { line ->
            val text = line.text.trim()
            if (text.isBlank()) null else (line.timestampMs + syncOffsetMs) to text
        }
        if (shifted.isEmpty()) return emptyList()

        val result = mutableListOf<StoryTimedLine>()

        // Include the currently-being-sung line that started just before clipStartMs so the
        // beginning of the clip never goes blank or skips ahead to the next line!
        val carryOverIdx = shifted.indexOfLast { it.first < clipStartMs }
        val inWindow = shifted.filter { it.first in clipStartMs..(clipEndMs - 250L) }
        if (carryOverIdx >= 0) {
            val (carryTime, carryText) = shifted[carryOverIdx]
            val firstInWindowTime = inWindow.firstOrNull()?.first ?: clipEndMs
            if ((clipStartMs - carryTime) <= 9_000L && (firstInWindowTime - clipStartMs) >= 350L) {
                result += StoryTimedLine(offsetMs = 0L, text = carryText)
            }
        }

        inWindow.forEach { (ts, text) ->
            result += StoryTimedLine(
                offsetMs = (ts - clipStartMs).coerceIn(0L, (clipDurationMs - 400L).coerceAtLeast(0L)),
                text = text,
            )
        }

        if (result.isNotEmpty()) {
            return result.sortedBy { it.offsetMs }
        }

        // Fallback when the trimmed section is purely instrumental with zero lines inside window
        val startIdx = carryOverIdx.coerceAtLeast(0)
        val count = if (clipDurationMs >= 25_000L) 8 else 5
        val slice = shifted.drop(startIdx).map { it.second }.take(count)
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
        resolveDurationJob?.cancel()
        isrcSearchJob?.cancel()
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
