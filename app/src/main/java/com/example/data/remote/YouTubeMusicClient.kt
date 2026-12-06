package com.example.data.remote

import android.util.Log
import com.example.domain.model.HomeSection
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct HTTP client for YouTube Music's internal `youtubei/v1` endpoints:
 * - `/youtubei/v1/search` (Songs, Albums, Artists)
 * - `/youtubei/v1/browse` (`FEmusic_home` and `FEmusic_explore` for Home recommendations)
 * - `/youtubei/v1/next` (Radio / Up-Next related tracks for a given `videoId`)
 *
 * Runs 100% on-device with no API keys or external servers.
 */
@Singleton
class YouTubeMusicClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {

    suspend fun search(
        query: String,
        filter: SearchFilter = SearchFilter.SONGS,
    ): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val body = buildBaseContext().apply {
            put("query", query.trim())
            put("params", filter.ytMusicParams)
        }
        val responseJson = postYouTubeMusic("search", body)
        val parsed = parseSearchTracks(responseJson)
        if (parsed.isNotEmpty()) {
            parsed
        } else {
            // Broaden query without strict filter params if filtered tab returned empty
            val fallbackBody = buildBaseContext().apply {
                put("query", query.trim())
            }
            parseSearchTracks(postYouTubeMusic("search", fallbackBody))
        }
    }

    suspend fun getHomeRecommendations(): List<HomeSection> = withContext(Dispatchers.IO) {
        val sections = mutableListOf<HomeSection>()
        runCatching {
            val homeBody = buildBaseContext().apply {
                put("browseId", "FEmusic_home")
            }
            val homeJson = postYouTubeMusic("browse", homeBody)
            sections += parseBrowseSections(homeJson)
        }.onFailure { err ->
            Log.w(TAG, "FEmusic_home browse failed: ${err.message}")
        }

        if (sections.isEmpty()) {
            // Fallback to FEmusic_explore or live trending search queries so Home is always populated
            runCatching {
                val exploreBody = buildBaseContext().apply {
                    put("browseId", "FEmusic_explore")
                }
                sections += parseBrowseSections(postYouTubeMusic("browse", exploreBody))
            }.onFailure { err ->
                Log.w(TAG, "FEmusic_explore browse failed: ${err.message}")
            }
        }

        if (sections.isEmpty()) {
            val quickPicks = runCatching { search("top global hits 2026 official audio", SearchFilter.SONGS) }
                .getOrDefault(emptyList())
            val chillMix = runCatching { search("lo-fi chill acoustic hits", SearchFilter.SONGS) }
                .getOrDefault(emptyList())
            if (quickPicks.isNotEmpty()) {
                sections += HomeSection(
                    title = "Quick Picks",
                    subtitle = "Popular right now on YouTube Music",
                    tracks = quickPicks.take(12),
                )
            }
            if (chillMix.isNotEmpty()) {
                sections += HomeSection(
                    title = "Focus & Chill",
                    subtitle = "Curated ambient & acoustic sessions",
                    tracks = chillMix.take(10),
                )
            }
        }

        sections.filter { it.tracks.isNotEmpty() }
    }

    suspend fun getRelatedTracks(videoId: String): List<Track> = withContext(Dispatchers.IO) {
        val body = buildBaseContext().apply {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("isAudioOnly", true)
        }
        val json = postYouTubeMusic("next", body)
        parseUpNextTracks(json).filter { it.id != videoId }
    }

    suspend fun getSearchSuggestions(input: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val body = buildBaseContext().apply {
            put("input", trimmed)
        }
        val json = postYouTubeMusic("music/get_search_suggestions", body)
        val renderers = mutableListOf<JSONObject>()
        collectObjectsByKey(json, "searchSuggestionRenderer", renderers)
        val suggestions = LinkedHashSet<String>()
        for (renderer in renderers) {
            val text = extractRunsText(renderer.optJSONObject("suggestion"))
            if (text.isNotBlank()) suggestions += text
        }
        suggestions.take(8)
    }

    suspend fun getMoodTracks(moodQuery: String): List<Track> = withContext(Dispatchers.IO) {
        search(moodQuery, SearchFilter.SONGS)
    }

    private fun postYouTubeMusic(endpoint: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url("$BASE_URL/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_REMIX_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", WEB_REMIX_VERSION)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("YouTube Music $endpoint failed with HTTP ${response.code}")
            }
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun buildBaseContext(): JSONObject = JSONObject().apply {
        put(
            "context",
            JSONObject().apply {
                put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", WEB_REMIX_VERSION)
                        put("hl", "en")
                        put("gl", "US")
                    },
                )
            },
        )
    }

    private fun parseSearchTracks(root: JSONObject): List<Track> {
        val results = LinkedHashMap<String, Track>()
        val renderers = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", renderers)

        for (item in renderers) {
            parseResponsiveListItem(item)?.let { track ->
                results.putIfAbsent(track.id, track)
            }
        }
        return results.values.toList()
    }

    private fun parseBrowseSections(root: JSONObject): List<HomeSection> {
        val shelves = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicCarouselShelfRenderer", shelves)

        val sections = mutableListOf<HomeSection>()
        for (shelf in shelves) {
            val headerTitle = shelf
                .optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
                ?.let { extractRunsText(it) }
                .orEmpty()
                .ifBlank { "Recommended" }

            val contents = shelf.optJSONArray("contents") ?: continue
            val tracks = LinkedHashMap<String, Track>()
            for (i in 0 until contents.length()) {
                val entry = contents.optJSONObject(i) ?: continue
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                    parseResponsiveListItem(r)?.let { tracks.putIfAbsent(it.id, it) }
                }
                entry.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                    parseTwoRowItem(r)?.let { tracks.putIfAbsent(it.id, it) }
                }
            }
            if (tracks.isNotEmpty()) {
                sections += HomeSection(
                    title = headerTitle,
                    tracks = tracks.values.toList(),
                )
            }
        }
        return sections
    }

    private fun parseUpNextTracks(root: JSONObject): List<Track> {
        val panelItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "playlistPanelVideoRenderer", panelItems)

        val tracks = LinkedHashMap<String, Track>()
        for (item in panelItems) {
            val videoId = item.optString("videoId")
            if (videoId.isBlank()) continue
            val title = extractRunsText(item.optJSONObject("title")).ifBlank { continue }
            val artist = extractRunsText(item.optJSONObject("shortBylineText"))
                .ifBlank { extractRunsText(item.optJSONObject("longBylineText")) }
                .ifBlank { "Unknown Artist" }
            val durationMs = parseDurationText(extractRunsText(item.optJSONObject("lengthText")))
            val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
                ?: highResThumbnailUrl(videoId)

            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = thumb,
                ),
            )
        }
        return tracks.values.toList()
    }

    private fun parseResponsiveListItem(item: JSONObject): Track? {
        val videoId = extractVideoId(item) ?: return null
        val flexColumns = item.optJSONArray("flexColumns") ?: return null

        val title = flexColumns
            .optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let { extractRunsText(it) }
            .orEmpty()
        if (title.isBlank()) return null

        val subtitleRuns = flexColumns
            .optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")

        val metadataParts = extractCleanMetadataParts(subtitleRuns)
        var artist = "Unknown Artist"
        var album = ""
        var durationMs = 0L

        val nonDurationParts = mutableListOf<String>()
        for (part in metadataParts) {
            val parsedDuration = parseDurationText(part)
            if (parsedDuration > 0L && part.contains(":")) {
                durationMs = parsedDuration
            } else if (!isNoiseLabel(part)) {
                nonDurationParts += part
            }
        }
        if (nonDurationParts.isNotEmpty()) artist = nonDurationParts[0]
        if (nonDurationParts.size >= 2) album = nonDurationParts[1]

        val thumbnail = extractBestThumbnail(
            item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail"),
        ) ?: highResThumbnailUrl(videoId)

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = upgradeThumbnailResolution(thumbnail),
        )
    }

    private fun parseTwoRowItem(item: JSONObject): Track? {
        val videoId = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
            ?: item.optJSONObject("thumbnailOverlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val title = extractRunsText(item.optJSONObject("title"))
        if (title.isBlank()) return null

        val subtitleParts = extractCleanMetadataParts(item.optJSONObject("subtitle")?.optJSONArray("runs"))
            .filterNot { isNoiseLabel(it) }
        val artist = subtitleParts.firstOrNull() ?: "YouTube Music"
        val thumbnail = extractBestThumbnail(
            item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        ) ?: highResThumbnailUrl(videoId)

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = upgradeThumbnailResolution(thumbnail),
        )
    }

    private fun extractVideoId(item: JSONObject): String? {
        item.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }

        item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        val watchEndpoints = mutableListOf<JSONObject>()
        collectObjectsByKey(item, "watchEndpoint", watchEndpoints)
        return watchEndpoints.firstNotNullOfOrNull { ep ->
            ep.optString("videoId").takeIf { it.isNotBlank() }
        }
    }

    private fun collectObjectsByKey(
        node: Any?,
        targetKey: String,
        output: MutableList<JSONObject>,
    ) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = node.opt(key)
                    if (key == targetKey && value is JSONObject) {
                        output += value
                    } else {
                        collectObjectsByKey(value, targetKey, output)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectObjectsByKey(node.opt(i), targetKey, output)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val runs = obj.optJSONArray("runs") ?: return obj.optString("simpleText")
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun extractCleanMetadataParts(runs: JSONArray?): List<String> {
        if (runs == null) return emptyList()
        val parts = mutableListOf<String>()
        for (i in 0 until runs.length()) {
            val text = runs.optJSONObject(i)?.optString("text")?.trim().orEmpty()
            if (text.isNotBlank() && text != "•" && text != "·" && text != "&" && text != ",") {
                parts += text
            }
        }
        return parts
    }

    private fun isNoiseLabel(text: String): Boolean {
        val lower = text.lowercase()
        return lower == "song" ||
            lower == "video" ||
            lower == "album" ||
            lower == "single" ||
            lower == "ep" ||
            lower == "artist" ||
            lower.endsWith("plays") ||
            lower.endsWith("views") ||
            lower.endsWith("subscribers")
    }

    private fun extractBestThumbnail(thumbnailObj: JSONObject?): String? {
        val thumbs = thumbnailObj?.optJSONArray("thumbnails") ?: return null
        var bestUrl: String? = null
        var bestWidth = -1
        for (i in 0 until thumbs.length()) {
            val t = thumbs.optJSONObject(i) ?: continue
            val url = t.optString("url")
            val width = t.optInt("width", 0)
            if (url.isNotBlank() && width >= bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun upgradeThumbnailResolution(url: String): String {
        return url
            .replace(Regex("w\\d+-h\\d+"), "w544-h544")
            .replace(Regex("=s\\d+"), "=s544")
    }

    private fun highResThumbnailUrl(videoId: String): String =
        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    private fun parseDurationText(text: String): Long {
        val clean = text.trim()
        if (!clean.contains(":")) return 0L
        val segments = clean.split(":").mapNotNull { it.toLongOrNull() }
        return when (segments.size) {
            2 -> (segments[0] * 60L + segments[1]) * 1000L
            3 -> (segments[0] * 3600L + segments[1] * 60L + segments[2]) * 1000L
            else -> 0L
        }
    }

    companion object {
        private const val TAG = "YouTubeMusicClient"
        private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
        private const val WEB_REMIX_VERSION = "1.20250317.01.00"
        private const val WEB_REMIX_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
