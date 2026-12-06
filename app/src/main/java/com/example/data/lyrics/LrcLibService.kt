package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.domain.model.LyricsState
import com.example.domain.model.Track
import com.squareup.moshi.JsonClass
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@JsonClass(generateAdapter = true)
data class LrcLibResponse(
    val id: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

interface LrcLibApi {
    @GET("api/get")
    suspend fun getLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("album_name") albumName: String? = null,
        @Query("duration") durationSeconds: Int? = null,
    ): Response<LrcLibResponse>

    @GET("api/search")
    suspend fun searchLyrics(
        @Query("q") query: String,
    ): Response<List<LrcLibResponse>>
}

/**
 * Fetches time-synced `.lrc` lyrics from LRCLIB (`https://lrclib.net/api/get` & `/api/search`)
 * with UTF-8 support for Sinhala, Tamil, Hindi, and English, plus local `.lrc` file import.
 */
@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lrcLibApi: LrcLibApi,
) {
    private val memoryCache = ConcurrentHashMap<String, LyricsState>()

    suspend fun getLyricsForTrack(track: Track): LyricsState = withContext(Dispatchers.IO) {
        memoryCache[track.id]?.let { cached ->
            if (cached !is LyricsState.NotFound) return@withContext cached
        }

        val cleanTitle = cleanTrackTitle(track.title)
        val cleanArtist = cleanArtistName(track.artist)
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it > 0 }

        // 1. Exact lookup via LRCLIB /api/get
        val exactMatch = runCatching {
            val response = lrcLibApi.getLyrics(
                trackName = cleanTitle,
                artistName = cleanArtist,
                albumName = track.album.takeIf { it.isNotBlank() },
                durationSeconds = durationSec,
            )
            if (response.isSuccessful) response.body() else null
        }.getOrNull()

        exactMatch?.toLyricsState()?.let { state ->
            memoryCache[track.id] = state
            return@withContext state
        }

        // 2. Fuzzy search via LRCLIB /api/search (handles multilingual / YouTube-formatted titles)
        val searchQueries = listOfNotNull(
            "$cleanTitle $cleanArtist".trim().takeIf { it.isNotBlank() },
            cleanTitle.takeIf { it.isNotBlank() && it != "$cleanTitle $cleanArtist".trim() },
        )

        for (query in searchQueries) {
            val candidates = runCatching {
                val res = lrcLibApi.searchLyrics(query)
                if (res.isSuccessful) res.body().orEmpty() else emptyList()
            }.getOrDefault(emptyList())

            val bestCandidate = candidates
                .sortedWith(
                    compareByDescending<LrcLibResponse> { !it.syncedLyrics.isNullOrBlank() }
                        .thenByDescending { !it.plainLyrics.isNullOrBlank() }
                        .thenBy { candidate ->
                            val target = durationSec ?: return@thenBy 0.0
                            kotlin.math.abs((candidate.duration ?: target.toDouble()) - target)
                        },
                )
                .firstOrNull()

            bestCandidate?.toLyricsState()?.let { state ->
                memoryCache[track.id] = state
                return@withContext state
            }
        }

        LyricsState.NotFound()
    }

    /**
     * Loads a local `.lrc` file selected by the user via Android Storage Access Framework.
     */
    suspend fun loadLocalLrcFile(trackId: String, uri: Uri): LyricsState = withContext(Dispatchers.IO) {
        val rawText = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
            }
        }.getOrNull().orEmpty()

        if (rawText.isBlank()) {
            return@withContext LyricsState.NotFound("Selected .lrc file was empty")
        }

        val parsed = LrcParser.parse(rawText)
        val state = if (parsed.isNotEmpty()) {
            LyricsState.Synced(lines = parsed, source = "Local .lrc")
        } else {
            LyricsState.Plain(text = rawText.trim(), source = "Local File")
        }
        memoryCache[trackId] = state
        state
    }

    private fun LrcLibResponse.toLyricsState(): LyricsState? {
        val synced = syncedLyrics?.takeIf { it.isNotBlank() }
        if (synced != null) {
            val parsed = LrcParser.parse(synced)
            if (parsed.isNotEmpty()) {
                return LyricsState.Synced(lines = parsed, source = "LRCLIB")
            }
        }
        val plain = plainLyrics?.takeIf { it.isNotBlank() }
        if (plain != null) {
            return LyricsState.Plain(text = plain.trim(), source = "LRCLIB")
        }
        return null
    }

    private fun cleanTrackTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*[\(\[](official|music\s*video|lyric|lyrics|audio|hd|4k|visualizer|live|feat\.?[^\)\]]*)[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\|.*$"""), "")
            .replace(Regex("""\s*-\s*(official|lyric|audio).*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun cleanArtistName(raw: String): String {
        return raw
            .replace(" - Topic", "", ignoreCase = true)
            .replace("VEVO", "", ignoreCase = true)
            .substringBefore(",")
            .substringBefore("&")
            .substringBefore("feat.")
            .substringBefore("ft.")
            .trim()
            .ifBlank { raw.trim() }
    }
}
