package com.example.data.remote

import android.util.Log
import com.example.domain.model.StreamAudioResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts direct, ad-free audio-only stream URLs (`m4a` / `webm` / `opus`) from a YouTube
 * `videoId` on-device using a 403-resistant multi-client cascade:
 *
 * 1. **NewPipe Extractor v0.27.1** (`VISIONOS` + updated `WEB` JS `n`-sig deobfuscation) with
 *    exact URL-matched headers (`YoutubeParsingHelper.isVisionOsStreamingUrl` -> VisionOS UA)
 * 2. **Direct InnerTube `VISIONOS`** (`1.04`, clientId `101`, `RealityDevice17,1`, `visionOS 26.6.0`)
 * 3. **Direct InnerTube `ANDROID_VR`** (`1.61.48` Quest 3 & `1.43.32` NoAuth profiles)
 * 4. **Direct InnerTube `ANDROID_VR_MUSIC`** (`music.youtube.com/youtubei/v1/player`)
 * 5. **Direct InnerTube `ANDROID_TESTSUITE`**
 *
 * Every resolved URL is verified using an actual ExoPlayer-style un-ranged `GET` reading the
 * first 8 KB with its exact `User-Agent` and headers so YouTube PO-token / `n`-sig HTTP 403
 * blocks are detected and skipped before ExoPlayer ever opens the stream.
 */
