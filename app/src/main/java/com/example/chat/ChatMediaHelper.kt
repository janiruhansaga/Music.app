package com.example.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

/**
 * Handles Play-Policy-compliant Photo Picker compression (zero storage permissions),
 * compact AAC voice note recording, and temporary cache playback for Secure Chat.
 */
object ChatMediaHelper {

    const val MAX_PHOTO_BASE64_CHARS = 280_000
    const val MAX_VOICE_BASE64_CHARS = 320_000
    const val MAX_VOICE_DURATION_MS = 45_000

    /**
     * Reads an image URI returned by the zero-permission Android Photo Picker, downscales it
     * to <= 960px on the longest edge, and JPEG-compresses it to fit cleanly inside Firestore.
     */
    suspend fun compressPickedPhotoToBase64(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val decoded = decodeScaledBitmap(context, uri, maxEdge = 960)
                    ?: error("Could not read selected photo.")

                val stream = ByteArrayOutputStream()
                var quality = 78
                var encoded = ""
                var workingBitmap = decoded

                try {
                    while (quality >= 30) {
                        stream.reset()
                        workingBitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
                        val bytes = stream.toByteArray()
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        if (b64.length <= MAX_PHOTO_BASE64_CHARS) {
                            encoded = b64
                            break
                        }
                        quality -= 12
                    }

                    // Final downscale fallback for ultra-detailed images
                    if (encoded.isEmpty()) {
                        val smaller = Bitmap.createScaledBitmap(
                            workingBitmap,
                            (workingBitmap.width * 0.65f).toInt().coerceAtLeast(160),
                            (workingBitmap.height * 0.65f).toInt().coerceAtLeast(160),
                            true,
                        )
                        if (smaller !== workingBitmap) {
                            workingBitmap.recycle()
                            workingBitmap = smaller
                        }
                        stream.reset()
                        workingBitmap.compress(Bitmap.CompressFormat.JPEG, 55, stream)
                        encoded = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                    }

                    check(encoded.isNotEmpty() && encoded.length <= 390_000) {
                        "Photo is too large to send. Try a smaller image."
                    }
                    encoded
                } finally {
                    if (!workingBitmap.isRecycled) {
                        workingBitmap.recycle()
                    }
                }
            }
        }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val width = info.size.width
                val height = info.size.height
                val largest = max(width, height)
                if (largest > maxEdge && largest > 0) {
                    val scale = maxEdge.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            val largest = max(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (largest / sampleSize > maxEdge * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: return null

            val rawMax = max(raw.width, raw.height)
            if (rawMax > maxEdge && rawMax > 0) {
                val scale = maxEdge.toFloat() / rawMax.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        }
    }

    suspend fun decodeBase64Bitmap(base64: String): Bitmap? = withContext(Dispatchers.IO) {
        if (base64.isBlank()) return@withContext null
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    suspend fun decodeBase64Bytes(base64: String): ByteArray? = withContext(Dispatchers.IO) {
        if (base64.isBlank()) return@withContext null
        runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull()
    }

    fun isGifUri(context: Context, uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (mime.equals("image/gif", ignoreCase = true)) return true
        val path = uri.toString().lowercase()
        return path.endsWith(".gif") || path.contains(".gif?")
    }

    /**
     * Reads raw animated GIF bytes from a zero-permission Photo Picker URI while preserving all
     * animation frames. Rejects GIFs larger than ~280 KB so Firestore relay limits are respected.
     */
    suspend fun encodePickedGifToBase64(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read selected GIF.")
                check(bytes.size >= 16) { "Selected GIF file is empty." }
                // Verify GIF87a / GIF89a magic header
                val isGifHeader = bytes[0] == 'G'.code.toByte() &&
                    bytes[1] == 'I'.code.toByte() &&
                    bytes[2] == 'F'.code.toByte()
                check(isGifHeader) { "Selected file is not a valid animated GIF." }
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                check(b64.length <= 380_000) {
                    "This GIF is larger than 280 KB. Please choose a smaller GIF or pick one from the GIF tab."
                }
                b64
            }
        }

    /**
     * Overwrites and deletes any orphaned temporary voice-note recording or playback files
     * left in app cacheDir after a crash, cancel, or sign-out.
     */
    fun sweepOrphanedVoiceCache(context: Context) {
        runCatching {
            val cacheDir = context.applicationContext.cacheDir
            cacheDir.listFiles { file ->
                file.isFile &&
                    (file.name.startsWith("jh_voice_") || file.name.startsWith("jh_play_voice_")) &&
                    file.name.endsWith(".m4a")
            }?.forEach { file ->
                secureDeleteFile(file)
            }
        }
    }

    internal fun secureDeleteFile(file: File?) {
        if (file == null || !file.exists()) return
        runCatching {
            val length = file.length()
            if (length in 1L..(10L * 1024L * 1024L)) {
                java.io.RandomAccessFile(file, "rws").use { raf ->
                    raf.seek(0L)
                    val zeros = ByteArray(4096)
                    var remaining = length
                    while (remaining > 0L) {
                        val toWrite = minOf(zeros.size.toLong(), remaining).toInt()
                        raf.write(zeros, 0, toWrite)
                        remaining -= toWrite
                    }
                }
            }
        }
        runCatching { file.delete() }
    }
}

/**
 * Compact AAC voice note recorder (16kHz mono 24kbps) keeping 45s voice notes under ~185KB Base64.
 */
class VoiceNoteRecorder(private val appContext: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    fun startRecording(): Result<Unit> = runCatching {
        cancelRecording()
        val file = File(appContext.cacheDir, "jh_voice_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioChannels(1)
            setAudioSamplingRate(16_000)
            setAudioEncodingBitRate(24_000)
            setMaxDuration(ChatMediaHelper.MAX_VOICE_DURATION_MS)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        outputFile = file
        startedAtMs = System.currentTimeMillis()
    }

    suspend fun stopAndEncode(): Result<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val mr = recorder
        val file = outputFile
        val durationMs = (System.currentTimeMillis() - startedAtMs)
            .toInt()
            .coerceIn(500, ChatMediaHelper.MAX_VOICE_DURATION_MS)

        recorder = null
        outputFile = null

        runCatching {
            checkNotNull(mr) { "Recorder is not active." }
            checkNotNull(file) { "No audio recording file found." }
            try {
                mr.stop()
            } finally {
                runCatching { mr.reset() }
                runCatching { mr.release() }
            }
            val bytes = file.readBytes()
            ChatMediaHelper.secureDeleteFile(file)
            check(bytes.size >= 128) { "Voice message was too short." }
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            check(b64.length <= ChatMediaHelper.MAX_VOICE_BASE64_CHARS) {
                "Voice message exceeded size limit. Please keep messages under 45 seconds."
            }
            b64 to durationMs
        }.onFailure {
            ChatMediaHelper.secureDeleteFile(file)
        }
    }

    fun cancelRecording() {
        val mr = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
        }
        ChatMediaHelper.secureDeleteFile(file)
    }
}

