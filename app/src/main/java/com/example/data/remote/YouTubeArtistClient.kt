package com.example.data.remote

import android.util.Log
import com.example.domain.model.ArtistDetail
import com.example.domain.model.ArtistItem
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dedicated YouTube Music & YouTube InnerTube client for Artist search and Artist pages:
 * - Searches official YouTube Music Artists (`EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D`) +
 *   YouTube channels (`EgIQAg%3D%3D`) fallback for independent/local singers.
 * - Browses artist `browseId` (`UC...`) and "See all songs" playlist endpoints (`VLOLAK...` / `MPAD...`)
 *   to load an artist's Top Songs, Latest Uploads, banner art, and subscriber count.
 */
@Singleton
class YouTubeArtistClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val youTubeMusicClient: YouTubeMusicClient,
) {

    suspend fun searchArtists(query: String): List<ArtistItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        coroutineScope {
            val ytmArtistsDeferred = async {
                runCatching { searchYouTubeMusicArtists(trimmed) }
                    .onFailure { Log.w(TAG, "YTM artist search failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }
            val webChannelsDeferred = async {
                runCatching { searchYouTubeChannels(trimmed) }
                    .onFailure { Log.w(TAG, "YouTube channel search failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }

            val merged = LinkedHashMap<String, ArtistItem>()
            ytmArtistsDeferred.await().forEach { artist ->
                val key = artist.browseId.ifBlank { artist.name.lowercase(Locale.US) }
                merged.putIfAbsent(key, artist)
            }
            if (merged.size < 4) {
                webChannelsDeferred.await().forEach { channel ->
                    val key = channel.browseId.ifBlank { channel.name.lowercase(Locale.US) }
                    val duplicateName = merged.values.any { it.name.equals(channel.name, ignoreCase = true) }
                    if (!duplicateName) {
                        merged.putIfAbsent(key, channel)
                    }
                }
            }
            merged.values.take(15).toList()
        }
    }

    suspend fun getArtistDetail(artist: ArtistItem): ArtistDetail = withContext(Dispatchers.IO) {
        val resolvedArtist = if (artist.browseId.isNotBlank()) {
            artist
        } else {
            val match = runCatching { searchArtists(artist.name) }
                .getOrDefault(emptyList())
                .firstOrNull { candidate ->
                    candidate.name.equals(artist.name, ignoreCase = true) ||
                        candidate.name.contains(artist.name, ignoreCase = true) ||
                        artist.name.contains(candidate.name, ignoreCase = true)
                }
            if (match != null) {
                artist.copy(
                    browseId = match.browseId,
                    subscribers = match.subscribers.ifBlank { artist.subscribers },
                    thumbnailUrl = match.thumbnailUrl ?: artist.thumbnailUrl,
                )
            } else {
                artist
            }
        }

        coroutineScope {
            val browseDeferred = async {
                if (resolvedArtist.browseId.isBlank()) {
                    null
                } else {
                    runCatching { browseArtistPage(resolvedArtist) }
                        .onFailure { Log.w(TAG, "Artist browse failed (${resolvedArtist.browseId}): ${it.message}") }
                        .getOrNull()
                }
            }
            val songsSearchDeferred = async {
                runCatching { youTubeMusicClient.search(resolvedArtist.name, SearchFilter.SONGS) }
                    .getOrDefault(emptyList())
            }
            val latestSearchDeferred = async {
                runCatching { youTubeMusicClient.search("${resolvedArtist.name} song", SearchFilter.LATEST) }
                    .getOrDefault(emptyList())
            }

            val browseResult = browseDeferred.await()
            val searchedSongs = filterAndRankForArtist(songsSearchDeferred.await(), resolvedArtist.name)
            val searchedLatest = filterAndRankForArtist(latestSearchDeferred.await(), resolvedArtist.name)

            val topSongsMap = LinkedHashMap<String, Track>()
            browseResult?.songs.orEmpty().forEach { topSongsMap.putIfAbsent(it.id, it) }
            searchedSongs.forEach { topSongsMap.putIfAbsent(it.id, it) }

            val latestSongsMap = LinkedHashMap<String, Track>()
            searchedLatest.forEach { latestSongsMap.putIfAbsent(it.id, it) }
            browseResult?.songs.orEmpty().take(10).forEach { latestSongsMap.putIfAbsent(it.id, it) }

            val allSongsMap = LinkedHashMap<String, Track>()
            topSongsMap.values.forEach { allSongsMap.putIfAbsent(it.id, it) }
            latestSongsMap.values.forEach { allSongsMap.putIfAbsent(it.id, it) }

            val enrichedArtist = resolvedArtist.copy(
                name = browseResult?.name?.takeIf { it.isNotBlank() } ?: resolvedArtist.name,
                subscribers = browseResult?.subscribers?.takeIf { it.isNotBlank() } ?: resolvedArtist.subscribers,
                thumbnailUrl = browseResult?.avatarUrl ?: resolvedArtist.thumbnailUrl ?: allSongsMap.values.firstOrNull()?.thumbnailUrl,
            )

            ArtistDetail(
                artist = enrichedArtist,
                description = browseResult?.description.orEmpty(),
                bannerUrl = browseResult?.bannerUrl ?: enrichedArtist.thumbnailUrl,
                topSongs = topSongsMap.values.take(35).toList(),
                latestSongs = latestSongsMap.values.take(25).toList(),
                allSongs = allSongsMap.values.take(50).toList(),
            )
        }
    }

    private suspend fun browseArtistPage(artist: ArtistItem): ArtistBrowseData {
        val payload = buildYtmContext().apply {
            put("browseId", artist.browseId)
        }
        val root = postJson(YTM_BROWSE_URL, payload, isYtm = true)

        val header = findFirstObjectByKey(root, "musicImmersiveHeaderRenderer")
            ?: findFirstObjectByKey(root, "musicVisualHeaderRenderer")

        val name = extractRunsText(header?.optJSONObject("title")).ifBlank { artist.name }
        val description = extractRunsText(header?.optJSONObject("description"))
        val subscribers = extractRunsText(
            header?.optJSONObject("subscriptionButton")
                ?.optJSONObject("subscribeButtonRenderer")
                ?.optJSONObject("subscriberCountText"),
        ).ifBlank {
            extractRunsText(header?.optJSONObject("monthlyListenerCount"))
        }

        val bannerThumb = extractBestThumbnail(
            header?.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        )?.let(::upgradeThumbnailResolution)

        val avatarThumb = extractBestThumbnail(
            header?.optJSONObject("foregroundThumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        )?.let(::upgradeThumbnailResolution) ?: bannerThumb

        val songsMap = LinkedHashMap<String, Track>()
        val responsiveItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", responsiveItems)
        for (item in responsiveItems) {
            parsePlayableResponsiveItem(item, fallbackArtist = name)?.let {
                songsMap.putIfAbsent(it.id, it)
            }
        }
        val twoRowItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicTwoRowItemRenderer", twoRowItems)
        for (item in twoRowItems) {
            parsePlayableTwoRowItem(item, fallbackArtist = name)?.let {
                songsMap.putIfAbsent(it.id, it)
            }
        }

        // If the artist's "Songs" shelf provides a "See all" browseId (e.g., VLOLAK... / MPAD...), fetch full list
        val seeAllBrowseId = extractSeeAllSongsBrowseId(root)
        if (!seeAllBrowseId.isNullOrBlank()) {
            runCatching {
                val allSongsPayload = buildYtmContext().apply {
                    put("browseId", seeAllBrowseId)
                }
                val allRoot = postJson(YTM_BROWSE_URL, allSongsPayload, isYtm = true)
                val moreItems = mutableListOf<JSONObject>()
                collectObjectsByKey(allRoot, "musicResponsiveListItemRenderer", moreItems)
                for (item in moreItems) {
                    parsePlayableResponsiveItem(item, fallbackArtist = name)?.let {
                        songsMap.putIfAbsent(it.id, it)
                    }
                }
            }.onFailure {
                Log.w(TAG, "See-all artist songs browse ($seeAllBrowseId) failed: ${it.message}")
            }
        }

        return ArtistBrowseData(
            name = name,
            description = description,
            subscribers = subscribers,
            bannerUrl = bannerThumb,
            avatarUrl = avatarThumb,
            songs = songsMap.values.toList(),
        )
    }

    private fun searchYouTubeMusicArtists(query: String): List<ArtistItem> {
        val payload = buildYtmContext().apply {
            put("query", query)
            put("params", SearchFilter.ARTISTS.ytMusicParams)
        }
        val root = postJson(YTM_SEARCH_URL, payload, isYtm = true)
        val artists = LinkedHashMap<String, ArtistItem>()

        // 1. Check top result musicCardShelfRenderer if present
        val cards = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicCardShelfRenderer", cards)
        for (card in cards) {
            val browseEp = card.optJSONObject("title")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")
            val browseId = browseEp?.optString("browseId").orEmpty()
            val name = extractRunsText(card.optJSONObject("title"))
            if (browseId.startsWith("UC") && name.isNotBlank()) {
                val subtitle = extractCleanSubtitle(card.optJSONObject("subtitle"))
                val thumb = extractBestThumbnail(
                    card.optJSONObject("thumbnail")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail"),
                )?.let(::upgradeThumbnailResolution)
                artists.putIfAbsent(
                    browseId,
                    ArtistItem(browseId = browseId, name = name, subscribers = subtitle, thumbnailUrl = thumb),
                )
            }
        }

        // 2. Standard artist rows from musicResponsiveListItemRenderer
        val rows = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", rows)
        for (row in rows) {
            parseYtmArtistRow(row)?.let { artist ->
                artists.putIfAbsent(artist.browseId.ifBlank { artist.name.lowercase(Locale.US) }, artist)
            }
        }

        return artists.values.toList()
    }

    private fun searchYouTubeChannels(query: String): List<ArtistItem> {
        val payload = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB")
                            put("clientVersion", WEB_CLIENT_VERSION)
                            put("hl", "en")
                            put("gl", deviceCountryCode())
                        },
                    )
                },
            )
            put("query", query)
            put("params", SP_CHANNELS)
        }
        val root = postJson(YT_WEB_SEARCH_URL, payload, isYtm = false)
        val channels = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "channelRenderer", channels)

        val result = LinkedHashMap<String, ArtistItem>()
        for (ch in channels) {
            val channelId = ch.optString("channelId")
            val name = extractRunsText(ch.optJSONObject("title"))
            if (channelId.isBlank() || name.isBlank()) continue
            val subs = extractRunsText(ch.optJSONObject("videoCountText"))
                .ifBlank { extractRunsText(ch.optJSONObject("subscriberCountText")) }
            var thumb = extractBestThumbnail(ch.optJSONObject("thumbnail"))
            if (thumb != null && thumb.startsWith("//")) {
                thumb = "https:$thumb"
            }
            result.putIfAbsent(
                channelId,
                ArtistItem(
                    browseId = channelId,
                    name = name,
                    subscribers = subs,
                    thumbnailUrl = thumb?.let(::upgradeThumbnailResolution),
                ),
            )
        }
        return result.values.toList()
    }

    private fun parseYtmArtistRow(row: JSONObject): ArtistItem? {
        val browseEp = row.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        val browseId = browseEp?.optString("browseId").orEmpty()
        val pageType = browseEp
            ?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType")
            .orEmpty()

        val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC")
        if (!isArtist || browseId.isBlank()) return null

        val flexColumns = row.optJSONArray("flexColumns") ?: return null
        val name = flexColumns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let(::extractRunsText)
            .orEmpty()
        if (name.isBlank()) return null

        val subtitle = flexColumns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let(::extractCleanSubtitle)
            .orEmpty()

        val thumb = extractBestThumbnail(
            row.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        )?.let(::upgradeThumbnailResolution)

        return ArtistItem(
            browseId = browseId,
            name = name,
            subscribers = subtitle,
            thumbnailUrl = thumb,
        )
    }

    private fun extractSeeAllSongsBrowseId(root: JSONObject): String? {
        val shelves = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicShelfRenderer", shelves)
        for (shelf in shelves) {
            val title = extractRunsText(shelf.optJSONObject("title")).lowercase(Locale.US)
            val browseId = shelf.optJSONObject("bottomEndpoint")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId")
                ?.takeIf { it.isNotBlank() }
                ?: shelf.optJSONObject("title")
                    ?.optJSONArray("runs")
                    ?.optJSONObject(0)
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")
                    ?.takeIf { it.isNotBlank() }
            if (!browseId.isNullOrBlank() && (title.contains("song") || browseId.startsWith("VLOLAK") || browseId.startsWith("MPAD"))) {
                return browseId
            }
        }
        return null
    }

    private fun parsePlayableResponsiveItem(item: JSONObject, fallbackArtist: String): Track? {
        val videoId = extractVideoId(item) ?: return null
        val flexColumns = item.optJSONArray("flexColumns") ?: return null
        val title = flexColumns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let(::extractRunsText)
            .orEmpty()
        if (title.isBlank()) return null

        val subtitleRuns = flexColumns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")

        var artist = fallbackArtist
        var album = ""
        var durationMs = 0L
        val cleanParts = mutableListOf<String>()
        if (subtitleRuns != null) {
            for (i in 0 until subtitleRuns.length()) {
                val text = subtitleRuns.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                if (text.isBlank() || text == "•" || text == "·" || text == "&" || text == ",") continue
                val d = parseDurationText(text)
                if (d > 0L && text.contains(":")) {
                    durationMs = d
                } else if (!isNoise(text)) {
                    cleanParts += text
                }
            }
        }
        if (cleanParts.isNotEmpty()) artist = cleanParts[0]
        if (cleanParts.size >= 2) album = cleanParts[1]

        val thumb = extractBestThumbnail(
            item.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        )?.let(::upgradeThumbnailResolution) ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = thumb,
        )
    }

    private fun parsePlayableTwoRowItem(item: JSONObject, fallbackArtist: String): Track? {
        val videoId = extractVideoId(item) ?: return null
        val title = extractRunsText(item.optJSONObject("title"))
        if (title.isBlank()) return null
        val subtitle = extractCleanSubtitle(item.optJSONObject("subtitle"))
        val artist = subtitle.ifBlank { fallbackArtist }
        val thumb = extractBestThumbnail(
            item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        )?.let(::upgradeThumbnailResolution) ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = thumb,
        )
    }

    private fun filterAndRankForArtist(tracks: List<Track>, artistName: String): List<Track> {
        val tokens = artistName.lowercase(Locale.US)
            .split(Regex("[\\s,&•·-]+"))
            .filter { it.length >= 3 }
        if (tokens.isEmpty()) return tracks

        val directMatches = mutableListOf<Track>()
        val secondaryMatches = mutableListOf<Track>()
        for (track in tracks) {
            val haystackArtist = track.artist.lowercase(Locale.US)
            val haystackTitle = track.title.lowercase(Locale.US)
            val matchesArtist = tokens.any { haystackArtist.contains(it) }
            val matchesTitle = tokens.any { haystackTitle.contains(it) }
            when {
                matchesArtist -> directMatches += track
                matchesTitle -> secondaryMatches += track
            }
        }
        return if (directMatches.isNotEmpty() || secondaryMatches.isNotEmpty()) {
            directMatches + secondaryMatches
        } else {
            tracks
        }
    }

    private fun postJson(url: String, payload: JSONObject, isYtm: Boolean): JSONObject {
        val builder = Request.Builder()
            .url("$url?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")

        if (isYtm) {
            builder
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", WEB_REMIX_VERSION)
        } else {
            builder
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", WEB_CLIENT_VERSION)
        }

        okHttpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Artist request failed with HTTP ${response.code}")
            }
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun buildYtmContext(): JSONObject = JSONObject().apply {
        put(
            "context",
            JSONObject().apply {
                put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", WEB_REMIX_VERSION)
                        put("hl", "en")
                        put("gl", deviceCountryCode())
                    },
                )
            },
        )
    }

    private fun deviceCountryCode(): String =
        Locale.getDefault().country.uppercase(Locale.US).takeIf { it.length == 2 } ?: "LK"

    private fun extractVideoId(item: JSONObject): String? {
        item.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }
        val watchEndpoints = mutableListOf<JSONObject>()
        collectObjectsByKey(item, "watchEndpoint", watchEndpoints)
        return watchEndpoints.firstNotNullOfOrNull { it.optString("videoId").takeIf { id -> id.isNotBlank() } }
    }

    private fun findFirstObjectByKey(node: Any?, targetKey: String): JSONObject? {
        val found = mutableListOf<JSONObject>()
        collectObjectsByKey(node, targetKey, found)
        return found.firstOrNull()
    }

    private fun collectObjectsByKey(node: Any?, targetKey: String, output: MutableList<JSONObject>) {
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

    private fun extractCleanSubtitle(obj: JSONObject?): String {
        if (obj == null) return ""
        val runs = obj.optJSONArray("runs") ?: return obj.optString("simpleText")
        val parts = mutableListOf<String>()
        for (i in 0 until runs.length()) {
            val text = runs.optJSONObject(i)?.optString("text")?.trim().orEmpty()
            if (text.isNotBlank() && text != "•" && text != "·" && !text.equals("Artist", ignoreCase = true)) {
                parts += text
            }
        }
        return parts.joinToString(" • ")
    }

    private fun isNoise(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return lower == "song" || lower == "video" || lower == "album" || lower == "single" ||
            lower == "ep" || lower == "artist" || lower.endsWith("plays") || lower.endsWith("views")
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

    private fun upgradeThumbnailResolution(url: String): String = url
        .replace(Regex("w\\d+-h\\d+"), "w544-h544")
        .replace(Regex("=s\\d+"), "=s544")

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

    private data class ArtistBrowseData(
        val name: String,
        val description: String,
        val subscribers: String,
        val bannerUrl: String?,
        val avatarUrl: String?,
        val songs: List<Track>,
    )

    companion object {
        private const val TAG = "YouTubeArtistClient"
        private const val YTM_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search"
        private const val YTM_BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse"
        private const val YT_WEB_SEARCH_URL = "https://www.youtube.com/youtubei/v1/search"
        private const val WEB_REMIX_VERSION = "1.20260804.16.00"
        private const val WEB_CLIENT_VERSION = "2.20250501.00.00"
        private const val SP_CHANNELS = "EgIQAg%3D%3D"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