@Singleton
class NewPipeStreamExtractor @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val streamCache = ConcurrentHashMap<String, StreamAudioResult>()
    private val failedSourcesByVideo = ConcurrentHashMap<String, MutableSet<String>>()
    private val lastSourceByVideo = ConcurrentHashMap<String, String>()

    private val probeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .writeTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Volatile
    private var preferredMaxKbps: Int = Int.MAX_VALUE

    @Volatile
    private var cachedVisitorData: String? = null

    @Volatile
    private var visitorDataFetchedAtMs: Long = 0L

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

            val skipped = failedSourcesByVideo[videoId].orEmpty()
            val errors = mutableListOf<String>()

            // 1) NewPipe Extractor v0.27.1 (VISIONOS + live JS n-sig deobfuscation + WEB)
            if (SOURCE_NEWPIPE !in skipped) {
                val newPipeResult = runCatching {
                    extractViaNewPipe(videoId)
                }.onFailure { err ->
                    val msg = "$SOURCE_NEWPIPE: ${err.message}"
                    errors += msg
                    Log.w(TAG, "Extraction failed [$msg] for $videoId")
                }.getOrNull()

                if (newPipeResult != null) {
                    return@withContext cacheAndReturn(videoId, newPipeResult)
                }
            }

            var visitorData = getOrFetchVisitorData(forceRefresh = false)
            var refreshedVisitorData = false

            // 2) Direct InnerTube client cascade (VISIONOS -> ANDROID_VR -> ANDROID_VR_NOAUTH -> MUSIC_VR -> TESTSUITE)
            for (profile in INNERTUBE_PROFILES) {
                if (profile.label in skipped) continue

                val result = runCatching {
                    extractViaInnerTubeClient(videoId, profile, visitorData)
                }.onFailure { err ->
                    val msg = "${profile.label}: ${err.message}"
                    errors += msg
                    Log.w(TAG, "Extraction failed [$msg] for $videoId")
                    if (!refreshedVisitorData &&
                        err.message?.contains("LOGIN_REQUIRED", ignoreCase = true) == true
                    ) {
                        refreshedVisitorData = true
                        visitorData = getOrFetchVisitorData(forceRefresh = true)
                    }
                }.getOrNull()

                if (result != null) {
                    return@withContext cacheAndReturn(videoId, result)
                }
            }

            // If every client failed while some were previously skipped, clear skipped set once and retry NewPipe
            if (skipped.isNotEmpty()) {
                failedSourcesByVideo.remove(videoId)
                val retryResult = runCatching { extractViaNewPipe(videoId) }.getOrNull()
                if (retryResult != null) {
                    return@withContext cacheAndReturn(videoId, retryResult)
                }
            }

            val summary = errors.take(3).joinToString(" | ").ifBlank { "No playable audio stream found" }
            throw IllegalStateException("Could not load audio for $videoId ($summary)")
        }

    fun invalidateCache(videoId: String) {
        streamCache.remove(videoId)
    }

    /**
     * Marks whichever extraction source last served [videoId] as failed (e.g., after an ExoPlayer
     * HTTP 403 mid-stream error) and evicts its cache entry so the next attempt automatically
     * fails over to a different client.
     */
    fun markLastSourceFailed(videoId: String) {
        streamCache.remove(videoId)
        val last = lastSourceByVideo.remove(videoId) ?: return
        val set = failedSourcesByVideo.computeIfAbsent(videoId) {
            Collections.newSetFromMap(ConcurrentHashMap())
        }
        set.add(last)
    }

    fun clearFailedSources(videoId: String) {
        failedSourcesByVideo.remove(videoId)
    }

    private fun cacheAndReturn(videoId: String, result: StreamAudioResult): StreamAudioResult {
        streamCache[videoId] = result
        lastSourceByVideo[videoId] = result.sourceLabel
        return result
    }

    private fun extractViaNewPipe(videoId: String): StreamAudioResult {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
        extractor.fetchPage()

        val audioStreams: List<AudioStream> = extractor.audioStreams
            .filter { !it.content.isNullOrBlank() }

        if (audioStreams.isEmpty()) {
            throw IllegalStateException("No audio-only streams from NewPipe")
        }

        val maxKbps = preferredMaxKbps
        val eligibleStreams = audioStreams.filter { it.averageBitrate <= maxKbps }
            .ifEmpty { audioStreams }

        // Prefer VISIONOS streams (zero PO-token 403), then M4A/Opus by highest bitrate
        val rankedStreams = eligibleStreams.sortedWith(
            compareByDescending<AudioStream> { stream ->
                val url = stream.content.orEmpty()
                if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) 1 else 0
            }.thenByDescending { stream ->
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

        for (stream in rankedStreams.take(4)) {
            val streamUrl = stream.content ?: continue
            val isVisionOs = YoutubeParsingHelper.isVisionOsStreamingUrl(streamUrl)
            val matchedUa = if (isVisionOs) {
                YoutubeParsingHelper.getVisionOsUserAgent(Localization.DEFAULT)
            } else {
                OkHttpNewPipeDownloader.USER_AGENT
            }
            val extraHeaders = if (isVisionOs) {
                emptyMap()
            } else {
                mapOf(
                    "Origin" to "https://www.youtube.com",
                    "Referer" to "https://www.youtube.com/",
                )
            }

            if (verifyStreamPlayable(streamUrl, matchedUa, extraHeaders)) {
                return StreamAudioResult(
                    videoId = videoId,
                    audioUrl = streamUrl,
                    mimeType = stream.format?.mimeType ?: "audio/mp4",
                    bitrateKbps = stream.averageBitrate.coerceAtLeast(128),
                    contentLength = -1L,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = matchedUa,
                    extraHeaders = extraHeaders,
                    sourceLabel = SOURCE_NEWPIPE,
                )
            }
        }

        throw IllegalStateException("NewPipe stream URLs returned 403/error on playback probe")
    }

    private fun extractViaInnerTubeClient(
        videoId: String,
        profile: InnerTubeProfile,
        visitorData: String?,
    ): StreamAudioResult {
        val clientObj = JSONObject().apply {
            put("clientName", profile.clientName)
            put("clientVersion", profile.clientVersion)
            put("hl", "en")
            put("gl", "US")
            profile.clientScreen?.let { put("clientScreen", it) }
            profile.deviceMake?.let { put("deviceMake", it) }
            profile.deviceModel?.let { put("deviceModel", it) }
            profile.osName?.let { put("osName", it) }
            profile.osVersion?.let { put("osVersion", it) }
            profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
            if (!visitorData.isNullOrBlank()) {
                put("visitorData", visitorData)
            }
        }

        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", JSONObject().apply { put("client", clientObj) })
        }

        val requestBuilder = Request.Builder()
            .url(profile.endpointUrl)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", profile.userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("Origin", profile.origin)
            .header("Referer", "${profile.origin}/")
            .header("Accept-Language", "en-US,en;q=0.9")

        if (!visitorData.isNullOrBlank()) {
            requestBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        probeClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val root = JSONObject(response.body?.string().orEmpty())

            val playability = root.optJSONObject("playabilityStatus")
            val status = playability?.optString("status").orEmpty()
            val reason = playability?.optString("reason")
                ?.takeIf { it.isNotBlank() }
                ?: playability?.optJSONArray("messages")?.optString(0).orEmpty()

            val streamingData = root.optJSONObject("streamingData")
                ?: throw IllegalStateException(
                    if (status.isNotBlank()) "$status${if (reason.isNotBlank()) ": $reason" else ""}"
                    else "Missing streamingData",
                )

            val candidates = parseInnerTubeCandidates(streamingData)
            if (candidates.isEmpty()) {
                throw IllegalStateException(
                    if (status.isNotBlank() && status != "OK") "$status: $reason"
                    else "No direct audio formats",
                )
            }

            val expiresSec = streamingData.optString("expiresInSeconds").toLongOrNull() ?: 18_000L
            for (candidate in candidates.take(4)) {
                if (verifyStreamPlayable(candidate.url, profile.streamUserAgent, emptyMap())) {
                    return StreamAudioResult(
                        videoId = videoId,
                        audioUrl = candidate.url,
                        mimeType = candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        contentLength = candidate.contentLength,
                        expiresAtMs = System.currentTimeMillis() + (expiresSec * 1000L),
                        userAgent = profile.streamUserAgent,
                        extraHeaders = emptyMap(),
                        sourceLabel = profile.label,
                    )
                }
            }

            throw IllegalStateException("Candidate stream URLs rejected with 403/error")
        }
    }

    private fun parseInnerTubeCandidates(streamingData: JSONObject): List<AudioCandidate> {
        val adaptive = collectCandidatesFromArray(
            array = streamingData.optJSONArray("adaptiveFormats"),
            audioOnly = true,
        )
        val pool = if (adaptive.isNotEmpty()) {
            adaptive
        } else {
            collectCandidatesFromArray(
                array = streamingData.optJSONArray("formats"),
                audioOnly = false,
            )
        }
        return rankCandidates(pool)
    }

    private fun collectCandidatesFromArray(
        array: JSONArray?,
        audioOnly: Boolean,
    ): List<AudioCandidate> {
        if (array == null) return emptyList()
        val list = mutableListOf<AudioCandidate>()
        for (i in 0 until array.length()) {
            val fmt = array.optJSONObject(i) ?: continue
            val mime = fmt.optString("mimeType")
            if (audioOnly && !mime.startsWith("audio/", ignoreCase = true)) continue
            if (!audioOnly && mime.isBlank()) continue

            val directUrl = fmt.optString("url")
            if (directUrl.isBlank()) continue

            val audioTrackType = fmt.optJSONObject("audioTrack")?.optString("audioIsDefault")
            val isDefaultTrack = audioTrackType == null || audioTrackType.equals("true", ignoreCase = true)

            val bitrateBps = fmt.optInt("averageBitrate", fmt.optInt("bitrate", 128_000))
            val bitrateKbps = (bitrateBps / 1000).coerceAtLeast(48)
            val contentLength = fmt.optString("contentLength").toLongOrNull() ?: -1L
            val cleanMime = mime.substringBefore(";").ifBlank { "audio/mp4" }

            list += AudioCandidate(
                url = directUrl,
                mimeType = cleanMime,
                bitrateKbps = bitrateKbps,
                contentLength = contentLength,
                isDefaultTrack = isDefaultTrack,
                isAudioOnly = mime.startsWith("audio/", ignoreCase = true),
            )
        }
        return list
    }

    private fun rankCandidates(candidates: List<AudioCandidate>): List<AudioCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val maxKbps = preferredMaxKbps
        val eligible = candidates.filter { it.bitrateKbps <= maxKbps }
            .ifEmpty { candidates.sortedBy { it.bitrateKbps } }

        return eligible.sortedWith(
            compareByDescending<AudioCandidate> { it.isDefaultTrack }
                .thenByDescending { it.isAudioOnly }
                .thenByDescending { c ->
                    when {
                        c.mimeType.contains("mp4", ignoreCase = true) ||
                            c.mimeType.contains("m4a", ignoreCase = true) -> 2
                        c.mimeType.contains("webm", ignoreCase = true) ||
                            c.mimeType.contains("opus", ignoreCase = true) -> 1
                        else -> 0
                    }
                }
                .thenByDescending { it.bitrateKbps },
        )
    }

    /**
     * Verifies the candidate audio URL actually streams audio bytes on an ExoPlayer-identical
     * un-ranged `GET` request (reading the first 8 KB and closing immediately). This catches
     * PO-token / `n`-sig HTTP 403 Forbidden blocks that pass tiny range probes.
     */
    private fun verifyStreamPlayable(
        url: String,
        userAgent: String,
        extraHeaders: Map<String, String>,
    ): Boolean {
        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")

        extraHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }

        return runCatching {
            probeClient.newCall(requestBuilder.build()).execute().use { response ->
                val code = response.code
                val contentType = response.header("Content-Type").orEmpty()
                if ((code != 200 && code != 206) || contentType.contains("text/html", ignoreCase = true)) {
                    return@use false
                }
                val stream = response.body?.byteStream() ?: return@use false
                val buffer = ByteArray(8192)
                val read = stream.read(buffer)
                read > 0
            }
        }.getOrDefault(false)
    }

    private fun getOrFetchVisitorData(forceRefresh: Boolean): String? {
        val now = System.currentTimeMillis()
        val existing = cachedVisitorData
        if (!forceRefresh && !existing.isNullOrBlank() && now - visitorDataFetchedAtMs < VISITOR_TTL_MS) {
            return existing
        }

        val fetched = runCatching { fetchVisitorDataFromSwJs() }.getOrNull()
            ?: runCatching { fetchVisitorDataFromEndpoint() }.getOrNull()

        if (!fetched.isNullOrBlank()) {
            cachedVisitorData = fetched
            visitorDataFetchedAtMs = now
        }
        return fetched ?: existing
    }

    private fun fetchVisitorDataFromSwJs(): String? {
        val request = Request.Builder()
            .url("https://music.youtube.com/sw.js_data")
            .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
            .header("Cookie", "SOCS=CAI")
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            return VISITOR_DATA_REGEX.find(body)?.groupValues?.getOrNull(1)
        }
    }

    private fun fetchVisitorDataFromEndpoint(): String? {
        val payload = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20260804.16.00")
                            put("hl", "en")
                            put("gl", "US")
                        },
                    )
                },
            )
        }
        val request = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20260804.16.00")
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val root = JSONObject(response.body?.string().orEmpty())
            return root.optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
        }
    }

    private data class AudioCandidate(
        val url: String,
        val mimeType: String,
        val bitrateKbps: Int,
        val contentLength: Long,
        val isDefaultTrack: Boolean,
        val isAudioOnly: Boolean,
    )

    private data class InnerTubeProfile(
        val label: String,
        val endpointUrl: String,
        val origin: String,
        val clientName: String,
        val clientNameId: String,
        val clientVersion: String,
        val userAgent: String,
        val streamUserAgent: String = userAgent,
        val clientScreen: String? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
    )

    companion object {
        private const val TAG = "NewPipeStreamExtractor"
        private const val SOURCE_NEWPIPE = "NewPipeV27"
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L
        private const val EXPIRY_BUFFER_MS = 10 * 60 * 1000L
        private const val VISITOR_TTL_MS = 30 * 60 * 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VISITOR_DATA_REGEX = Regex("\"(Cg[a-zA-Z0-9_%-]{10,})\"")

        private const val VISIONOS_UA =
            "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; US)"

        private val INNERTUBE_PROFILES = listOf(
            // Primary PO-token-free client adopted by NewPipeExtractor v0.27.1
            InnerTubeProfile(
                label = "VISIONOS",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "VISIONOS",
                clientNameId = "101",
                clientVersion = "1.04",
                userAgent = VISIONOS_UA,
                streamUserAgent = VISIONOS_UA,
                clientScreen = "WATCH",
                deviceMake = "Apple",
                deviceModel = "RealityDevice17,1",
                osName = "visionOS",
                osVersion = "26.6.0.23O770",
            ),
            InnerTubeProfile(
                label = "ANDROID_VR_NOAUTH",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.43.32",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12; en_US; Quest 3; Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12",
                androidSdkVersion = 32,
            ),
            InnerTubeProfile(
                label = "ANDROID_VR",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.61.48",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32,
            ),
            InnerTubeProfile(
                label = "ANDROID_VR_MUSIC",
                endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://music.youtube.com",
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.65.10",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32,
            ),
            InnerTubeProfile(
                label = "ANDROID_TESTSUITE",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "ANDROID_TESTSUITE",
                clientNameId = "30",
                clientVersion = "1.9",
                userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 11) gzip",
                osName = "Android",
                osVersion = "11",
                androidSdkVersion = 30,
            ),
        )
    }
}
