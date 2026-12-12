package com.example.data.remote

import android.net.Uri
import android.util.Log
import com.example.domain.model.StreamAudioResult
import com.example.domain.model.StreamVideoResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.VideoStream
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts direct, ad-free audio-only stream URLs (`m4a` / `webm` / `opus`) from a YouTube
 * `videoId` on-device using NewPipe Extractor v0.27.1 (`VISIONOS` + updated `WEB` `n`-sig)
 * and official NewPipe `YoutubeHttpDataSource` playback headers (`POST {0x78, 0}`, `&rn=`,
 * `TE: trailers`, `Sec-Fetch-*`, and `getVisionOsUserAgent(null)`).
 */
@Singleton
class NewPipeStreamExtractor @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val streamCache = ConcurrentHashMap<String, StreamAudioResult>()
    private val videoStreamCache = ConcurrentHashMap<String, StreamVideoResult>()
    private val failedSourcesByVideo = ConcurrentHashMap<String, MutableSet<String>>()
    private val lastSourceByVideo = ConcurrentHashMap<String, String>()
    private val secureRandom = SecureRandom()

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

            // 3) Fallback for LOGIN_REQUIRED / datacenter/VPN IP bot-checks: public Piped & Invidious audio endpoints
            if (SOURCE_PIPED_INVIDIOUS !in skipped) {
                val fallbackResult = runCatching {
                    extractViaPipedOrInvidious(videoId)
                }.onFailure { err ->
                    val msg = "$SOURCE_PIPED_INVIDIOUS: ${err.message}"
                    errors += msg
                    Log.w(TAG, "Extraction failed [$msg] for $videoId")
                }.getOrNull()

                if (fallbackResult != null) {
                    return@withContext cacheAndReturn(videoId, fallbackResult)
                }
            }

            // If previously skipped sources caused all remaining sources to fail, reset once and retry NewPipe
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
        videoStreamCache.remove(videoId)
    }

    fun invalidateVideoCache(videoId: String) {
        videoStreamCache.remove(videoId)
    }

    /**
     * Extracts a direct, ad-free playable music video stream (up to [maxHeight]p, preferring
     * hardware-accelerated H.264/MP4) for YouTube Music-style Song/Video playback.
     */
    suspend fun extractBestVideoStream(
        videoId: String,
        maxHeight: Int = 720,
    ): StreamVideoResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        videoStreamCache[videoId]?.let { cached ->
            if (cached.expiresAtMs > now + EXPIRY_BUFFER_MS) {
                return@withContext cached
            }
        }

        val errors = mutableListOf<String>()

        // 1) NewPipe Extractor (videoOnlyStreams + muxed videoStreams)
        val newPipeVideo = runCatching {
            extractVideoViaNewPipe(videoId, maxHeight)
        }.onFailure { err ->
            val msg = "$SOURCE_NEWPIPE(video): ${err.message}"
            errors += msg
            Log.w(TAG, "Video extraction failed [$msg] for $videoId")
        }.getOrNull()
        if (newPipeVideo != null) {
            videoStreamCache[videoId] = newPipeVideo
            return@withContext newPipeVideo
        }

        // 2) Direct InnerTube client cascade
        var visitorData = getOrFetchVisitorData(forceRefresh = false)
        var refreshedVisitor = false
        for (profile in INNERTUBE_PROFILES) {
            val result = runCatching {
                extractVideoViaInnerTubeClient(videoId, profile, visitorData, maxHeight)
            }.onFailure { err ->
                val msg = "${profile.label}(video): ${err.message}"
                errors += msg
                Log.w(TAG, "Video extraction failed [$msg] for $videoId")
                if (!refreshedVisitor &&
                    err.message?.contains("LOGIN_REQUIRED", ignoreCase = true) == true
                ) {
                    refreshedVisitor = true
                    visitorData = getOrFetchVisitorData(forceRefresh = true)
                }
            }.getOrNull()
            if (result != null) {
                videoStreamCache[videoId] = result
                return@withContext result
            }
        }

        // 3) Piped / Invidious fallback
        val fallbackVideo = runCatching {
            extractVideoViaPipedOrInvidious(videoId, maxHeight)
        }.onFailure { err ->
            errors += "$SOURCE_PIPED_INVIDIOUS(video): ${err.message}"
        }.getOrNull()
        if (fallbackVideo != null) {
            videoStreamCache[videoId] = fallbackVideo
            return@withContext fallbackVideo
        }

        val summary = errors.take(2).joinToString(" | ").ifBlank { "No playable music video stream found" }
        throw IllegalStateException("Video unavailable ($summary)")
    }

    private fun extractVideoViaNewPipe(
        videoId: String,
        maxHeight: Int,
    ): StreamVideoResult {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
        extractor.fetchPage()

        val allStreams: List<VideoStream> = buildList {
            addAll(extractor.videoOnlyStreams.orEmpty())
            addAll(extractor.videoStreams.orEmpty())
        }.filter { !it.content.isNullOrBlank() }

        if (allStreams.isEmpty()) {
            throw IllegalStateException("No video streams from NewPipe")
        }

        val eligible = allStreams.filter { parseResolutionHeight(it.resolution, it.height) in 144..maxHeight }
            .ifEmpty { allStreams }

        val ranked = eligible.sortedWith(
            compareByDescending<VideoStream> { stream ->
                val url = stream.content.orEmpty()
                if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) 1 else 0
            }.thenByDescending { stream ->
                val mime = stream.format?.mimeType.orEmpty()
                val codec = stream.codec.orEmpty()
                when {
                    mime.contains("mp4", ignoreCase = true) &&
                        (codec.isBlank() || codec.contains("avc", ignoreCase = true)) -> 3
                    mime.contains("mp4", ignoreCase = true) -> 2
                    mime.contains("webm", ignoreCase = true) -> 1
                    else -> 0
                }
            }.thenByDescending { stream ->
                parseResolutionHeight(stream.resolution, stream.height)
            },
        )

        var lastCode = -1
        for (stream in ranked.take(5)) {
            val streamUrl = stream.content ?: continue
            val headersBundle = buildPlaybackHeadersForUrl(
                url = streamUrl,
                fallbackUserAgent = OkHttpNewPipeDownloader.USER_AGENT,
            )
            val probe = probeStream(
                url = streamUrl,
                userAgent = headersBundle.userAgent,
                extraHeaders = headersBundle.extraHeaders,
            )
            lastCode = probe.httpCode
            if (probe.playable) {
                val h = parseResolutionHeight(stream.resolution, stream.height).coerceAtLeast(360)
                val w = if (stream.width > 0) stream.width else (h * 16 / 9)
                val label = stream.resolution.takeIf { !it.isNullOrBlank() } ?: "${h}p"
                return StreamVideoResult(
                    videoId = videoId,
                    videoUrl = streamUrl,
                    mimeType = stream.format?.mimeType ?: "video/mp4",
                    qualityLabel = label,
                    height = h,
                    width = w,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = headersBundle.userAgent,
                    extraHeaders = headersBundle.extraHeaders,
                    sourceLabel = SOURCE_NEWPIPE,
                    usePostMethod = probe.usePostMethod,
                )
            }
        }
        throw IllegalStateException("NewPipe video URLs returned HTTP $lastCode")
    }

    private fun extractVideoViaInnerTubeClient(
        videoId: String,
        profile: InnerTubeProfile,
        visitorData: String?,
        maxHeight: Int,
    ): StreamVideoResult {
        val cpn = generateCpn()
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
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        }
        val contextObj = JSONObject().apply {
            put("client", clientObj)
            profile.embedUrl?.let { embed ->
                put("thirdParty", JSONObject().apply { put("embedUrl", embed) })
            }
        }
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("cpn", cpn)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", contextObj)
        }

        val requestBuilder = Request.Builder()
            .url(profile.endpointUrl)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", profile.userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("X-Goog-Api-Format-Version", "2")
            .header("Accept-Language", "en-US,en;q=0.9")

        if (profile.sendOriginHeaders) {
            requestBuilder
                .header("Origin", profile.origin)
                .header("Referer", "${profile.origin}/")
        }
        if (!visitorData.isNullOrBlank()) {
            requestBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        probeClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val root = JSONObject(response.body?.string().orEmpty())
            val streamingData = root.optJSONObject("streamingData")
                ?: throw IllegalStateException("Missing streamingData")

            val candidates = buildList {
                collectVideoCandidatesFromArray(streamingData.optJSONArray("adaptiveFormats"), this)
                collectVideoCandidatesFromArray(streamingData.optJSONArray("formats"), this)
            }
            if (candidates.isEmpty()) throw IllegalStateException("No direct video formats")

            val ranked = rankVideoCandidates(candidates, maxHeight)
            val expiresSec = streamingData.optString("expiresInSeconds").toLongOrNull() ?: 18_000L
            var lastCode = -1
            for (c in ranked.take(5)) {
                val urlWithCpn = if (!c.url.contains("cpn=")) "${c.url}&cpn=$cpn" else c.url
                val headersBundle = buildPlaybackHeadersForUrl(
                    url = urlWithCpn,
                    fallbackUserAgent = profile.streamUserAgent,
                )
                val probe = probeStream(
                    url = urlWithCpn,
                    userAgent = headersBundle.userAgent,
                    extraHeaders = headersBundle.extraHeaders,
                )
                lastCode = probe.httpCode
                if (probe.playable) {
                    return StreamVideoResult(
                        videoId = videoId,
                        videoUrl = urlWithCpn,
                        mimeType = c.mimeType,
                        qualityLabel = c.qualityLabel,
                        height = c.height,
                        width = c.width,
                        expiresAtMs = System.currentTimeMillis() + (expiresSec * 1000L),
                        userAgent = headersBundle.userAgent,
                        extraHeaders = headersBundle.extraHeaders,
                        sourceLabel = profile.label,
                        usePostMethod = probe.usePostMethod,
                    )
                }
            }
            throw IllegalStateException("Video candidate URLs returned HTTP $lastCode")
        }
    }

    private fun extractVideoViaPipedOrInvidious(
        videoId: String,
        maxHeight: Int,
    ): StreamVideoResult {
        var lastError = "No fallback video instance responded"
        for (baseUrl in PIPED_INSTANCES) {
            val res = runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/streams/$videoId")
                    .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                probeClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    val root = JSONObject(response.body?.string().orEmpty())
                    val arr = root.optJSONArray("videoStreams") ?: throw IllegalStateException("No videoStreams")
                    val list = mutableListOf<VideoCandidate>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val url = item.optString("url")
                        if (url.isBlank()) continue
                        val mime = item.optString("mimeType", "video/mp4")
                        val h = parseResolutionHeight(item.optString("quality"), item.optInt("height", 360))
                        val w = item.optInt("width", h * 16 / 9).coerceAtLeast(320)
                        list += VideoCandidate(
                            url = url,
                            mimeType = mime.substringBefore(";").ifBlank { "video/mp4" },
                            codec = item.optString("codec"),
                            qualityLabel = item.optString("quality").ifBlank { "${h}p" },
                            height = h,
                            width = w,
                            isVideoOnly = item.optBoolean("videoOnly", true),
                        )
                    }
                    pickPlayableFallbackVideo(videoId, rankVideoCandidates(list, maxHeight))
                }
            }.onFailure { lastError = "Piped($baseUrl): ${it.message}" }.getOrNull()
            if (res != null) return res
        }

        for (baseUrl in INVIDIOUS_INSTANCES) {
            val res = runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/videos/$videoId?local=true")
                    .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                probeClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    val root = JSONObject(response.body?.string().orEmpty())
                    val formats = root.optJSONArray("adaptiveFormats")
                        ?: throw IllegalStateException("No adaptiveFormats")
                    val list = mutableListOf<VideoCandidate>()
                    for (i in 0 until formats.length()) {
                        val item = formats.optJSONObject(i) ?: continue
                        val type = item.optString("type")
                        if (!type.startsWith("video/", ignoreCase = true)) continue
                        var url = item.optString("url")
                        if (url.isBlank()) continue
                        if (url.startsWith("/")) url = "$baseUrl$url"
                        val quality = item.optString("qualityLabel", item.optString("resolution"))
                        val h = parseResolutionHeight(quality, 360)
                        list += VideoCandidate(
                            url = url,
                            mimeType = type.substringBefore(";").ifBlank { "video/mp4" },
                            codec = type,
                            qualityLabel = quality.ifBlank { "${h}p" },
                            height = h,
                            width = h * 16 / 9,
                            isVideoOnly = true,
                        )
                    }
                    pickPlayableFallbackVideo(videoId, rankVideoCandidates(list, maxHeight))
                }
            }.onFailure { lastError = "Invidious($baseUrl): ${it.message}" }.getOrNull()
            if (res != null) return res
        }
        throw IllegalStateException(lastError)
    }

    private fun pickPlayableFallbackVideo(
        videoId: String,
        candidates: List<VideoCandidate>,
    ): StreamVideoResult? {
        for (c in candidates.take(4)) {
            val probe = probeStream(
                url = c.url,
                userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                extraHeaders = emptyMap(),
            )
            if (probe.playable) {
                return StreamVideoResult(
                    videoId = videoId,
                    videoUrl = c.url,
                    mimeType = c.mimeType,
                    qualityLabel = c.qualityLabel,
                    height = c.height,
                    width = c.width,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                    extraHeaders = emptyMap(),
                    sourceLabel = SOURCE_PIPED_INVIDIOUS,
                    usePostMethod = probe.usePostMethod,
                )
            }
        }
        return null
    }

    private fun collectVideoCandidatesFromArray(
        array: JSONArray?,
        out: MutableList<VideoCandidate>,
    ) {
        if (array == null) return
        for (i in 0 until array.length()) {
            val fmt = array.optJSONObject(i) ?: continue
            val rawMime = fmt.optString("mimeType")
            if (!rawMime.startsWith("video/", ignoreCase = true)) continue
            val url = fmt.optString("url")
            if (url.isBlank()) continue
            val height = fmt.optInt("height", 0).takeIf { it > 0 }
                ?: parseResolutionHeight(fmt.optString("qualityLabel"), 360)
            val width = fmt.optInt("width", height * 16 / 9).coerceAtLeast(320)
            val label = fmt.optString("qualityLabel").ifBlank { "${height}p" }
            out += VideoCandidate(
                url = url,
                mimeType = rawMime.substringBefore(";").ifBlank { "video/mp4" },
                codec = rawMime,
                qualityLabel = label,
                height = height,
                width = width,
                isVideoOnly = !fmt.has("audioQuality"),
            )
        }
    }

    private fun rankVideoCandidates(
        candidates: List<VideoCandidate>,
        maxHeight: Int,
    ): List<VideoCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val eligible = candidates.filter { it.height in 144..maxHeight }
            .ifEmpty { candidates.sortedBy { it.height } }

        return eligible.sortedWith(
            compareByDescending<VideoCandidate> { c ->
                val isMp4 = c.mimeType.contains("mp4", ignoreCase = true)
                val isAvc = c.codec.contains("avc", ignoreCase = true)
                when {
                    isMp4 && isAvc -> 3
                    isMp4 -> 2
                    c.mimeType.contains("webm", ignoreCase = true) -> 1
                    else -> 0
                }
            }.thenByDescending { it.isVideoOnly }
                .thenByDescending { it.height },
        )
    }

    private fun parseResolutionHeight(resolution: String?, fallbackHeight: Int): Int {
        if (fallbackHeight > 0) return fallbackHeight
        val digits = resolution.orEmpty().takeWhile { it.isDigit() }.toIntOrNull()
        return digits ?: 360
    }

    private data class VideoCandidate(
        val url: String,
        val mimeType: String,
        val codec: String,
        val qualityLabel: String,
        val height: Int,
        val width: Int,
        val isVideoOnly: Boolean,
    )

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

        var lastProbeCode = -1
        for (stream in rankedStreams.take(4)) {
            val streamUrl = stream.content ?: continue
            val headersBundle = buildPlaybackHeadersForUrl(
                url = streamUrl,
                fallbackUserAgent = OkHttpNewPipeDownloader.USER_AGENT,
            )

            val probeResult = probeStream(
                url = streamUrl,
                userAgent = headersBundle.userAgent,
                extraHeaders = headersBundle.extraHeaders,
            )
            lastProbeCode = probeResult.httpCode
            if (probeResult.playable) {
                return StreamAudioResult(
                    videoId = videoId,
                    audioUrl = streamUrl,
                    mimeType = stream.format?.mimeType ?: "audio/mp4",
                    bitrateKbps = stream.averageBitrate.coerceAtLeast(128),
                    contentLength = -1L,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = headersBundle.userAgent,
                    extraHeaders = headersBundle.extraHeaders,
                    sourceLabel = SOURCE_NEWPIPE,
                    usePostMethod = probeResult.usePostMethod,
                )
            }
        }

        throw IllegalStateException("NewPipe stream URLs returned HTTP $lastProbeCode on probe")
    }

    private fun extractViaInnerTubeClient(
        videoId: String,
        profile: InnerTubeProfile,
        visitorData: String?,
    ): StreamAudioResult {
        val cpn = generateCpn()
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

        val contextObj = JSONObject().apply {
            put("client", clientObj)
            profile.embedUrl?.let { embed ->
                put("thirdParty", JSONObject().apply { put("embedUrl", embed) })
            }
        }

        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("cpn", cpn)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", contextObj)
        }

        val requestBuilder = Request.Builder()
            .url(profile.endpointUrl)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", profile.userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("X-Goog-Api-Format-Version", "2")
            .header("Accept-Language", "en-US,en;q=0.9")

        if (profile.sendOriginHeaders) {
            requestBuilder
                .header("Origin", profile.origin)
                .header("Referer", "${profile.origin}/")
        }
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
            var lastProbeCode = -1
            for (candidate in candidates.take(4)) {
                val urlWithCpn = if (!candidate.url.contains("cpn=")) {
                    "${candidate.url}&cpn=$cpn"
                } else {
                    candidate.url
                }
                val headersBundle = buildPlaybackHeadersForUrl(
                    url = urlWithCpn,
                    fallbackUserAgent = profile.streamUserAgent,
                )
                val probeResult = probeStream(
                    url = urlWithCpn,
                    userAgent = headersBundle.userAgent,
                    extraHeaders = headersBundle.extraHeaders,
                )
                lastProbeCode = probeResult.httpCode
                if (probeResult.playable) {
                    return StreamAudioResult(
                        videoId = videoId,
                        audioUrl = urlWithCpn,
                        mimeType = candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        contentLength = candidate.contentLength,
                        expiresAtMs = System.currentTimeMillis() + (expiresSec * 1000L),
                        userAgent = headersBundle.userAgent,
                        extraHeaders = headersBundle.extraHeaders,
                        sourceLabel = profile.label,
                        usePostMethod = probeResult.usePostMethod,
                    )
                }
            }

            throw IllegalStateException("Candidate stream URLs returned HTTP $lastProbeCode")
        }
    }

    /**
     * Fallback extractor for cloud/VPN/carrier-NAT IPs flagged by YouTube with `LOGIN_REQUIRED`.
     * Queries public Piped and Invidious audio endpoints and verifies the returned stream URL.
     */
    private fun extractViaPipedOrInvidious(videoId: String): StreamAudioResult {
        var lastError = "No fallback instance responded"

        // 1) Try Piped API instances
        for (baseUrl in PIPED_INSTANCES) {
            val result = runCatching {
                val request = Request.Builder()
                    .url("$baseUrl/streams/$videoId")
                    .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()

                probeClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    val audioArray = root.optJSONArray("audioStreams")
                        ?: throw IllegalStateException("No audioStreams")
                    val candidates = mutableListOf<AudioCandidate>()
                    for (i in 0 until audioArray.length()) {
                        val item = audioArray.optJSONObject(i) ?: continue
                        val url = item.optString("url")
                        if (url.isBlank()) continue
                        val mime = item.optString("mimeType", "audio/mp4").substringBefore(";")
                        val bitrateBps = item.optInt("bitrate", 128_000)
                        val contentLength = item.optLong("contentLength", -1L)
                        candidates += AudioCandidate(
                            url = url,
                            mimeType = mime.ifBlank { "audio/mp4" },
                            bitrateKbps = (bitrateBps / 1000).coerceAtLeast(48),
                            contentLength = contentLength,
                            isDefaultTrack = true,
                            isAudioOnly = true,
                        )
                    }
                    pickPlayableFallbackCandidate(videoId, rankCandidates(candidates))
                }
            }.onFailure { err ->
                lastError = "Piped($baseUrl): ${err.message}"
            }.getOrNull()

            if (result != null) return result
        }

        // 2) Try Invidious API instances (preferring local proxied stream URLs when IP is flagged)
        for (baseUrl in INVIDIOUS_INSTANCES) {
            val result = runCatching {
                val request = Request.Builder()
                    .url("$baseUrl/api/v1/videos/$videoId?local=true")
                    .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()

                probeClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    val formats = root.optJSONArray("adaptiveFormats")
                        ?: throw IllegalStateException("No adaptiveFormats")
                    val candidates = mutableListOf<AudioCandidate>()
                    for (i in 0 until formats.length()) {
                        val item = formats.optJSONObject(i) ?: continue
                        val type = item.optString("type")
                        if (!type.startsWith("audio/", ignoreCase = true)) continue
                        var url = item.optString("url")
                        if (url.isBlank()) continue
                        if (url.startsWith("/")) {
                            url = "$baseUrl$url"
                        }
                        val bitrateBps = item.optString("bitrate").toIntOrNull() ?: 128_000
                        val contentLength = item.optString("clen").toLongOrNull() ?: -1L
                        candidates += AudioCandidate(
                            url = url,
                            mimeType = type.substringBefore(";").ifBlank { "audio/mp4" },
                            bitrateKbps = (bitrateBps / 1000).coerceAtLeast(48),
                            contentLength = contentLength,
                            isDefaultTrack = true,
                            isAudioOnly = true,
                        )
                    }
                    pickPlayableFallbackCandidate(videoId, rankCandidates(candidates))
                }
            }.onFailure { err ->
                lastError = "Invidious($baseUrl): ${err.message}"
            }.getOrNull()

            if (result != null) return result
        }

        throw IllegalStateException(lastError)
    }

    private fun pickPlayableFallbackCandidate(
        videoId: String,
        candidates: List<AudioCandidate>,
    ): StreamAudioResult? {
        for (candidate in candidates.take(3)) {
            val probeResult = probeStream(
                url = candidate.url,
                userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                extraHeaders = emptyMap(),
            )
            if (probeResult.playable) {
                return StreamAudioResult(
                    videoId = videoId,
                    audioUrl = candidate.url,
                    mimeType = candidate.mimeType,
                    bitrateKbps = candidate.bitrateKbps,
                    contentLength = candidate.contentLength,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                    extraHeaders = emptyMap(),
                    sourceLabel = SOURCE_PIPED_INVIDIOUS,
                    usePostMethod = probeResult.usePostMethod,
                )
            }
        }
        return null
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
     * Probes the candidate URL using official NewPipe's `POST {0x78, 0}` + `&rn=0` + `Range: bytes=0-65535`
     * + `TE: trailers` protocol first, then falls back to `GET` if needed, verifying real audio bytes
     * are delivered without HTTP 403.
     */
    private fun probeStream(
        url: String,
        userAgent: String,
        extraHeaders: Map<String, String>,
    ): ProbeResult {
        val isVideoPlayback = runCatching {
            Uri.parse(url).path?.startsWith("/videoplayback") == true
        }.getOrDefault(false)

        val probeUrl = if (isVideoPlayback && !url.contains("&rn=")) {
            "$url&rn=0"
        } else {
            url
        }

        // 1) Try official NewPipe POST {0x78, 0} first for /videoplayback URLs
        if (isVideoPlayback) {
            val postCode = executeStreamProbe(
                url = probeUrl,
                userAgent = userAgent,
                extraHeaders = extraHeaders,
                usePost = true,
            )
            if (postCode == 200 || postCode == 206) {
                return ProbeResult(playable = true, usePostMethod = true, httpCode = postCode)
            }
        }

        // 2) Fallback: test standard GET
        val getCode = executeStreamProbe(
            url = probeUrl,
            userAgent = userAgent,
            extraHeaders = extraHeaders,
            usePost = false,
        )
        return ProbeResult(
            playable = getCode == 200 || getCode == 206,
            usePostMethod = false,
            httpCode = getCode,
        )
    }

    private fun executeStreamProbe(
        url: String,
        userAgent: String,
        extraHeaders: Map<String, String>,
        usePost: Boolean,
    ): Int {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-65535")
            .header("TE", "trailers")

        extraHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }

        if (usePost) {
            requestBuilder.post(YOUTUBE_POST_BODY.toRequestBody(null))
        } else {
            requestBuilder.get()
        }

        return runCatching {
            probeClient.newCall(requestBuilder.build()).execute().use { response ->
                val code = response.code
                val contentType = response.header("Content-Type").orEmpty()
                if ((code != 200 && code != 206) || contentType.contains("text/html", ignoreCase = true)) {
                    return@use code
                }
                val stream = response.body?.byteStream() ?: return@use -1
                val buffer = ByteArray(8192)
                val read = stream.read(buffer)
                if (read > 0) code else -1
            }
        }.getOrDefault(-1)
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

    private fun generateCpn(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        return buildString(16) {
            repeat(16) {
                append(chars[secureRandom.nextInt(chars.length)])
            }
        }
    }

    private data class ProbeResult(
        val playable: Boolean,
        val usePostMethod: Boolean,
        val httpCode: Int,
    )

    private data class PlaybackHeadersBundle(
        val userAgent: String,
        val extraHeaders: Map<String, String>,
    )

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
        val sendOriginHeaders: Boolean = false,
        val embedUrl: String? = null,
    )

    companion object {
        private const val TAG = "NewPipeStreamExtractor"
        private const val SOURCE_NEWPIPE = "NewPipeV27"
        private const val SOURCE_PIPED_INVIDIOUS = "FallbackRelay"
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L
        private const val EXPIRY_BUFFER_MS = 10 * 60 * 1000L
        private const val VISITOR_TTL_MS = 30 * 60 * 1000L
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VISITOR_DATA_REGEX = Regex("\"(Cg[a-zA-Z0-9_%-]{10,})\"")

        /** Official 2-byte POST payload used by YouTube clients & NewPipe `YoutubeHttpDataSource`. */
        val YOUTUBE_POST_BODY: ByteArray = byteArrayOf(0x78, 0x00)

        /**
         * Builds the exact `User-Agent` and CORS headers required by YouTube `googlevideo.com`
         * matching NewPipe's `YoutubeHttpDataSource.makeConnection(...)`.
         */
        private fun buildPlaybackHeadersForUrl(
            url: String,
            fallbackUserAgent: String,
        ): PlaybackHeadersBundle {
            return when {
                YoutubeParsingHelper.isVisionOsStreamingUrl(url) -> PlaybackHeadersBundle(
                    userAgent = YoutubeParsingHelper.getVisionOsUserAgent(null),
                    extraHeaders = emptyMap(),
                )
                YoutubeParsingHelper.isWebStreamingUrl(url) -> PlaybackHeadersBundle(
                    userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                    extraHeaders = mapOf(
                        "Origin" to YOUTUBE_ORIGIN,
                        "Referer" to YOUTUBE_ORIGIN,
                        "Sec-Fetch-Dest" to "empty",
                        "Sec-Fetch-Mode" to "cors",
                        "Sec-Fetch-Site" to "cross-site",
                    ),
                )
                else -> PlaybackHeadersBundle(
                    userAgent = fallbackUserAgent,
                    extraHeaders = emptyMap(),
                )
            }
        }

        private val INNERTUBE_PROFILES = listOf(
            // Primary PO-token-free client matching NewPipeExtractor v0.27.1
            InnerTubeProfile(
                label = "VISIONOS",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "VISIONOS",
                clientNameId = "101",
                clientVersion = "1.04",
                userAgent = YoutubeParsingHelper.getVisionOsUserAgent(null),
                streamUserAgent = YoutubeParsingHelper.getVisionOsUserAgent(null),
                clientScreen = "WATCH",
                deviceMake = "Apple",
                deviceModel = "RealityDevice17,1",
                osName = "visionOS",
                osVersion = "26.6.0.23O770",
                sendOriginHeaders = false,
            ),
            InnerTubeProfile(
                label = "ANDROID_VR_NOAUTH",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.43.32",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12; en_US; Quest 3; Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12",
                androidSdkVersion = 32,
                sendOriginHeaders = false,
            ),
            InnerTubeProfile(
                label = "ANDROID_VR",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.61.48",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32,
                sendOriginHeaders = false,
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
                sendOriginHeaders = true,
            ),
            InnerTubeProfile(
                label = "WEB_EMBEDDED_PLAYER",
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "WEB_EMBEDDED_PLAYER",
                clientNameId = "56",
                clientVersion = "1.20250501.01.00",
                userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                streamUserAgent = OkHttpNewPipeDownloader.USER_AGENT,
                clientScreen = "EMBED",
                sendOriginHeaders = true,
                embedUrl = "https://www.youtube.com/",
            ),
            InnerTubeProfile(
                label = "TVHTML5_EMBED",
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientNameId = "85",
                clientVersion = "2.0",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/6.0 TV Safari/538.1",
                clientScreen = "EMBED",
                sendOriginHeaders = true,
                embedUrl = "https://www.youtube.com/",
            ),
            InnerTubeProfile(
                label = "IOS",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "IOS",
                clientNameId = "5",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82",
                sendOriginHeaders = false,
            ),
            InnerTubeProfile(
                label = "ANDROID_TESTSUITE",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = YOUTUBE_ORIGIN,
                clientName = "ANDROID_TESTSUITE",
                clientNameId = "30",
                clientVersion = "1.9",
                userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 11) gzip",
                osName = "Android",
                osVersion = "11",
                androidSdkVersion = 30,
                sendOriginHeaders = false,
            ),
        )

        private val PIPED_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.leptons.xyz",
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://inv.nadeko.net",
            "https://yewtu.be",
            "https://invidious.nerdvpn.de",
            "https://inv.tux.pizza",
        )
    }
}