/**
 * Lightweight MediaPlayer wrapper for playing inline voice message bubbles in Secure Chat.
 */
class VoiceNotePlayer(private val appContext: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var tempFile: File? = null

    fun playBase64(
        base64: String,
        onPreparedDuration: (Int) -> Unit,
        onComplete: () -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()
        if (base64.isBlank()) {
            onError("Voice message audio is unavailable.")
            return
        }
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val file = File(appContext.cacheDir, "jh_play_voice_${System.currentTimeMillis()}.m4a")
            file.writeBytes(bytes)
            tempFile = file

            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener { player ->
                    onPreparedDuration(player.duration.coerceAtLeast(1))
                    player.start()
                }
                setOnCompletionListener {
                    stop()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError("Could not play voice message.")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (e: Exception) {
            stop()
            onError(e.localizedMessage ?: "Failed to decode voice note.")
        }
    }

    fun currentPositionMs(): Int = runCatching { mediaPlayer?.currentPosition ?: 0 }.getOrDefault(0)

    fun durationMs(): Int = runCatching { mediaPlayer?.duration ?: 0 }.getOrDefault(0)

    fun isPlaying(): Boolean = runCatching { mediaPlayer?.isPlaying == true }.getOrDefault(false)

    fun stop() {
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        ChatMediaHelper.secureDeleteFile(tempFile)
        tempFile = null
    }
}
