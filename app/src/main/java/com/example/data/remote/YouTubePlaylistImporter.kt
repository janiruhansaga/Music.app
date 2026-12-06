package com.example.data.remote

import android.util.Log
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

sealed interface YouTubeImportProgress {
    data object ReadingPlaylist : YouTubeImportProgress
    data class CollectingTracks(
        val playlistName: String,
        val collectedCount: Int,
    ) : YouTubeImportProgress
    data class Completed(
        val playlistName: String,
        val coverUrl: String?,
        val tracks: List<Track>,
    ) : YouTubeImportProgress
    data class Failed(val message: String) : YouTubeImportProgress
}

private data class CollectedPlaylistResult(
    val playlistName: String,
    val coverUrl: String?,
    val tracks: List<Track>,
)

/**
 * 100% free, zero-API-key YouTube Music & YouTube Playlist Importer.
 * Accepts any public/unlisted `music.youtube.com/playlist?list=...`, `youtube.com/playlist?list=...`,
 * or raw playlist ID, collects all song entries (with full playable `videoId`s — never short previews),
 * and returns them to be saved directly into JH Music's local Room playlists for full playback.
 */
@Singleton
class YouTubePlaylistImporter @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {

    fun importPlaylist(rawInput: String): Flow<YouTubeImportProgress> = flow {
        emit(YouTubeImportProgress.ReadingPlaylist)

        val playlistId = extractPlaylistId(rawInput)
        if (playlistId == null) {
            emit(
                YouTubeImportProgress.Failed(
                    "Invalid YouTube Music playlist link. Copy a playlist URL (containing list=…) and paste it here.",
                ),
            )
            return@flow
        }

        // 1. Primary path: NewPipe PlaylistExtractor (handles full pagination cleanly)
        val collected = runCatching {
            var lastName = "YouTube Music Playlist"
            collectViaNewPipe(playlistId) { name, count ->
                lastName = name
                emit(YouTubeImportProgress.CollectingTracks(lastName, count))
            }
        }.onFailure { err ->
            Log.w(TAG, "NewPipe playlist extraction failed for $playlistId: ${err.message}; trying InnerTube fallback")
        }.getOrElse {
            // 2. Fallback path: Direct YouTube Music InnerTube browse endpoint (VL<playlistId>)
            runCatching {
                collectViaInnerTubeBrowse(playlistId) { name, count ->
                    emit(YouTubeImportProgress.CollectingTracks(name, count))
                }
            }.getOrElse { fallbackErr ->
                emit(
                    YouTubeImportProgress.Failed(
                        "Could not read playlist. Make sure the playlist is Public or Unlisted (not Private). (${fallbackErr.message ?: "Network error"})",
                    ),
                )
                return@flow
            }
        }

        if (collected.tracks.isEmpty()) {
            emit(
                YouTubeImportProgress.Failed(
                    "No playable songs were found in this playlist. Check that the playlist is set to Public or Unlisted.",
                ),
            )
        } else {
            emit(
                YouTubeImportProgress.Completed(
                    playlistName = collected.playlistName,
                    coverUrl = collected.coverUrl ?: collected.tracks.firstOrNull()?.thumbnailUrl,
                    tracks = collected.tracks,
                ),
            )
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun collectViaNewPipe(
        playlistId: String,
        onProgress: suspend (String, Int) -> Unit,
    ): CollectedPlaylistResult {
        val playlistUrl = "https://www.youtube.com/playlist?list=$playlistId"
        val extractor = ServiceList.YouTube.getPlaylistExtractor(playlistUrl)
        extractor.fetchPage()

        val playlistName = extractor.name?.takeIf { it.isNotBlank() } ?: "YouTube Music Playlist"
        val coverUrl = extractor.thumbnails.maxByOrNull { it.width }?.url

        val tracks = mutableListOf<Track>()
        val seenIds = HashSet<String>()

        fun appendItems(items: List<StreamInfoItem>) {
            for (item in items) {
                val videoId = extractVideoId(item.url) ?: continue
                if (!seenIds.add(videoId)) continue
                val title = item.name?.trim().orEmpty().ifBlank { continue }
                val artist = item.uploaderName?.trim().orEmpty()
                    .removeSuffix(" - Topic")
                    .ifBlank { "YouTube Music" }
                val durationMs = if (item.duration > 0L) item.duration * 1000L else 0L
                val thumb = item.thumbnails.maxByOrNull { it.width }?.url
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                tracks += Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    album = playlistName,
                    durationMs = durationMs,
                    thumbnailUrl = thumb,
                )
            }
        }

        var page = extractor.initialPage
        appendItems(page.items)
        onProgress(playlistName, tracks.size)

        var pagesFetched = 1
        while (page.hasNextPage() && tracks.size < MAX_TRACKS && pagesFetched < MAX_PAGES) {
            val nextPageToken = page.nextPage ?: break
            page = extractor.getPage(nextPageToken)
            appendItems(page.items)
            pagesFetched++
            onProgress(playlistName, tracks.size)
        }

        if (tracks.isEmpty()) {
            throw IllegalStateException("NewPipe returned 0 tracks for $playlistId")
        }

        return CollectedPlaylistResult(
            playlistName = playlistName,
            coverUrl = coverUrl,
            tracks = tracks,
        )
    }

    private suspend fun collectViaInnerTubeBrowse(
        playlistId: String,
        onProgress: suspend (String, Int) -> Unit,
    ): CollectedPlaylistResult {
        val browseId = if (playlistId.startsWith("VL")) playlistId else "VL$playlistId"
        val payload = JSONObject().apply {
            put("browseId", browseId)
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20250115.01.00")
                            put("hl", "en")
                            put("gl", "US")
                        },
                    )
                },
            )
        }

        val request = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
            )
            .build()

        val raw = okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("YouTube Music returned HTTP ${response.code}")
            }
            response.body?.string().orEmpty()
        }

        val root = JSONObject(raw)
        val playlistName = findPlaylistTitle(root) ?: "YouTube Music Playlist"
        val tracks = mutableListOf<Track>()
        val seenIds = HashSet<String>()
        collectMusicItemsRecursively(root, playlistName, tracks, seenIds)
        onProgress(playlistName, tracks.size)

        return CollectedPlaylistResult(
            playlistName = playlistName,
            coverUrl = tracks.firstOrNull()?.thumbnailUrl,
            tracks = tracks,
        )
    }

    private fun findPlaylistTitle(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val header = node.optJSONObject("musicDetailHeaderRenderer")
                    ?: node.optJSONObject("musicEditablePlaylistDetailHeaderRenderer")
                        ?.optJSONObject("header")
                        ?.optJSONObject("musicDetailHeaderRenderer")
                    ?: node.optJSONObject("musicResponsiveHeaderRenderer")
                if (header != null) {
                    val title = header.optJSONObject("title")?.optJSONArray("runs")
                        ?.optJSONObject(0)?.optString("text")?.trim()
                    if (!title.isNullOrBlank()) return title
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = findPlaylistTitle(node.opt(keys.next()))
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findPlaylistTitle(node.opt(i))
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun collectMusicItemsRecursively(
        node: Any?,
        playlistName: String,
        out: MutableList<Track>,
        seenIds: MutableSet<String>,
    ) {
        if (out.size >= MAX_TRACKS) return
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) {
                    parseResponsiveItem(item, playlistName)?.let { track ->
                        if (seenIds.add(track.id)) out += track
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectMusicItemsRecursively(node.opt(keys.next()), playlistName, out, seenIds)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectMusicItemsRecursively(node.opt(i), playlistName, out, seenIds)
                }
            }
        }
    }

    private fun parseResponsiveItem(item: JSONObject, playlistName: String): Track? {
        val videoId = item.optJSONObject("playlistItemData")?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
            ?: item.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val flexColumns = item.optJSONArray("flexColumns") ?: return null
        val title = extractRunsText(
            flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text"),
        ).ifBlank { return null }

        val subtitleParts = extractRunsList(
            flexColumns.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text"),
        ).filter { it != " • " && it != "•" && it.isNotBlank() }

        val artist = subtitleParts.firstOrNull { !DURATION_REGEX.matches(it) } ?: "YouTube Music"
        val durationText = subtitleParts.lastOrNull { DURATION_REGEX.matches(it) }
            ?: extractRunsText(
                item.optJSONArray("fixedColumns")
                    ?.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text"),
            )

        val thumb = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr ->
                if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
            } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            album = playlistName,
            durationMs = parseDurationMs(durationText),
            thumbnailUrl = thumb,
        )
    }

    private fun extractRunsText(obj: JSONObject?): String {
        val runs = obj?.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    private fun extractRunsList(obj: JSONObject?): List<String> {
        val runs = obj?.optJSONArray("runs") ?: return emptyList()
        return buildList {
            for (i in 0 until runs.length()) {
                val txt = runs.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                if (txt.isNotBlank()) add(txt)
            }
        }
    }

    private fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null

        val listParam = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(trimmed)
        if (listParam != null) return listParam.groupValues[1]

        val rawId = Regex("""^(PL|OLAK5uy_|RDCLAK5uy_|UU|LL|FL|VL)[A-Za-z0-9_-]{8,}$""")
            .matchEntire(trimmed)
        if (rawId != null) return trimmed.removePrefix("VL")

        return null
    }

    private fun extractVideoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val vParam = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(url)
        if (vParam != null) return vParam.groupValues[1]
        val shortUrl = Regex("""youtu\.be/([A-Za-z0-9_-]{11})""").find(url)
        if (shortUrl != null) return shortUrl.groupValues[1]
        return null
    }

    companion object {
        private const val TAG = "YouTubePlaylistImporter"
        private const val MAX_TRACKS = 300
        private const val MAX_PAGES = 6
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val DURATION_REGEX = Regex("""^\d{1,2}:\d{2}(:\d{2})?$""")
    }
}
