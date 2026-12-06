package com.example.data.remote

import android.util.Log
import com.example.domain.model.StreamAudioResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts direct, ad-free audio-only stream URLs (`m4a` / `webm` / `opus`) from a YouTube
 * `videoId` entirely on-device using NewPipe Extractor, with an automatic fallback to the
 * InnerTube Android VR player endpoint if NewPipe extraction fails for a particular video.
 */
@Singleton
class NewPipeStreamExtractor @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val streamCache = ConcurrentHashMap<String, StreamAudioResult>()
    @Volatile
    private var preferredMaxKbps: Int = Int.MAX_VALUE

    fun setPreferredMaxBitrateKbps(maxKbps: Int) {
        if (preferredMaxKbps != maxKbps) {
            preferredMaxKbps = maxKbps
            streamCache.clear()
        }
    }

    suspend fun extractBestAudioStream(videoId: String): StreamAudioResult =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            streamCache[videoId]?.let { cached ->
                if (cached.expiresAtMs > now + EXPIRY_BUFFER_MS) {
                    return@withContext cached
                }
            }

            val resolved = runCatching { extractViaNewPipe(videoId) }
                .onFailure { err ->
                    Log.w(TAG, "NewPipe extraction failed for $videoId: ${err.message}; trying InnerTube fallback")
                }
                .getOrElse { extractViaInnerTubePlayer(videoId) }

            streamCache[videoId] = resolved
            resolved
        }

    fun invalidateCache(videoId: String) {
        streamCache.remove(videoId)
    }

    private fun extractViaNewPipe(videoId: String): StreamAudioResult {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
        extractor.fetchPage()

        val audioStreams: List<AudioStream> = extractor.audioStreams
            .filter { !it.content.isNullOrBlank() }

        if (audioStreams.isEmpty()) {
            throw IllegalStateException("No audio-only streams available from NewPipe for $videoId")
        }

        val maxKbps = preferredMaxKbps
        val eligibleStreams = audioStreams.filter { it.averageBitrate <= maxKbps }
            .ifEmpty { audioStreams }

        // Prefer M4A (AAC) or WebM (Opus) at highest average bitrate within selected quality tier.
        val preferredStream = eligibleStreams
            .sortedWith(
                compareByDescending<AudioStream> { stream ->
                    val mime = stream.format?.mimeType.orEmpty()
                    when {
                        mime.contains("mp4", ignoreCase = true) ||
                            mime.contains("m4a", ignoreCase = true) -> 2
                        mime.contains("webm", ignoreCase = true) ||
                            mime.contains("opus", ignoreCase = true) -> 1
                        else -> 0
                    }
                }.thenByDescending { it.averageBitrate },
            )
            .first()

        val streamUrl = preferredStream.content
            ?: throw IllegalStateException("Resolved stream URL was null for $videoId")

        return StreamAudioResult(
            videoId = videoId,
            audioUrl = streamUrl,
            mimeType = preferredStream.format?.mimeType ?: "audio/mp4",
            bitrateKbps = preferredStream.averageBitrate.coerceAtLeast(128),
            contentLength = -1L,
            expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
        )
    }

    /**
     * Fallback direct extraction via YouTube's `youtubei/v1/player` Android VR client context.
     */
    private fun extractViaInnerTubePlayer(videoId: String): StreamAudioResult {
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "ANDROID_VR")
                            put("clientVersion", "1.60.19")
                            put("androidSdkVersion", 34)
                            put("hl", "en")
                            put("gl", "US")
                        },
                    )
                },
            )
        }

        val request = Request.Builder()
            .url("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 14)")
            .header("Content-Type", "application/json")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("InnerTube player HTTP ${response.code} for $videoId")
            }
            val root = JSONObject(response.body?.string().orEmpty())
            val streamingData = root.optJSONObject("streamingData")
                ?: throw IllegalStateException("Missing streamingData for $videoId")
            val adaptiveFormats = streamingData.optJSONArray("adaptiveFormats")
                ?: throw IllegalStateException("Missing adaptiveFormats for $videoId")

            var bestUrl: String? = null
            var bestMime = "audio/mp4"
            var bestBitrate = -1
            var bestLength = -1L

            for (i in 0 until adaptiveFormats.length()) {
                val fmt = adaptiveFormats.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType")
                if (!mime.startsWith("audio/")) continue
                val directUrl = fmt.optString("url")
                if (directUrl.isBlank()) continue
                val bitrate = fmt.optInt("averageBitrate", fmt.optInt("bitrate", 0))
                val bonus = if (mime.contains("mp4")) 10_000 else 0
                if (bitrate + bonus > bestBitrate) {
                    bestBitrate = bitrate + bonus
                    bestUrl = directUrl
                    bestMime = mime.substringBefore(";")
                    bestLength = fmt.optString("contentLength").toLongOrNull() ?: -1L
                }
            }

            val finalUrl = bestUrl
                ?: throw IllegalStateException("No playable audio URL in InnerTube player response for $videoId")

            val expiresSec = streamingData.optString("expiresInSeconds").toLongOrNull() ?: 18_000L
            return StreamAudioResult(
                videoId = videoId,
                audioUrl = finalUrl,
                mimeType = bestMime,
                bitrateKbps = (bestBitrate / 1000).coerceAtLeast(128),
                contentLength = bestLength,
                expiresAtMs = System.currentTimeMillis() + (expiresSec * 1000L),
            )
        }
    }

    companion object {
        private const val TAG = "NewPipeStreamExtractor"
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L
        private const val EXPIRY_BUFFER_MS = 10 * 60 * 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
