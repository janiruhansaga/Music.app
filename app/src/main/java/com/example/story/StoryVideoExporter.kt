package com.example.story

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.data.remote.NewPipeStreamExtractor
import com.example.data.remote.OkHttpNewPipeDownloader
import com.example.domain.model.Track
import com.example.util.ArtworkUrlNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

private const val TAG = "StoryVideoExporter"
private const val VIDEO_FPS = 18
private const val VIDEO_BITRATE = 2_400_000
private const val AUDIO_AAC_BITRATE = 128_000
private const val RANGE_CHUNK_BYTES = 1_048_576L // 1 MB YouTube-unthrottled Range chunks
private const val MAX_AUDIO_DOWNLOAD_BYTES = 18L * 1024L * 1024L
private val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0x00)

/**
 * Fast, deadlock-free 9:16 vertical MP4 exporter (`540x960` H.264 + guaranteed interleaved AAC-LC audio)
 * built for WhatsApp Status, Instagram Stories, and Gallery saving.
 */
@Singleton
class StoryVideoExporter @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val streamExtractor: NewPipeStreamExtractor,
    private val okHttpClient: OkHttpClient,
) {

    private val fastDownloadClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Resolves the real audio duration in milliseconds for tracks whose Search/Home metadata
     * had `durationMs == 0`, so the Clip Trimmer always knows the true song length.
     */
    suspend fun resolveRealDurationMs(track: Track): Long = withContext(Dispatchers.IO) {
        if (track.durationMs > 0L) return@withContext track.durationMs

        // 1) Local audio file: read via MediaMetadataRetriever
        if (track.isLocal && !track.localUri.isNullOrBlank()) {
            val retriever = MediaMetadataRetriever()
            val dur = runCatching {
                retriever.setDataSource(appContext, Uri.parse(track.localUri))
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
            runCatching { retriever.release() }
            if (dur > 0L) return@withContext dur
        }

        // 2) Already cached audio file in cacheDir/stories/
        val safeId = track.id.replace(Regex("[^a-zA-Z0-9_-]"), "")
        val storiesDir = File(appContext.cacheDir, "stories")
        val cachedFile = storiesDir.listFiles { f ->
            f.name.startsWith("audio_cache_${safeId}.") && f.length() > 16_384L
        }?.firstOrNull()
        if (cachedFile != null) {
            val cachedDur = readAudioDurationMs(cachedFile)
            if (cachedDur > 0L) return@withContext cachedDur
        }

        // 3) Lightweight NewPipe metadata probe via YouTube stream extractor
        runCatching {
            val watchUrl = "https://www.youtube.com/watch?v=${track.id}"
            val ext = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor(watchUrl)
            ext.fetchPage()
            val sec = ext.length
            if (sec > 0L) sec * 1000L else 0L
        }.getOrDefault(0L)
    }

    suspend fun exportStoryMp4(
        track: Track,
        clipStartMs: Long,
        clipDurationSec: Int,
        backdropTheme: StoryBackdropTheme,
        cardStyle: StoryCardStyle,
        transform: StoryTransform,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        customBackgroundUri: String?,
        photoEffect: StoryPhotoEffect = StoryPhotoEffect.ORIGINAL,
        photoEffectIntensity: Float = 0.85f,
        exportMode: StoryExportMode = StoryExportMode.FULL_STORY,
        cardOnlyBackdrop: CardOnlyBackdrop = CardOnlyBackdrop.PURE_BLACK,
        cleanAudioOnlyCanvas: Boolean = false,
        onProgress: (progress: Float, stageLabel: String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val storiesDir = File(appContext.cacheDir, "stories").apply { mkdirs() }
        // Keep only the 3 newest rendered MP4s
        storiesDir.listFiles { f -> f.name.startsWith("JH_Story_") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { runCatching { it.delete() } }

        onProgress(0.05f, "Loading artwork…")
        val artworkBitmap = loadArtworkBitmap(track.thumbnailUrl)
        val blurredArtworkBitmap = artworkBitmap?.let { createFastSoftBlur(it) }
        val customBgBitmap = if (cleanAudioOnlyCanvas) null else customBackgroundUri?.let { loadUserBackgroundBitmap(it) }

        var tempLocalCopy: File? = null
        var tempTranscodedAac: File? = null

        try {
            coroutineContext.ensureActive()
            onProgress(0.10f, "Fetching song audio…")

            val sourceAudioFile: File = if (track.isLocal && !track.localUri.isNullOrBlank()) {
                copyContentUriToTemp(Uri.parse(track.localUri), storiesDir)?.also {
                    tempLocalCopy = it
                } ?: throw IllegalStateException("Could not read local audio file for this song.")
            } else {
                downloadOrReuseOnlineAudio(
                    videoId = track.id,
                    dir = storiesDir,
                    onDownloadFraction = { dlFrac ->
                        val p = 0.10f + dlFrac * 0.24f
                        onProgress(p.coerceIn(0.10f, 0.34f), "Fetching song audio (${(dlFrac * 100).toInt()}%)…")
                    },
                ) ?: throw IllegalStateException("Could not download song audio. Please check your connection and try again.")
            }

            coroutineContext.ensureActive()
            onProgress(0.36f, "Preparing WhatsApp/IG AAC audio…")

            val clipDurationMs = clipDurationSec * 1000L
            val realAudioDurationMs = readAudioDurationMs(sourceAudioFile)
            val safeClipStartMs = if (realAudioDurationMs > 0L) {
                val maxStart = (realAudioDurationMs - clipDurationMs).coerceAtLeast(0L)
                clipStartMs.coerceIn(0L, maxStart)
            } else {
                clipStartMs.coerceAtLeast(0L)
            }
            val actualClipDurationMs = if (realAudioDurationMs in 1_500L until clipDurationMs) {
                realAudioDurationMs
            } else {
                clipDurationMs
            }
            val clipStartUs = safeClipStartMs * 1000L
            val clipDurationUs = actualClipDurationMs * 1000L

            // Always prepare a guaranteed WhatsApp/Instagram-compatible AAC-LC audio slice!
            // If direct M4A AAC-LC is clean & standard (44.1/48kHz stereo/mono with valid csd-0),
            // we can mux directly; otherwise we transcode cleanly to standard AAC-LC 128kbps.
            val directAacOk = isWhatsAppSafeAac(sourceAudioFile)
            val readyAudioFile: File
            val audioStartUsForMux: Long

            if (directAacOk) {
                readyAudioFile = sourceAudioFile
                audioStartUsForMux = clipStartUs
            } else {
                onProgress(0.40f, "Converting song audio to AAC…")
                val transcoded = transcodeAudioSliceToAacM4a(
                    inputFile = sourceAudioFile,
                    startUs = clipStartUs,
                    durationUs = clipDurationUs,
                    outputDir = storiesDir,
                ) ?: if (clipStartUs > 0L) {
                    // Fallback: retry from 0s if seek landed past EOF
                    transcodeAudioSliceToAacM4a(
                        inputFile = sourceAudioFile,
                        startUs = 0L,
                        durationUs = clipDurationUs,
                        outputDir = storiesDir,
                    )
                } else {
                    null
                }

                if (transcoded != null && transcoded.exists() && transcoded.length() > 1024L) {
                    tempTranscodedAac = transcoded
                    readyAudioFile = transcoded
                    audioStartUsForMux = 0L
                } else {
                    throw IllegalStateException("Audio conversion failed for this track. Please try another clip or song.")
                }
            }

            coroutineContext.ensureActive()
            onProgress(0.46f, "Rendering Story video…")

            val safeName = track.title.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "story" }
            val isCardOnly = exportMode == StoryExportMode.CARD_AUDIO_ONLY
            val outFile = File(
                storiesDir,
                if (isCardOnly) "JH_Story_Card_${safeName}_${System.currentTimeMillis()}.mp4"
                else "JH_Story_${safeName}_${System.currentTimeMillis()}.mp4",
            )
            if (outFile.exists()) outFile.delete()

            val (frameW, frameH) = if (isCardOnly) {
                StoryCanvasRenderer.cardOnlyDimensionsFor(cardStyle)
            } else {
                StoryCanvasRenderer.VIDEO_WIDTH to StoryCanvasRenderer.VIDEO_HEIGHT
            }
            val backdropBmp = if (isCardOnly) {
                StoryCanvasRenderer.createSolidBackdropBitmap(1, 1, cardOnlyBackdrop.argb)
            } else {
                StoryCanvasRenderer.createBackdropBitmap(
                    width = frameW,
                    height = frameH,
                    backdropTheme = backdropTheme,
                    blurredArtworkBitmap = blurredArtworkBitmap,
                    customBackgroundBitmap = customBgBitmap,
                    photoTransform = transform,
                    photoEffect = photoEffect,
                    photoEffectIntensity = photoEffectIntensity,
                )
            }
            val renderSession = StoryCanvasRenderer.RenderSession(
                width = frameW,
                height = frameH,
                backdropBitmap = backdropBmp,
                artworkBitmap = artworkBitmap,
                accentColor = backdropTheme.accentArgb,
                trackTitle = track.title,
                trackArtist = track.artist,
            )

            try {
                val audioSamplesWritten = encodeVideoAndMuxAudioInterleaved(
                    outFile = outFile,
                    renderSession = renderSession,
                    clipDurationMs = actualClipDurationMs,
                    audioFile = readyAudioFile,
                    audioStartUs = audioStartUsForMux,
                    cardStyle = cardStyle,
                    transform = transform,
                    cardOnlyMode = isCardOnly,
                    showLyrics = if (isCardOnly || cleanAudioOnlyCanvas) false else showLyrics,
                    lyricAnimation = lyricAnimation,
                    lyricLines = lyricLines,
                    onFrameProgress = { frac ->
                        val scaled = 0.46f + frac * 0.50f
                        onProgress(
                            scaled.coerceIn(0.46f, 0.96f),
                            if (isCardOnly) "Rendering Song Card (${(frac * 100).toInt()}%)…"
                            else "Rendering Story (${(frac * 100).toInt()}%)…",
                        )
                    },
                )

                // If direct M4A mux produced 0 audio samples (rare broken YouTube M4A index),
                // force-transcode to clean AAC-LC and re-mux once so WhatsApp NEVER sees "No audio available"!
                if (audioSamplesWritten < 5 && directAacOk) {
                    Log.w(TAG, "Direct M4A mux wrote $audioSamplesWritten audio samples — retrying with clean AAC transcode")
                    runCatching { outFile.delete() }
                    onProgress(0.55f, "Re-encoding clean AAC audio…")
                    val transcodedRetry = transcodeAudioSliceToAacM4a(
                        inputFile = sourceAudioFile,
                        startUs = clipStartUs,
                        durationUs = clipDurationUs,
                        outputDir = storiesDir,
                    ) ?: transcodeAudioSliceToAacM4a(
                        inputFile = sourceAudioFile,
                        startUs = 0L,
                        durationUs = clipDurationUs,
                        outputDir = storiesDir,
                    )
                    if (transcodedRetry == null) {
                        throw IllegalStateException("Could not attach audio to this story clip.")
                    }
                    tempTranscodedAac = transcodedRetry
                    val retryCount = encodeVideoAndMuxAudioInterleaved(
                        outFile = outFile,
                        renderSession = renderSession,
                        clipDurationMs = actualClipDurationMs,
                        audioFile = transcodedRetry,
                        audioStartUs = 0L,
                        cardStyle = cardStyle,
                        transform = transform,
                        cardOnlyMode = isCardOnly,
                        showLyrics = if (isCardOnly || cleanAudioOnlyCanvas) false else showLyrics,
                        lyricAnimation = lyricAnimation,
                        lyricLines = lyricLines,
                        onFrameProgress = { frac ->
                            val scaled = 0.60f + frac * 0.36f
                            onProgress(scaled.coerceIn(0.60f, 0.96f), "Finalizing (${(frac * 100).toInt()}%)…")
                        },
                    )
                    if (retryCount < 5) {
                        throw IllegalStateException("No audio samples could be written for this clip. Please try again.")
                    }
                } else if (audioSamplesWritten < 5) {
                    throw IllegalStateException("No audio samples could be written for this clip. Please try again.")
                }
            } finally {
                renderSession.recycle()
            }

            if (!outFile.exists() || outFile.length() < 8_192L) {
                throw IllegalStateException("Story video encoding failed. Please try again.")
            }

            onProgress(1f, "Story ready!")
            outFile
        } catch (e: CancellationException) {
            throw e
        } finally {
            runCatching { tempLocalCopy?.delete() }
            runCatching { tempTranscodedAac?.delete() }
            runCatching { blurredArtworkBitmap?.recycle() }
            runCatching { customBgBitmap?.recycle() }
            runCatching { artworkBitmap?.recycle() }
        }
    }

    /**
     * Exports a crystal-clear **Transparent Song Card PNG** (Pictures/JH Music Cards) AND the
     * exact **trimmed AAC audio clip (.m4a)** (Music/JH Music Clips) so creators can drop ONLY
     * the song card + audio onto any photo or video in Instagram, WhatsApp, or CapCut!
     */
    suspend fun exportTransparentCardPngAndAudio(
        track: Track,
        clipStartMs: Long,
        clipDurationSec: Int,
        backdropTheme: StoryBackdropTheme,
        cardStyle: StoryCardStyle,
        onProgress: (progress: Float, stageLabel: String) -> Unit,
    ): Pair<Boolean, Boolean> = withContext(Dispatchers.IO) {
        val storiesDir = File(appContext.cacheDir, "stories").apply { mkdirs() }
        var tempLocalCopy: File? = null
        var tempAudioOut: File? = null
        var artworkBitmap: Bitmap? = null
        var cardPngBitmap: Bitmap? = null

        try {
            onProgress(0.10f, "Creating transparent Song Card PNG…")
            artworkBitmap = loadArtworkBitmap(track.thumbnailUrl)
            val renderedPng = StoryCanvasRenderer.renderTransparentCardPngBitmap(
                artworkBitmap = artworkBitmap,
                accentColor = backdropTheme.accentArgb,
                trackTitle = track.title,
                trackArtist = track.artist,
                cardStyle = cardStyle,
            )
            cardPngBitmap = renderedPng
            val pngSaved = savePngBitmapToGallery(appContext, renderedPng, track.title)

            coroutineContext.ensureActive()
            onProgress(0.35f, "Fetching song audio clip…")
            val sourceAudioFile: File = if (track.isLocal && !track.localUri.isNullOrBlank()) {
                copyContentUriToTemp(Uri.parse(track.localUri), storiesDir)?.also { tempLocalCopy = it }
                    ?: throw IllegalStateException("Could not read local audio file.")
            } else {
                downloadOrReuseOnlineAudio(
                    videoId = track.id,
                    dir = storiesDir,
                    onDownloadFraction = { f ->
                        onProgress((0.35f + f * 0.30f).coerceIn(0.35f, 0.65f), "Fetching song audio (${(f * 100).toInt()}%)…")
                    },
                ) ?: throw IllegalStateException("Could not download song audio.")
            }

            coroutineContext.ensureActive()
            onProgress(0.70f, "Trimming AAC audio clip…")
            val clipDurationMs = clipDurationSec * 1000L
            val realDurMs = readAudioDurationMs(sourceAudioFile)
            val safeStartMs = if (realDurMs > 0L) {
                clipStartMs.coerceIn(0L, (realDurMs - clipDurationMs).coerceAtLeast(0L))
            } else {
                clipStartMs.coerceAtLeast(0L)
            }
            val actualClipMs = if (realDurMs in 1_500L until clipDurationMs) realDurMs else clipDurationMs

            val trimmedAudio = transcodeAudioSliceToAacM4a(
                inputFile = sourceAudioFile,
                startUs = safeStartMs * 1000L,
                durationUs = actualClipMs * 1000L,
                outputDir = storiesDir,
            ) ?: if (safeStartMs > 0L) {
                transcodeAudioSliceToAacM4a(
                    inputFile = sourceAudioFile,
                    startUs = 0L,
                    durationUs = actualClipMs * 1000L,
                    outputDir = storiesDir,
                )
            } else {
                null
            }
            tempAudioOut = trimmedAudio

            onProgress(0.90f, "Saving audio clip to Music…")
            val audioSaved = if (trimmedAudio != null && trimmedAudio.exists()) {
                saveAudioClipToMusic(appContext, trimmedAudio, track.title)
            } else {
                false
            }
            onProgress(1f, "Saved!")
            pngSaved to audioSaved
        } finally {
            runCatching { tempLocalCopy?.delete() }
            runCatching { tempAudioOut?.delete() }
            runCatching { cardPngBitmap?.recycle() }
            runCatching { artworkBitmap?.recycle() }
        }
    }

    /**
     * Encodes H.264 video AND interleaves AAC audio samples in lockstep with video timestamps.
     * Interleaved video+audio with strictly monotonic PTS and sanitized flags guarantees full
     * compatibility with WhatsApp Status and Instagram Stories (never "No audio available").
     *
     * @return Number of audio samples successfully written to the MP4.
     */
    private suspend fun encodeVideoAndMuxAudioInterleaved(
        outFile: File,
        renderSession: StoryCanvasRenderer.RenderSession,
        clipDurationMs: Long,
        audioFile: File,
        audioStartUs: Long,
        cardStyle: StoryCardStyle,
        transform: StoryTransform,
        cardOnlyMode: Boolean,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        onFrameProgress: (Float) -> Unit,
    ): Int {
        val width = renderSession.width
        val height = renderSession.height
        val totalFrames = ((clipDurationMs / 1000.0) * VIDEO_FPS).toInt().coerceAtLeast(VIDEO_FPS)
        val frameDurationUs = 1_000_000L / VIDEO_FPS
        val clipDurationUs = clipDurationMs * 1000L

        val audioExtractor = MediaExtractor()
        var audioFormat: MediaFormat? = null
        try {
            audioExtractor.setDataSource(audioFile.absolutePath)
            var foundTrack = -1
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    foundTrack = i
                    audioFormat = fmt
                    break
                }
            }
            if (foundTrack >= 0) {
                audioExtractor.selectTrack(foundTrack)
                if (audioStartUs > 0L) {
                    // Seek to previous sync frame and advance up to exact audioStartUs so exported
                    // MP4 audio never starts 2-5 seconds early/late relative to synced lyrics!
                    audioExtractor.seekTo(audioStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    var skipped = 0
                    while (skipped < 2_500) {
                        val t = audioExtractor.sampleTime
                        if (t < 0L || t >= audioStartUs - 20_000L) break
                        if (!audioExtractor.advance()) break
                        skipped++
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio extractor setup failed: ${e.message}")
            runCatching { audioExtractor.release() }
            return 0
        }

        val resolvedAudioFormat = audioFormat
        if (resolvedAudioFormat == null) {
            runCatching { audioExtractor.release() }
            return 0
        }

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var inputSurface: android.view.Surface? = null
        var muxerStarted = false
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var audioSamplesWritten = 0

        val audioSampleBuf = ByteBuffer.allocate(256 * 1024)
        val audioInfo = MediaCodec.BufferInfo()
        var firstAudioPtsUs = -1L
        var lastWrittenAudioPtsUs = -1L
        var audioReachedEnd = false

        fun writeAudioUpTo(targetPtsUs: Long) {
            if (!muxerStarted || audioTrackIndex < 0 || audioReachedEnd) return
            while (true) {
                val sampleSize = audioExtractor.readSampleData(audioSampleBuf, 0)
                if (sampleSize < 0) {
                    audioReachedEnd = true
                    break
                }
                val rawPtsUs = audioExtractor.sampleTime
                if (rawPtsUs < 0L) {
                    audioReachedEnd = true
                    break
                }
                if (firstAudioPtsUs < 0L) firstAudioPtsUs = rawPtsUs
                var shiftedPtsUs = (rawPtsUs - firstAudioPtsUs).coerceAtLeast(0L)
                if (shiftedPtsUs > clipDurationUs) {
                    audioReachedEnd = true
                    break
                }
                if (lastWrittenAudioPtsUs >= 0L && shiftedPtsUs <= lastWrittenAudioPtsUs) {
                    shiftedPtsUs = lastWrittenAudioPtsUs + 1_000L
                }

                audioSampleBuf.position(0)
                audioSampleBuf.limit(sampleSize)
                audioInfo.offset = 0
                audioInfo.size = sampleSize
                audioInfo.presentationTimeUs = shiftedPtsUs
                // Sanitize MediaExtractor flags -> MediaCodec flags (never pass raw PARTIAL_FRAME as EOS!)
                audioInfo.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(audioTrackIndex, audioSampleBuf, audioInfo)
                lastWrittenAudioPtsUs = shiftedPtsUs
                audioSamplesWritten++
                audioExtractor.advance()

                if (shiftedPtsUs >= targetPtsUs) break
            }
        }

        try {
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var encodedVideoFrames = 0L

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                var tryAgainCount = 0
                while (true) {
                    val outputIndex = encoder.dequeueOutputBuffer(
                        bufferInfo,
                        if (endOfStream) 10_000L else 0L,
                    )
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            tryAgainCount++
                            if (tryAgainCount > 80) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            tryAgainCount = 0
                            if (!muxerStarted) {
                                videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                                audioTrackIndex = runCatching { muxer.addTrack(resolvedAudioFormat) }.getOrDefault(-1)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outputIndex >= 0 -> {
                            tryAgainCount = 0
                            val encodedData = encoder.getOutputBuffer(outputIndex)
                            if (encodedData != null) {
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                    bufferInfo.size = 0
                                }
                                if (bufferInfo.size > 0 && muxerStarted && videoTrackIndex >= 0) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                    val videoPtsUs = (encodedVideoFrames * 1_000_000L) / VIDEO_FPS
                                    bufferInfo.presentationTimeUs = videoPtsUs
                                    encodedVideoFrames++
                                    muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                                    // Interleave AAC audio right alongside video timestamps!
                                    writeAudioUpTo(videoPtsUs + 60_000L)
                                }
                            }
                            encoder.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            for (frameIdx in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val elapsedMs = (frameIdx * 1000L) / VIDEO_FPS

                val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { inputSurface.lockHardwareCanvas() }.getOrElse { inputSurface.lockCanvas(null) }
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    if (cardOnlyMode) {
                        StoryCanvasRenderer.renderCardOnlyFrame(
                            canvas = canvas,
                            session = renderSession,
                            elapsedMs = elapsedMs,
                            cardStyle = cardStyle,
                        )
                    } else {
                        StoryCanvasRenderer.renderFrame(
                            canvas = canvas,
                            session = renderSession,
                            elapsedMs = elapsedMs,
                            clipDurationMs = clipDurationMs,
                            cardStyle = cardStyle,
                            transform = transform,
                            showLyrics = showLyrics,
                            lyricAnimation = lyricAnimation,
                            lyricLines = lyricLines,
                        )
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
                if (frameIdx % 6 == 0 || frameIdx == totalFrames - 1) {
                    onFrameProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)
            // Flush any remaining audio frames up to clipDurationUs
            writeAudioUpTo(clipDurationUs)
        } finally {
            runCatching { audioExtractor.release() }
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }

        return audioSamplesWritten
    }

    private fun readAudioDurationMs(file: File): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/") && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    val durUs = fmt.getLong(MediaFormat.KEY_DURATION)
                    if (durUs > 0L) return durUs / 1000L
                }
            }
            0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Checks whether the audio file is clean standard AAC-LC (`audio/mp4a-latm` with `csd-0`
     * and standard 44.1kHz/48kHz 1-2 channels) that WhatsApp & Instagram accept directly without
     * re-encoding. Non-standard / HE-AAC / WebM-Opus / MP3 files return `false` and are cleanly
     * transcoded to standard AAC-LC!
     */
    private fun isWhatsAppSafeAac(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
                    val hasCsd0 = fmt.containsKey("csd-0")
                    val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else 0
                    val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else 0
                    val profile = if (fmt.containsKey(MediaFormat.KEY_AAC_PROFILE)) {
                        fmt.getInteger(MediaFormat.KEY_AAC_PROFILE)
                    } else {
                        MediaCodecInfo.CodecProfileLevel.AACObjectLC
                    }
                    if (hasCsd0 && sr in 22_050..48_000 && ch in 1..2 &&
                        profile == MediaCodecInfo.CodecProfileLevel.AACObjectLC
                    ) {
                        return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Deadlock-free state-machine audio transcoder for WebM/Opus, MP3, FLAC, HE-AAC -> clean AAC-LC M4A.
     */
    private suspend fun transcodeAudioSliceToAacM4a(
        inputFile: File,
        startUs: Long,
        durationUs: Long,
        outputDir: File,
    ): File? {
        val outFile = File(outputDir, "tmp_aac_${System.currentTimeMillis()}.m4a")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFormat == null) return null

            extractor.selectTrack(audioTrackIdx)
            if (startUs > 0L) {
                // Seek to previous sync frame so decoded PCM can be trimmed precisely at startUs
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(22_050, 48_000)
            } else {
                44_100
            }
            val channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else {
                2
            }

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_AAC_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrackIdx = -1
            var writtenAacFrames = 0

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val pcmQueue = ArrayDeque<ByteArray>()
            var currentPcmChunk: ByteArray? = null
            var currentPcmOffset = 0

            var inputDone = false
            var decoderDone = false
            var encoderEosSent = false
            var encoderDone = false
            var firstInputPtsUs = -1L
            var totalPcmSamplesPerChannel = 0L
            var lastMuxedPtsUs = -1L
            val deadlineMs = System.currentTimeMillis() + 20_000L

            while (!encoderDone) {
                coroutineContext.ensureActive()
                if (System.currentTimeMillis() > deadlineMs) {
                    Log.w(TAG, "Audio AAC transcode hit safety timeout; using encoded frames ($writtenAacFrames)")
                    break
                }

                // 1) Feed extractor -> decoder with real media PTS so we can trim precisely at startUs
                if (!inputDone && pcmQueue.size < 8) {
                    val inIdx = decoder.dequeueInputBuffer(2_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val pts = extractor.sampleTime
                        if (sampleSize < 0 || pts < 0L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if (firstInputPtsUs < 0L) firstInputPtsUs = pts
                            val targetEndUs = max(startUs, firstInputPtsUs) + durationUs + 300_000L
                            if (pts > targetEndUs) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                // 2) Drain decoder PCM -> non-blocking pcmQueue, discarding pre-startUs lead-in samples
                if (!decoderDone && pcmQueue.size < 12) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 2_000L)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)
                        val decodedPtsUs = decInfo.presentationTimeUs
                        val inTargetSlice = startUs <= 0L ||
                            (decodedPtsUs >= startUs - 15_000L && decodedPtsUs <= startUs + durationUs + 120_000L)
                        if (pcmBuf != null && decInfo.size > 0 && inTargetSlice) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            val copy = ByteArray(decInfo.size)
                            pcmBuf.get(copy)
                            pcmQueue.addLast(copy)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }

                // 3) Feed pcmQueue -> encoder
                if (!encoderEosSent) {
                    if (currentPcmChunk == null && pcmQueue.isNotEmpty()) {
                        currentPcmChunk = pcmQueue.removeFirst()
                        currentPcmOffset = 0
                    }
                    val activeChunk = currentPcmChunk
                    if (activeChunk != null) {
                        val encInIdx = encoder.dequeueInputBuffer(2_000L)
                        if (encInIdx >= 0) {
                            val encBuf = encoder.getInputBuffer(encInIdx)!!
                            encBuf.clear()
                            val chunkLen = min(encBuf.remaining(), activeChunk.size - currentPcmOffset)
                            encBuf.put(activeChunk, currentPcmOffset, chunkLen)
                            val ptsUs = (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate
                            totalPcmSamplesPerChannel += chunkLen / (2 * channelCount)
                            encoder.queueInputBuffer(encInIdx, 0, chunkLen, ptsUs, 0)
                            currentPcmOffset += chunkLen
                            if (currentPcmOffset >= activeChunk.size) {
                                currentPcmChunk = null
                                currentPcmOffset = 0
                            }
                        }
                    } else if (decoderDone) {
                        val encInIdx = encoder.dequeueInputBuffer(2_000L)
                        if (encInIdx >= 0) {
                            encoder.queueInputBuffer(
                                encInIdx,
                                0,
                                0,
                                (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            encoderEosSent = true
                        }
                    }
                }

                // 4) ALWAYS drain encoder AAC -> muxer
                var drainCount = 0
                while (drainCount < 16) {
                    drainCount++
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 2_000L)
                    when {
                        encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxTrackIdx = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val aacBuf = encoder.getOutputBuffer(encOutIdx)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                encInfo.size = 0
                            }
                            if (aacBuf != null && encInfo.size > 0 && muxerStarted && muxTrackIdx >= 0) {
                                aacBuf.position(encInfo.offset)
                                aacBuf.limit(encInfo.offset + encInfo.size)
                                if (lastMuxedPtsUs >= 0L && encInfo.presentationTimeUs <= lastMuxedPtsUs) {
                                    encInfo.presentationTimeUs = lastMuxedPtsUs + 1_000L
                                }
                                lastMuxedPtsUs = encInfo.presentationTimeUs
                                muxer.writeSampleData(muxTrackIdx, aacBuf, encInfo)
                                writtenAacFrames++
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            if (writtenAacFrames > 5 && outFile.exists() && outFile.length() > 1024L) outFile else null
        } catch (e: CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Audio AAC transcode failed: ${e.message}", e)
            runCatching { outFile.delete() }
            null
        } finally {
            runCatching { extractor.release() }
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    /**
     * Downloads the online audio stream reliably using JH Music's exact NewPipe/InnerTube headers
     * (`POST {0x78, 0}` + `&rn=` + `TE: trailers`), with automatic fallback to single-stream download
     * and cache invalidation retry if a YouTube CDN node rejects Range chunks.
     */
    private suspend fun downloadOrReuseOnlineAudio(
        videoId: String,
        dir: File,
        onDownloadFraction: (Float) -> Unit,
    ): File? {
        val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        dir.listFiles { f -> f.name.startsWith("audio_cache_${safeId}.") && f.length() > 16_384L }
            ?.firstOrNull()
            ?.let { cached ->
                if (readAudioDurationMs(cached) > 0L) {
                    onDownloadFraction(1f)
                    return cached
                } else {
                    runCatching { cached.delete() }
                }
            }

        dir.listFiles { f -> f.name.startsWith("audio_cache_") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(1)
            ?.forEach { runCatching { it.delete() } }

        // Attempt 1: current extracted stream; Attempt 2: invalidate & re-extract if Attempt 1 fails
        for (attempt in 0..1) {
            if (attempt == 1) {
                streamExtractor.invalidateCache(videoId)
            }
            val downloadedFile = runCatching {
                val stream = streamExtractor.extractBestAudioStream(videoId)
                val ext = if (stream.mimeType.contains("webm", ignoreCase = true)) "webm" else "m4a"
                val finalFile = File(dir, "audio_cache_${safeId}.$ext")

                // Try fast 1MB chunked download first; if that fails, fallback to direct single request
                downloadStreamWithRangeChunks(stream, dir, safeId, ext, onDownloadFraction)
                    ?: downloadStreamDirect(stream, dir, safeId, ext, onDownloadFraction)
                    ?.let { file ->
                        if (finalFile.exists()) finalFile.delete()
                        if (file.renameTo(finalFile)) finalFile else file
                    }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "Audio download attempt ${attempt + 1} failed for $videoId: ${err.message}")
            }.getOrNull()

            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 8_192L) {
                return downloadedFile
            }
        }
        return null
    }

    private suspend fun downloadStreamWithRangeChunks(
        stream: com.example.domain.model.StreamAudioResult,
        dir: File,
        safeId: String,
        ext: String,
        onDownloadFraction: (Float) -> Unit,
    ): File? {
        val tempFile = File(dir, "audio_dl_${safeId}_${System.currentTimeMillis()}.$ext")
        val finalFile = File(dir, "audio_cache_${safeId}.$ext")
        return try {
            val isVideoPlayback = runCatching {
                Uri.parse(stream.audioUrl).path?.startsWith("/videoplayback") == true
            }.getOrDefault(false)

            var totalBytesExpected = stream.contentLength.takeIf { it > 0L } ?: -1L
            var downloaded = 0L
            var requestIndex = 0

            FileOutputStream(tempFile).use { out ->
                while (downloaded < MAX_AUDIO_DOWNLOAD_BYTES) {
                    coroutineContext.ensureActive()
                    val chunkEnd = if (totalBytesExpected > 0L) {
                        min(downloaded + RANGE_CHUNK_BYTES - 1L, totalBytesExpected - 1L)
                    } else {
                        downloaded + RANGE_CHUNK_BYTES - 1L
                    }
                    if (totalBytesExpected > 0L && downloaded >= totalBytesExpected) break

                    val chunkUrl = if (isVideoPlayback && !stream.audioUrl.contains("&rn=")) {
                        "${stream.audioUrl}&rn=${requestIndex++}"
                    } else {
                        stream.audioUrl
                    }

                    val reqBuilder = Request.Builder()
                        .url(chunkUrl)
                        .header("Accept", "*/*")
                        .header("Accept-Encoding", "identity")
                        .header("Range", "bytes=$downloaded-$chunkEnd")
                        .header("User-Agent", stream.userAgent ?: OkHttpNewPipeDownloader.USER_AGENT)
                    if (isVideoPlayback) {
                        reqBuilder.header("TE", "trailers")
                    }
                    stream.extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
                    if (isVideoPlayback && stream.usePostMethod) {
                        reqBuilder.post(YOUTUBE_POST_BODY.toRequestBody(null))
                    } else {
                        reqBuilder.get()
                    }

                    var chunkBytesRead = 0L
                    var serverSentFullFile = false

                    fastDownloadClient.newCall(reqBuilder.build()).execute().use { response ->
                        if (response.code == 416) {
                            chunkBytesRead = 0L
                            return@use
                        }
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Audio stream HTTP ${response.code}")
                        }
                        val contentRange = response.header("Content-Range")
                        if (!contentRange.isNullOrBlank() && contentRange.contains("/")) {
                            val totalStr = contentRange.substringAfter("/").trim()
                            totalStr.toLongOrNull()?.let { if (it > 0L) totalBytesExpected = it }
                        } else if (response.code == 200) {
                            serverSentFullFile = true
                            response.header("Content-Length")?.toLongOrNull()?.let {
                                if (it > 0L) totalBytesExpected = it
                            }
                        }

                        val body = response.body ?: throw IllegalStateException("Empty audio chunk")
                        val buf = ByteArray(32 * 1024)
                        body.byteStream().use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                chunkBytesRead += n
                                downloaded += n
                                if (totalBytesExpected > 0L) {
                                    onDownloadFraction((downloaded.toFloat() / totalBytesExpected.toFloat()).coerceIn(0f, 1f))
                                }
                                if (downloaded >= MAX_AUDIO_DOWNLOAD_BYTES) break
                            }
                        }
                    }

                    if (serverSentFullFile || chunkBytesRead == 0L) break
                    if (totalBytesExpected > 0L && downloaded >= totalBytesExpected) break
                    if (totalBytesExpected <= 0L && chunkBytesRead < RANGE_CHUNK_BYTES) break
                }
            }

            if (tempFile.exists() && tempFile.length() > 8_192L) {
                if (finalFile.exists()) finalFile.delete()
                if (tempFile.renameTo(finalFile)) finalFile else tempFile
            } else {
                runCatching { tempFile.delete() }
                null
            }
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Range-chunk download failed: ${e.message}")
            runCatching { tempFile.delete() }
            null
        }
    }

    private suspend fun downloadStreamDirect(
        stream: com.example.domain.model.StreamAudioResult,
        dir: File,
        safeId: String,
        ext: String,
        onDownloadFraction: (Float) -> Unit,
    ): File? {
        val tempFile = File(dir, "audio_direct_${safeId}_${System.currentTimeMillis()}.$ext")
        return try {
            val isVideoPlayback = runCatching {
                Uri.parse(stream.audioUrl).path?.startsWith("/videoplayback") == true
            }.getOrDefault(false)

            val url = if (isVideoPlayback && !stream.audioUrl.contains("&rn=")) {
                "${stream.audioUrl}&rn=0"
            } else {
                stream.audioUrl
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "*/*")
                .header("User-Agent", stream.userAgent ?: OkHttpNewPipeDownloader.USER_AGENT)
            if (isVideoPlayback) reqBuilder.header("TE", "trailers")
            stream.extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (isVideoPlayback && stream.usePostMethod) {
                reqBuilder.post(YOUTUBE_POST_BODY.toRequestBody(null))
            } else {
                reqBuilder.get()
            }

            fastDownloadClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val total = response.header("Content-Length")?.toLongOrNull()
                    ?: stream.contentLength.takeIf { it > 0L }
                    ?: -1L
                val body = response.body ?: return null
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                FileOutputStream(tempFile).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            if (total > 0L) {
                                onDownloadFraction((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                            if (downloaded >= MAX_AUDIO_DOWNLOAD_BYTES) break
                        }
                    }
                }
            }
            if (tempFile.exists() && tempFile.length() > 8_192L) tempFile else null
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Direct download fallback failed: ${e.message}")
            runCatching { tempFile.delete() }
            null
        }
    }

    private fun copyContentUriToTemp(uri: Uri, dir: File): File? {
        return runCatching {
            val target = File(dir, "tmp_local_${System.currentTimeMillis()}.audio")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { out ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            } ?: return null
            if (target.exists() && target.length() > 1024L) target else null
        }.getOrNull()
    }

    private suspend fun loadArtworkBitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val normalized = ArtworkUrlNormalizer.normalize(url, maxDimension = 512)
            val loader = ImageLoader(appContext)
            val request = ImageRequest.Builder(appContext)
                .data(normalized)
                .size(512, 512)
                .allowHardware(false)
                .build()
            val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
            result.drawable.toBitmap(512, 512, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    private fun loadUserBackgroundBitmap(uriString: String): Bitmap? {
        return runCatching {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 720 || bounds.outHeight / sampleSize > 1280) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun createFastSoftBlur(src: Bitmap): Bitmap {
        val tiny = Bitmap.createScaledBitmap(src, 22, 22, true)
        val soft = Bitmap.createScaledBitmap(tiny, 160, 160, true)
        if (tiny !== soft) tiny.recycle()
        return soft
    }

    companion object {

        fun getShareUri(context: Context, videoFile: File): Uri {
            return FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                videoFile,
            )
        }

        /**
         * Launches Instagram directly after the user copies an `isrc:XXXXXXXXXXXX` code,
         * so they can open Story -> Music sticker -> Paste and build their Story natively in IG!
         */
        fun openInstagramAppForIsrc(context: Context): String {
            val igPackage = "com.instagram.android"
            val launchIntent = context.packageManager.getLaunchIntentForPackage(igPackage)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return if (launchIntent != null) {
                context.startActivity(launchIntent)
                "ISRC copied! Open IG Story → Music sticker → Paste"
            } else {
                "ISRC copied! Paste it into Instagram Story's Music search bar"
            }
        }

        fun shareToInstagramStory(context: Context, videoFile: File): String {
            val contentUri = getShareUri(context, videoFile)
            val igPackage = "com.instagram.android"
            val storyIntent = Intent("com.instagram.share.ADD_TO_STORY").apply {
                setDataAndType(contentUri, "video/mp4")
                setPackage(igPackage)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("source_application", context.packageName)
            }
            val canLaunchIg = storyIntent.resolveActivity(context.packageManager) != null
            return if (canLaunchIg) {
                context.grantUriPermission(igPackage, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(storyIntent)
                "Opening Instagram Story editor…"
            } else {
                shareToAnyApp(context, videoFile, "Share Story Video")
                "Instagram not found — opened Share sheet"
            }
        }

        fun shareToWhatsAppStatus(context: Context, videoFile: File, trackTitle: String): String {
            val contentUri = getShareUri(context, videoFile)
            val candidates = listOf("com.whatsapp", "com.whatsapp.w4b")
            for (pkg in candidates) {
                val waIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_TEXT, "♪ $trackTitle — via JH Music")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (waIntent.resolveActivity(context.packageManager) != null) {
                    context.grantUriPermission(pkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(waIntent)
                    return "Opening WhatsApp — select My Status!"
                }
            }
            shareToAnyApp(context, videoFile, "Share WhatsApp Status")
            return "WhatsApp not found — opened Share sheet"
        }

        fun shareToAnyApp(context: Context, videoFile: File, title: String) {
            val contentUri = getShareUri(context, videoFile)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

        suspend fun saveToGallery(context: Context, videoFile: File, trackTitle: String): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    val safeName = trackTitle.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "Story" }
                    val fileName = "JH_Story_${safeName}_${System.currentTimeMillis()}.mp4"
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(
                                MediaStore.Video.Media.RELATIVE_PATH,
                                "${Environment.DIRECTORY_MOVIES}/JH Music Stories",
                            )
                            put(MediaStore.Video.Media.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false

                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(videoFile).use { input ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                    } ?: return@runCatching false

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val doneValues = ContentValues().apply {
                            put(MediaStore.Video.Media.IS_PENDING, 0)
                        }
                        resolver.update(uri, doneValues, null, null)
                    }
                    true
                }.getOrDefault(false)
            }

        suspend fun savePngBitmapToGallery(context: Context, bitmap: Bitmap, trackTitle: String): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    val safeName = trackTitle.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "Card" }
                    val fileName = "JH_Card_${safeName}_${System.currentTimeMillis()}.png"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JH Music Cards")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: return@runCatching false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val doneValues = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                        resolver.update(uri, doneValues, null, null)
                    }
                    true
                }.getOrDefault(false)
            }

        suspend fun saveAudioClipToMusic(context: Context, audioFile: File, trackTitle: String): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    val safeName = trackTitle.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "Clip" }
                    val fileName = "JH_Clip_${safeName}_${System.currentTimeMillis()}.m4a"
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/JH Music Clips")
                            put(MediaStore.Audio.Media.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(audioFile).use { input ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                    } ?: return@runCatching false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val doneValues = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
                        resolver.update(uri, doneValues, null, null)
                    }
                    true
                }.getOrDefault(false)
            }
    }
}
