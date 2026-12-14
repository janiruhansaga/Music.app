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
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.min

private const val TAG = "StoryVideoExporter"
private const val VIDEO_FPS = 24
private const val VIDEO_BITRATE = 3_200_000
private const val AUDIO_AAC_BITRATE = 128_000
private val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0x00)

/**
 * Exports a real 9:16 vertical MP4 (`720x1280` H.264 + real trimmed song audio in AAC)
 * with baked-in animated lyrics, music sticker card, and optional custom user background photo.
 * Ready for direct import into Instagram Stories, WhatsApp Status, or device Gallery.
 */
@Singleton
class StoryVideoExporter @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val streamExtractor: NewPipeStreamExtractor,
    private val okHttpClient: OkHttpClient,
) {

    suspend fun exportStoryMp4(
        track: Track,
        clipStartMs: Long,
        clipDurationSec: Int,
        backdropTheme: StoryBackdropTheme,
        cardStyle: StoryCardStyle,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        customBackgroundUri: String?,
        onProgress: (progress: Float, stageLabel: String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val storiesDir = File(appContext.cacheDir, "stories").apply { mkdirs() }
        // Clean up old temporary story exports to keep app cache lightweight
        storiesDir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(4)
            ?.forEach { runCatching { it.delete() } }

        onProgress(0.05f, "Loading artwork & backdrop…")
        val artworkBitmap = loadArtworkBitmap(track.thumbnailUrl)
        val blurredArtworkBitmap = artworkBitmap?.let { createFastSoftBlur(it) }
        val customBgBitmap = customBackgroundUri?.let { loadUserBackgroundBitmap(it) }

        var tempDownloadedAudio: File? = null
        var tempTranscodedAac: File? = null

        try {
            coroutineContext.ensureActive()
            onProgress(0.14f, "Preparing song audio clip…")

            val sourceAudioPath: String? = if (track.isLocal && !track.localUri.isNullOrBlank()) {
                copyContentUriToTemp(Uri.parse(track.localUri), storiesDir)?.also {
                    tempDownloadedAudio = it
                }?.absolutePath
            } else {
                downloadOnlineTrackAudio(track.id, storiesDir)?.also {
                    tempDownloadedAudio = it
                }?.absolutePath
            }

            coroutineContext.ensureActive()
            onProgress(0.28f, "Syncing audio track…")

            val clipDurationMs = clipDurationSec * 1000L
            val clipStartUs = clipStartMs.coerceAtLeast(0L) * 1000L
            val clipDurationUs = clipDurationMs * 1000L

            // Ensure audio is MP4-muxer compatible AAC (direct remux if already AAC, transcode if WebM/Opus/MP3)
            val readyAudioFile: File? = if (sourceAudioPath != null) {
                val srcFile = File(sourceAudioPath)
                if (isDirectlyMuxableAac(srcFile)) {
                    srcFile
                } else {
                    onProgress(0.32f, "Converting audio to Story AAC…")
                    transcodeAudioSliceToAacM4a(
                        inputFile = srcFile,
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
            onProgress(0.38f, "Rendering animated lyrics video…")

            val safeName = track.title.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "story" }
            val outFile = File(storiesDir, "JH_Story_${safeName}_${System.currentTimeMillis()}.mp4")
            if (outFile.exists()) outFile.delete()

            encodeVideoAndMuxAudio(
                outFile = outFile,
                track = track,
                clipDurationMs = clipDurationMs,
                audioFile = readyAudioFile,
                audioStartUs = if (audioSliceAlreadyTrimmed) 0L else clipStartUs,
                backdropTheme = backdropTheme,
                cardStyle = cardStyle,
                showLyrics = showLyrics,
                lyricAnimation = lyricAnimation,
                lyricLines = lyricLines,
                artworkBitmap = artworkBitmap,
                blurredArtworkBitmap = blurredArtworkBitmap,
                customBackgroundBitmap = customBgBitmap,
                onFrameProgress = { frac ->
                    val scaled = 0.38f + frac * 0.58f
                    onProgress(scaled.coerceIn(0.38f, 0.96f), "Rendering Story (${(frac * 100).toInt()}%)…")
                },
            )

            onProgress(1f, "Story ready!")
            outFile
        } catch (e: CancellationException) {
            throw e
        } finally {
            runCatching { tempDownloadedAudio?.delete() }
            runCatching { tempTranscodedAac?.delete() }
            runCatching { blurredArtworkBitmap?.recycle() }
            runCatching { customBgBitmap?.recycle() }
            runCatching { artworkBitmap?.recycle() }
        }
    }

    private suspend fun encodeVideoAndMuxAudio(
        outFile: File,
        track: Track,
        clipDurationMs: Long,
        audioFile: File?,
        audioStartUs: Long,
        backdropTheme: StoryBackdropTheme,
        cardStyle: StoryCardStyle,
        showLyrics: Boolean,
        lyricAnimation: StoryLyricAnimation,
        lyricLines: List<StoryTimedLine>,
        artworkBitmap: Bitmap?,
        blurredArtworkBitmap: Bitmap?,
        customBackgroundBitmap: Bitmap?,
        onFrameProgress: (Float) -> Unit,
    ) {
        val width = StoryCanvasRenderer.VIDEO_WIDTH
        val height = StoryCanvasRenderer.VIDEO_HEIGHT
        val totalFrames = ((clipDurationMs / 1000.0) * VIDEO_FPS).toInt().coerceAtLeast(VIDEO_FPS)
        val frameDurationUs = 1_000_000L / VIDEO_FPS
        val clipDurationUs = clipDurationMs * 1000L

        // Prepare audio extractor if we have a muxable AAC track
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
                while (true) {
                    val outputIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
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
                            val encodedData = encoder.getOutputBuffer(outputIndex)
                            if (encodedData != null) {
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                    bufferInfo.size = 0
                                }
                                if (bufferInfo.size > 0 && muxerStarted && videoTrackIndex >= 0) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                    // Assign deterministic 24fps presentation timestamps so encoding runs faster than real-time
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

            // Render every animation frame onto the hardware encoder surface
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
                        track = track,
                        elapsedMs = elapsedMs,
                        clipDurationMs = clipDurationMs,
                        backdropTheme = backdropTheme,
                        cardStyle = cardStyle,
                        showLyrics = showLyrics,
                        lyricAnimation = lyricAnimation,
                        lyricLines = lyricLines,
                        artworkBitmap = artworkBitmap,
                        blurredArtworkBitmap = blurredArtworkBitmap,
                        customBackgroundBitmap = customBackgroundBitmap,
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
                if (frameIdx % 4 == 0 || frameIdx == totalFrames - 1) {
                    onFrameProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)

            // Mux the trimmed audio clip alongside the rendered video track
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

                    if (firstAudioPtsUs < 0L) {
                        firstAudioPtsUs = sampleTimeUs
                    }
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
     * Decodes a slice of any non-AAC audio format (WebM/Opus, MP3, FLAC, OGG) into PCM and
     * encodes it cleanly into a lightweight AAC `.m4a` file that MediaMuxer can embed in MP4.
     */
    private fun transcodeAudioSliceToAacM4a(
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
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var firstInputPtsUs = -1L
            var totalPcmSamplesPerChannel = 0L

            while (!encoderDone) {
                // Feed extractor -> decoder
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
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

                // Drain decoder PCM -> feed encoder
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (pcmBuf != null && decInfo.size > 0) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            val remainingBytes = ByteArray(decInfo.size)
                            pcmBuf.get(remainingBytes)
                            var offset = 0
                            while (offset < remainingBytes.size) {
                                val encInIdx = encoder.dequeueInputBuffer(10_000L)
                                if (encInIdx >= 0) {
                                    val encBuf = encoder.getInputBuffer(encInIdx)!!
                                    encBuf.clear()
                                    val chunkLen = min(encBuf.remaining(), remainingBytes.size - offset)
                                    encBuf.put(remainingBytes, offset, chunkLen)
                                    val ptsUs = (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate
                                    val samplesInChunk = chunkLen / (2 * channelCount)
                                    totalPcmSamplesPerChannel += samplesInChunk
                                    encoder.queueInputBuffer(encInIdx, 0, chunkLen, ptsUs, 0)
                                    offset += chunkLen
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decoderDone = true
                            val encInIdx = encoder.dequeueInputBuffer(10_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(
                                    encInIdx,
                                    0,
                                    0,
                                    (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                            }
                        }
                    }
                }

                // Drain encoder AAC -> muxer
                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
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

            if (outFile.exists() && outFile.length() > 0L) outFile else null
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

    private suspend fun downloadOnlineTrackAudio(videoId: String, dir: File): File? {
        return runCatching {
            val stream = streamExtractor.extractBestAudioStream(videoId)
            val ext = if (stream.mimeType.contains("webm", ignoreCase = true)) "webm" else "m4a"
            val target = File(dir, "tmp_src_${videoId}_${System.currentTimeMillis()}.$ext")

            val reqBuilder = Request.Builder()
                .url(stream.audioUrl)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            if (!stream.userAgent.isNullOrBlank()) {
                reqBuilder.header("User-Agent", stream.userAgent)
            }
            stream.extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (stream.usePostMethod) {
                reqBuilder.post(YOUTUBE_POST_BODY.toRequestBody(null))
            } else {
                reqBuilder.get()
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Audio stream HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Empty audio response")
                FileOutputStream(target).use { out ->
                    body.byteStream().use { input ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                    }
                }
            }
            if (target.exists() && target.length() > 4096L) target else null
        }.onFailure { err ->
            Log.w(TAG, "Could not download online audio for story ($videoId): ${err.message}")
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
            while (bounds.outWidth / sampleSize > 1080 || bounds.outHeight / sampleSize > 1920) {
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
        // Downscale sharply then upscale for a smooth, buttery, zero-RenderScript ambient blur
        val tiny = Bitmap.createScaledBitmap(src, 24, 24, true)
        val soft = Bitmap.createScaledBitmap(tiny, 180, 180, true)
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
         * Launches Instagram Stories directly with the exported 9:16 MP4 video (`ADD_TO_STORY`).
         * Falls back gracefully to the system video share sheet if Instagram is not installed.
         */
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

        /**
         * Launches WhatsApp (or WhatsApp Business) directly so the user can tap "My Status"
         * to post the exported 9:16 video with song audio & animated lyrics.
         */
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

        /**
         * Saves the exported Story MP4 into `Movies/JH Music Stories` via MediaStore
         * (zero storage permissions needed on Android 10+).
         */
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
