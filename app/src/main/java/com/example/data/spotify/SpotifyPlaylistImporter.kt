package com.example.data.spotify

import com.example.data.remote.YouTubeMusicClient
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SpotifyTrackSeed(
    val title: String,
    val artist: String,
)

data class ParsedSpotifyPlaylist(
    val name: String,
    val coverUrl: String?,
    val tracks: List<SpotifyTrackSeed>,
)

sealed interface SpotifyImportProgress {
    data object ParsingPlaylist : SpotifyImportProgress
    data class MatchingTracks(
        val playlistName: String,
        val processed: Int,
        val total: Int,
        val matchedCount: Int,
    ) : SpotifyImportProgress
    data class Completed(
        val playlistName: String,
        val coverUrl: String?,
        val matchedTracks: List<Track>,
        val totalRequested: Int,
    ) : SpotifyImportProgress
    data class Failed(val message: String) : SpotifyImportProgress
}

/**
 * 100% free, zero-API-key Public Spotify Playlist Importer.
 * Parses track titles and artist names from a public Spotify playlist embed page
 * (`https://open.spotify.com/embed/playlist/{playlistId}`), then matches each track on
 * YouTube Music via [YouTubeMusicClient] to resolve playable `videoId`s.
 */
@Singleton
class SpotifyPlaylistImporter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val youTubeMusicClient: YouTubeMusicClient,
) {

    fun importPublicPlaylist(spotifyUrl: String): Flow<SpotifyImportProgress> = flow {
        emit(SpotifyImportProgress.ParsingPlaylist)

        val playlistId = extractPlaylistId(spotifyUrl)
        if (playlistId == null) {
            emit(SpotifyImportProgress.Failed("Invalid Spotify playlist URL. Paste a public link like https://open.spotify.com/playlist/…"))
            return@flow
        }

        val parsed = runCatching { fetchAndParseEmbedPlaylist(playlistId) }
            .getOrElse { err ->
                emit(SpotifyImportProgress.Failed("Could not read public Spotify playlist: ${err.message}"))
                return@flow
            }

        if (parsed.tracks.isEmpty()) {
            emit(SpotifyImportProgress.Failed("No public tracks found in this playlist. Make sure the playlist is set to Public."))
            return@flow
        }

        val matchedTracks = mutableListOf<Track>()
        val total = parsed.tracks.size

        parsed.tracks.forEachIndexed { index, seed ->
            emit(
                SpotifyImportProgress.MatchingTracks(
                    playlistName = parsed.name,
                    processed = index + 1,
                    total = total,
                    matchedCount = matchedTracks.size,
                ),
            )
            val query = "${seed.title} ${seed.artist}".trim()
            val match = runCatching {
                youTubeMusicClient.search(query, SearchFilter.SONGS).firstOrNull()
            }.getOrNull()

            if (match != null) {
                matchedTracks += match
            }
        }

        if (matchedTracks.isEmpty()) {
            emit(SpotifyImportProgress.Failed("Parsed $total Spotify tracks, but could not match any on YouTube Music."))
        } else {
            emit(
                SpotifyImportProgress.Completed(
                    playlistName = parsed.name,
                    coverUrl = parsed.coverUrl ?: matchedTracks.firstOrNull()?.thumbnailUrl,
                    matchedTracks = matchedTracks,
                    totalRequested = total,
                ),
            )
        }
    }.flowOn(Dispatchers.IO)

    private fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        val urlMatch = Regex("""playlist/([a-zA-Z0-9]+)""").find(trimmed)
        if (urlMatch != null) return urlMatch.groupValues[1]
        val uriMatch = Regex("""spotify:playlist:([a-zA-Z0-9]+)""").find(trimmed)
        if (uriMatch != null) return uriMatch.groupValues[1]
        return null
    }

    private fun fetchAndParseEmbedPlaylist(playlistId: String): ParsedSpotifyPlaylist {
        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        val request = Request.Builder()
            .url(embedUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
            )
            .build()

        val html = okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Spotify returned HTTP ${response.code}")
            }
            response.body?.string().orEmpty()
        }

        val nextDataMatch = Regex(
            """<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL),
        ).find(html)
            ?: throw IllegalStateException("Playlist metadata not found on Spotify embed page")

        val root = JSONObject(nextDataMatch.groupValues[1])
        val entity = root
            .optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("data")
            ?.optJSONObject("entity")
            ?: throw IllegalStateException("Missing playlist entity in Spotify data")

        val playlistName = entity.optString("name").ifBlank { "Imported Spotify Playlist" }
        val coverUrl = entity
            .optJSONObject("coverArt")
            ?.optJSONArray("sources")
            ?.optJSONObject(0)
            ?.optString("url")
            ?.takeIf { it.isNotBlank() }

        val trackList: JSONArray = entity.optJSONArray("trackList") ?: JSONArray()
        val seeds = mutableListOf<SpotifyTrackSeed>()

        for (i in 0 until trackList.length()) {
            val item = trackList.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            val artist = item.optString("subtitle").trim()
            if (title.isNotBlank()) {
                seeds += SpotifyTrackSeed(title = title, artist = artist)
            }
        }

        return ParsedSpotifyPlaylist(
            name = playlistName,
            coverUrl = coverUrl,
            tracks = seeds,
        )
    }
}
