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
import kotlin.math.min

private const val TAG = "StoryVideoExporter"
private const val VIDEO_FPS = 18
private const val VIDEO_BITRATE = 2_400_000
private const val AUDIO_AAC_BITRATE = 128_000
private const val RANGE_CHUNK_BYTES = 1_048_576L // 1 MB YouTube-unthrottled Range chunks
private const val MAX_AUDIO_DOWNLOAD_BYTES = 18L * 1024L * 1024L
private val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0x00)

/**
 * Fast, deadlock-free 9:16 vertical MP4 exporter (`540x960` H.264 + real trimmed song audio in AAC)
 * for Instagram Stories, WhatsApp Status, and Gallery saving.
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
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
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
        onProgress: (progress: Float, stageLabel: String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val storiesDir = File(appContext.cacheDir, "stories").apply { mkdirs() }
        // Keep only the 3 newest rendered MP4s and 2 cached audio sources
        storiesDir.listFiles { f -> f.name.startsWith("JH_Story_") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { runCatching { it.delete() } }

        onProgress(0.05f, "Loading artwork…")
        val artworkBitmap = loadArtworkBitmap(track.thumbnailUrl)
        val blurredArtworkBitmap = artworkBitmap?.let { createFastSoftBlur(it) }
        val customBgBitmap = customBackgroundUri?.let { loadUserBackgroundBitmap(it) }

        var tempLocalCopy: File? = null
        var tempTranscodedAac: File? = null

        try {
            coroutineContext.ensureActive()
            onProgress(0.12f, "Fetching song audio…")

            val sourceAudioFile: File? = if (track.isLocal && !track.localUri.isNullOrBlank()) {
                copyContentUriToTemp(Uri.parse(track.localUri), storiesDir)?.also {
                    tempLocalCopy = it
                }
            } else {
                downloadOrReuseOnlineAudio(
                    videoId = track.id,
                    dir = storiesDir,
                    onDownloadFraction = { dlFrac ->
                        val p = 0.12f + dlFrac * 0.22f
                        onProgress(p.coerceIn(0.12f, 0.34f), "Fetching song audio (${(dlFrac * 100).toInt()}%)…")
                    },
                )
            }

            coroutineContext.ensureActive()
            onProgress(0.36f, "Preparing audio clip…")

            val clipDurationMs = clipDurationSec * 1000L
            val clipStartUs = clipStartMs.coerceAtLeast(0L) * 1000L
            val clipDurationUs = clipDurationMs * 1000L

            val readyAudioFile: File? = if (sourceAudioFile != null && sourceAudioFile.exists()) {
                if (isDirectlyMuxableAac(sourceAudioFile)) {
                    sourceAudioFile
                } else {
                    onProgress(0.40f, "Converting audio clip…")
                    transcodeAudioSliceToAacM4a(
                        inputFile = sourceAudioFile,
                        startUs = clipStartUs,
                        durationUs = clipDurationUs,
                        outputDir = storiesDir,
                    )?.also { tempTranscodedAac = it }
                }
            } else {
                null
            }

            val audioSliceAlreadyTrimmed = readyAudioFile != null && readyAudioFile == tempTranscodedAac

            coroutineContext.ensureActive()
            onProgress(0.46f, "Rendering Story video…")

            val safeName = track.title.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "story" }
            val outFile = File(storiesDir, "JH_Story_${safeName}_${System.currentTimeMillis()}.mp4")
            if (outFile.exists()) outFile.delete()

            val backdropBmp = StoryCanvasRenderer.createBackdropBitmap(
                width = StoryCanvasRenderer.VIDEO_WIDTH,
                height = StoryCanvasRenderer.VIDEO_HEIGHT,
                backdropTheme = backdropTheme,
                blurredArtworkBitmap = blurredArtworkBitmap,
                customBackgroundBitmap = customBgBitmap,
            )
            val renderSession = StoryCanvasRenderer.RenderSession(
                width = StoryCanvasRenderer.VIDEO_WIDTH,
                height = StoryCanvasRenderer.VIDEO_HEIGHT,
                backdropBitmap = backdropBmp,
                artworkBitmap = artworkBitmap,
                accentColor = backdropTheme.accentArgb,
                trackTitle = track.title,
                trackArtist = track.artist,
            )

            try {
                encodeVideoAndMuxAudio(
                    outFile = outFile,
                    renderSession = renderSession,
                    clipDurationMs = clipDurationMs,
                    audioFile = readyAudioFile,
                    audioStartUs = if (audioSliceAlreadyTrimmed) 0L else clipStartUs,
                    cardStyle = cardStyle,
                    transform = transform,
                    showLyrics = showLyrics,
                    lyricAnimation = lyricAnimation,
                    lyricLines = lyricLines,
                    onFrameProgress = { frac ->
                        val scaled = 0.46f + frac * 0.50f
                        onProgress(scaled.coerceIn(0.46f, 0.96f), "Rendering Story (${(frac * 100).toInt()}%)…")
                    },
                )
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

    private suspend fun encodeVideoAndMuxAudio(
        outFile: File,
        renderSession: StoryCanvasRenderer.RenderSession,
        clipDurationMs: Long,
        audioFile: File?,
        audioStartUs: Long,
        cardStyle: StoryCardStyle,
        transform: StoryTransform,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        onFrameProgress: (Float) -> Unit,
    ) {
        val width = renderSession.width
        val height = renderSession.height
        val totalFrames = ((clipDurationMs / 1000.0) * VIDEO_FPS).toInt().coerceAtLeast(VIDEO_FPS)
        val frameDurationUs = 1_000_000L / VIDEO_FPS
        val clipDurationUs = clipDurationMs * 1000L

        var audioExtractor: MediaExtractor? = null
        var audioFormat: MediaFormat? = null
        if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
            val ex = MediaExtractor()
            val setupOk = runCatching {
                ex.setDataSource(audioFile.absolutePath)
                var foundTrack = -1
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        foundTrack = i
                        audioFormat = fmt
                        break
                    }
                }
                if (foundTrack >= 0) {
                    ex.selectTrack(foundTrack)
                    if (audioStartUs > 0L) {
                        ex.seekTo(audioStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    true
                } else {
                    false
                }
            }.getOrDefault(false)

            if (setupOk && audioFormat != null) {
                audioExtractor = ex
            } else {
                runCatching { ex.release() }
                audioFormat = null
            }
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
                            // Safety guard: never hang forever waiting for EOS on quirky OEM encoders
                            if (tryAgainCount > 80) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            tryAgainCount = 0
                            if (!muxerStarted) {
                                videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                                if (audioFormat != null) {
                                    audioTrackIndex = runCatching { muxer.addTrack(audioFormat!!) }.getOrDefault(-1)
                                }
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
                                    bufferInfo.presentationTimeUs = encodedVideoFrames * frameDurationUs
                                    encodedVideoFrames++
                                    muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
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
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
                if (frameIdx % 6 == 0 || frameIdx == totalFrames - 1) {
                    onFrameProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)

            // Mux the trimmed real song audio track alongside video
            if (muxerStarted && audioTrackIndex >= 0 && audioExtractor != null) {
                val sampleBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                var firstAudioPtsUs = -1L
                while (true) {
                    coroutineContext.ensureActive()
                    val sampleSize = audioExtractor.readSampleData(sampleBuf, 0)
                    if (sampleSize < 0) break
                    val sampleTimeUs = audioExtractor.sampleTime
                    if (sampleTimeUs < 0L) break

                    if (firstAudioPtsUs < 0L) firstAudioPtsUs = sampleTimeUs
                    val shiftedPtsUs = sampleTimeUs - firstAudioPtsUs
                    if (shiftedPtsUs > clipDurationUs) break

                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = shiftedPtsUs.coerceAtLeast(0L)
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(audioTrackIndex, sampleBuf, audioInfo)
                    audioExtractor.advance()
                }
            }
        } finally {
            runCatching { audioExtractor?.release() }
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun isDirectlyMuxableAac(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
                    return true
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
     * Deadlock-free state-machine audio transcoder for non-AAC sources (WebM/Opus, MP3, FLAC).
     * Uses an intermediate PCM queue and drains encoder output on EVERY loop step so the
     * MediaCodec pipeline can NEVER deadlock, plus enforces a hard wall-clock safety limit.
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
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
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
            val deadlineMs = System.currentTimeMillis() + 18_000L

            while (!encoderDone) {
                coroutineContext.ensureActive()
                if (System.currentTimeMillis() > deadlineMs) {
                    Log.w(TAG, "Audio AAC transcode hit safety timeout; using partial clip")
                    break
                }

                // 1) Feed extractor -> decoder (only if queue isn't bloated)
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
                            val relPts = pts - firstInputPtsUs
                            if (relPts > durationUs + 250_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, relPts.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                // 2) Drain decoder PCM -> non-blocking pcmQueue
                if (!decoderDone && pcmQueue.size < 12) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 2_000L)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)
                        if (pcmBuf != null && decInfo.size > 0) {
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

                // 3) Feed pcmQueue -> encoder (at most 1 buffer per tick, never blocking!)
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

                // 4) ALWAYS drain encoder AAC -> muxer on every single loop tick!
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
                                muxer.writeSampleData(muxTrackIdx, aacBuf, encInfo)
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

            if (outFile.exists() && outFile.length() > 1024L) outFile else null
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
     * Downloads the online audio stream using fast 1 MB YouTube `Range` chunks (bypasses YouTube's
     * single-request bandwidth throttle!) and caches it per `videoId` so re-exporting with a
     * different lyric animation or photo is almost instant.
     */
    private suspend fun downloadOrReuseOnlineAudio(
        videoId: String,
        dir: File,
        onDownloadFraction: (Float) -> Unit,
    ): File? {
        val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        // Reuse cached audio if already downloaded for this track
        dir.listFiles { f -> f.name.startsWith("audio_cache_${safeId}.") && f.length() > 16_384L }
            ?.firstOrNull()
            ?.let { cached ->
                onDownloadFraction(1f)
                return cached
            }

        // Keep at most 2 cached track audio files
        dir.listFiles { f -> f.name.startsWith("audio_cache_") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(1)
            ?.forEach { runCatching { it.delete() } }

        return runCatching {
            val stream = streamExtractor.extractBestAudioStream(videoId)
            val ext = if (stream.mimeType.contains("webm", ignoreCase = true)) "webm" else "m4a"
            val tempFile = File(dir, "audio_dl_${safeId}_${System.currentTimeMillis()}.$ext")
            val finalFile = File(dir, "audio_cache_${safeId}.$ext")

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
                        .header("TE", "trailers")
                    if (!stream.userAgent.isNullOrBlank()) {
                        reqBuilder.header("User-Agent", stream.userAgent)
                    }
                    stream.extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
                    if (stream.usePostMethod) {
                        reqBuilder.post(YOUTUBE_POST_BODY.toRequestBody(null))
                    } else {
                        reqBuilder.get()
                    }

                    var chunkBytesRead = 0L
                    var serverSentFullFile = false

                    fastDownloadClient.newCall(reqBuilder.build()).execute().use { response ->
                        if (response.code == 416) {
                            // End of file reached cleanly
                            chunkBytesRead = 0L
                            return@use
                        }
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Audio stream HTTP ${response.code}")
                        }
                        // Parse total length from Content-Range: bytes 0-1048575/3456789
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
        }.onFailure { err ->
            Log.w(TAG, "Fast audio download failed for $videoId: ${err.message}")
        }.getOrNull()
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
                "Opening Instagram Story…"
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
    }
}
