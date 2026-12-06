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
import org.schabi.newpipe.extractor.stream.AudioStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts direct, ad-free audio-only stream URLs (`m4a` / `webm` / `opus`) from a YouTube
 * `videoId` on-device using a resilient multi-client cascade:
 *
 * 1. InnerTube `ANDROID_VR` (Quest 3) with dynamic `visitorData`
 * 2. InnerTube `IOS` (iPhone 16) with dynamic `visitorData`
 * 3. NewPipe Extractor (`ServiceList.YouTube.getStreamExtractor`) with JS signature deciphering
 * 4. InnerTube `ANDROID_VR` via `music.youtube.com`
 * 5. InnerTube `TVHTML5_SIMPLY_EMBEDDED_PLAYER`
 * 6. InnerTube `ANDROID_TESTSUITE`
 * 7. InnerTube `WEB_EMBEDDED_PLAYER`
 * 8. Last-resort public open-source Piped / Invidious fallback (handles bot-blocked cloud/VPN IPs)
 *
 * Every resolved stream URL is verified with a lightweight 1 KB range probe using its matching
 * `User-Agent` before being returned to Media3/ExoPlayer.
 */
@Singleton
class NewPipeStreamExtractor @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val streamCache = ConcurrentHashMap<String, StreamAudioResult>()

    private val probeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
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

            val errors = mutableListOf<String>()
            var visitorData = getOrFetchVisitorData(forceRefresh = false)
            var refreshedVisitorData = false

            // 1) Primary fast direct InnerTube clients (ANDROID_VR & IOS)
            for (profile in PRIMARY_INNERTUBE_PROFILES) {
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
                    streamCache[videoId] = result
                    return@withContext result
                }
            }

            // 2) Full NewPipe Extractor (handles JS signature deciphering & n-param deobfuscation)
            val newPipeResult = runCatching {
                extractViaNewPipe(videoId)
            }.onFailure { err ->
                val msg = "NewPipe: ${err.message}"
                errors += msg
                Log.w(TAG, "Extraction failed [$msg] for $videoId")
            }.getOrNull()

            if (newPipeResult != null) {
                streamCache[videoId] = newPipeResult
                return@withContext newPipeResult
            }

            // 3) Secondary InnerTube clients (Music VR, TV Embedded, Android Testsuite, Web Embedded)
            for (profile in SECONDARY_INNERTUBE_PROFILES) {
                val result = runCatching {
                    extractViaInnerTubeClient(videoId, profile, visitorData)
                }.onFailure { err ->
                    val msg = "${profile.label}: ${err.message}"
                    errors += msg
                    Log.w(TAG, "Extraction failed [$msg] for $videoId")
                }.getOrNull()

                if (result != null) {
                    streamCache[videoId] = result
                    return@withContext result
                }
            }

            // 4) Last-resort resilience for bot-blocked / cloud / VPN IPs via public Piped & Invidious
            val fallbackResult = runCatching {
                extractViaOpenSourceFallbacks(videoId)
            }.onFailure { err ->
                val msg = "OpenFallback: ${err.message}"
                errors += msg
                Log.w(TAG, "Extraction failed [$msg] for $videoId")
            }.getOrNull()

            if (fallbackResult != null) {
                streamCache[videoId] = fallbackResult
                return@withContext fallbackResult
            }

            val summary = errors.take(3).joinToString(" | ").ifBlank { "No playable audio stream found" }
            throw IllegalStateException("Could not load audio for $videoId ($summary)")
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

        val rankedStreams = eligibleStreams.sortedWith(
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

        for (stream in rankedStreams.take(3)) {
            val streamUrl = stream.content ?: continue
            if (verifyStreamPlayable(streamUrl, OkHttpNewPipeDownloader.USER_AGENT)) {
                return StreamAudioResult(
                    videoId = videoId,
                    audioUrl = streamUrl,
                    mimeType = stream.format?.mimeType ?: "audio/mp4",
                    bitrateKbps = stream.averageBitrate.coerceAtLeast(128),
                    contentLength = -1L,
                    expiresAtMs = System.currentTimeMillis() + DEFAULT_TTL_MS,
                    userAgent = OkHttpNewPipeDownloader.USER_AGENT,
                )
            }
        }

        throw IllegalStateException("NewPipe stream URLs returned HTTP error for $videoId")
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
            if (profile.isEmbedded) {
                put(
                    "thirdParty",
                    JSONObject().apply {
                        put("embedUrl", "https://www.youtube.com/")
                    },
                )
            }
        }

        val payload = JSONObject().apply {
            put("videoId", videoId)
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
            val bodyText = response.body?.string().orEmpty()
            val root = JSONObject(bodyText)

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
            for (candidate in candidates.take(3)) {
                if (verifyStreamPlayable(candidate.url, profile.userAgent)) {
                    return StreamAudioResult(
                        videoId = videoId,
                        audioUrl = candidate.url,
                        mimeType = candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        contentLength = candidate.contentLength,
                        expiresAtMs = System.currentTimeMillis() + (expiresSec * 1000L),
                        userAgent = profile.userAgent,
                    )
                }
            }

            throw IllegalStateException("Candidate stream URLs rejected by CDN")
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
            // Muxed fallback (e.g. mp4 with audio+video) — Media3 plays audio cleanly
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

            // Skip DRC or descriptive/dubbed tracks when original audio exists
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
     * Last-resort open-source Piped & Invidious audio extraction used ONLY when all direct
     * YouTube InnerTube & NewPipe clients fail (for example on bot-blocked cloud/VPN IPs).
     */
    private fun extractViaOpenSourceFallbacks(videoId: String): StreamAudioResult {
        val lastErrors = mutableListOf<String>()

        for (baseUrl in PIPED_INSTANCES) {
            val result = runCatching {
                extractViaPiped(baseUrl, videoId)
            }.onFailure { err ->
                lastErrors += "Piped($baseUrl): ${err.message}"
            }.getOrNull()
            if (result != null) return result
        }

        for (baseUrl in INVIDIOUS_INSTANCES) {
            val result = runCatching {
                extractViaInvidious(baseUrl, videoId)
            }.onFailure { err ->
                lastErrors += "Invidious($baseUrl): ${err.message}"
            }.getOrNull()
            if (result != null) return result
        }

        throw IllegalStateException(
            lastErrors.firstOrNull() ?: "All public fallback instances failed",
        )
    }

    private fun extractViaPiped(baseUrl: String, videoId: String): StreamAudioResult {
        val request = Request.Builder()
            .url("$baseUrl/streams/$videoId")
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val root = JSONObject(response.body?.string().orEmpty())
            val audioStreams = root.optJSONArray("audioStreams")
                ?: throw IllegalStateException("No audioStreams in Piped response")

            val candidates = mutableListOf<AudioCandidate>()
            for (i in 0 until audioStreams.length()) {
                val obj = audioStreams.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.isBlank()) continue
                val mime = obj.optString("mimeType", "audio/mp4").substringBefore(";")
                val bitrateBps = obj.optInt("bitrate", 128_000)
                val bitrateKbps = (bitrateBps / 1000).coerceAtLeast(48)
                val length = obj.optLong("contentLength", -1L)
                candidates += AudioCandidate(
                    url = url,
                    mimeType = mime,
                    bitrateKbps = bitrateKbps,
                    contentLength = length,
                    isDefaultTrack = true,
                    isAudioOnly = true,
                )
            }

            for (candidate in rankCandidates(candidates).take(3)) {
                if (verifyStreamPlayable(candidate.url, DESKTOP_USER_AGENT)) {
                    return StreamAudioResult(
                        videoId = videoId,
                        audioUrl = candidate.url,
                        mimeType = candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        contentLength = candidate.contentLength,
                        expiresAtMs = System.currentTimeMillis() + FALLBACK_TTL_MS,
                        userAgent = DESKTOP_USER_AGENT,
                    )
                }
            }
            throw IllegalStateException("Piped audio stream probe failed")
        }
    }

    private fun extractViaInvidious(baseUrl: String, videoId: String): StreamAudioResult {
        val request = Request.Builder()
            .url("$baseUrl/api/v1/videos/$videoId")
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val root = JSONObject(response.body?.string().orEmpty())
            val adaptiveFormats = root.optJSONArray("adaptiveFormats")
                ?: throw IllegalStateException("No adaptiveFormats in Invidious response")

            val candidates = mutableListOf<AudioCandidate>()
            for (i in 0 until adaptiveFormats.length()) {
                val obj = adaptiveFormats.optJSONObject(i) ?: continue
                val type = obj.optString("type")
                if (!type.startsWith("audio/", ignoreCase = true)) continue
                val rawUrl = obj.optString("url")
                val itag = obj.optString("itag")
                val bitrateBps = obj.optString("bitrate").toIntOrNull() ?: 128_000
                val bitrateKbps = (bitrateBps / 1000).coerceAtLeast(48)
                val length = obj.optString("clen").toLongOrNull() ?: -1L
                val cleanMime = type.substringBefore(";").ifBlank { "audio/mp4" }

                if (rawUrl.isNotBlank()) {
                    candidates += AudioCandidate(
                        url = rawUrl,
                        mimeType = cleanMime,
                        bitrateKbps = bitrateKbps,
                        contentLength = length,
                        isDefaultTrack = true,
                        isAudioOnly = true,
                    )
                }
                if (itag.isNotBlank()) {
                    candidates += AudioCandidate(
                        url = "$baseUrl/latest_version?id=$videoId&itag=$itag&local=true",
                        mimeType = cleanMime,
                        bitrateKbps = bitrateKbps,
                        contentLength = length,
                        isDefaultTrack = false,
                        isAudioOnly = true,
                    )
                }
            }

            for (candidate in rankCandidates(candidates).take(4)) {
                if (verifyStreamPlayable(candidate.url, DESKTOP_USER_AGENT)) {
                    return StreamAudioResult(
                        videoId = videoId,
                        audioUrl = candidate.url,
                        mimeType = candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        contentLength = candidate.contentLength,
                        expiresAtMs = System.currentTimeMillis() + FALLBACK_TTL_MS,
                        userAgent = DESKTOP_USER_AGENT,
                    )
                }
            }
            throw IllegalStateException("Invidious audio stream probe failed")
        }
    }

    /**
     * Verifies the candidate audio URL actually serves media bytes (HTTP 200 or 206, non-HTML)
     * with the matching `User-Agent`, catching 403/404/410 CDN blocks before ExoPlayer opens it.
     */
    private fun verifyStreamPlayable(url: String, userAgent: String): Boolean {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-1023")
            .header("Accept", "*/*")
            .build()

        return runCatching {
            probeClient.newCall(request).execute().use { response ->
                val code = response.code
                val contentType = response.header("Content-Type").orEmpty()
                val okStatus = code == 200 || code == 206
                val notHtml = !contentType.contains("text/html", ignoreCase = true)
                okStatus && notHtml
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
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Cookie", "SOCS=CAI")
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            val match = VISITOR_DATA_REGEX.find(body)
            return match?.groupValues?.getOrNull(1)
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
                            put("clientVersion", "1.20250317.01.00")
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
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20250317.01.00")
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
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
        val isEmbedded: Boolean = false,
    )

    companion object {
        private const val TAG = "NewPipeStreamExtractor"
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L
        private const val FALLBACK_TTL_MS = 2 * 60 * 60 * 1000L
        private const val EXPIRY_BUFFER_MS = 10 * 60 * 1000L
        private const val VISITOR_TTL_MS = 30 * 60 * 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VISITOR_DATA_REGEX = Regex("\"(Cg[a-zA-Z0-9_%-]{10,})\"")

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        private val PRIMARY_INNERTUBE_PROFILES = listOf(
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
                label = "IOS",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "IOS",
                clientNameId = "5",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82",
            ),
        )

        private val SECONDARY_INNERTUBE_PROFILES = listOf(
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
                label = "TV_EMBEDDED",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientNameId = "85",
                clientVersion = "2.0",
                userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                isEmbedded = true,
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
            InnerTubeProfile(
                label = "WEB_EMBEDDED",
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
                clientName = "WEB_EMBEDDED_PLAYER",
                clientNameId = "56",
                clientVersion = "1.20250317.01.00",
                userAgent = DESKTOP_USER_AGENT,
                isEmbedded = true,
            ),
        )

        private val PIPED_INSTANCES = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://inv.nadeko.net",
            "https://yewtu.be",
            "https://invidious.nerdvpn.de",
        )
    }
}
