package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.domain.model.LyricsCandidate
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
import java.io.File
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

data class SaveLyricsOutcome(
    val lyricsState: LyricsState,
    val savedToCloud: Boolean,
    val message: String,
)

/**
 * Multi-source Lyrics Engine for JH Music:
 * 1. Local saved custom / imported lyrics (offline-ready, works in Guest mode)
 * 2. Community Cloud Lyrics from Firestore `/shared_lyrics/{lyricsId}`
 * 3. LRCLIB exact & smart fuzzy lookup (`lrclib.net`)
 * 4. Official YouTube Music Lyrics + YouTube Video Subtitles / CC (`YouTubeLyricsClient`)
 *
 * Also supports manual lyrics search and pasting/editing custom synced (.lrc) or plain lyrics.
 */
@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lrcLibApi: LrcLibApi,
    private val youTubeLyricsClient: YouTubeLyricsClient,
    private val cloudLyricsRepository: CloudLyricsRepository,
) {
    private val memoryCache = ConcurrentHashMap<String, LyricsState>()

    private val localLyricsDir: File by lazy {
        File(context.filesDir, "saved_lyrics").apply { mkdirs() }
    }

    fun isCloudLyricsSignedIn(): Boolean = cloudLyricsRepository.isSignedIn()

    fun buildDefaultSearchQuery(track: Track): String {
        val cleanTitle = cleanTrackTitle(track.title)
        val cleanArtist = cleanArtistName(track.artist)
        return if (cleanArtist.isNotBlank() && !cleanTitle.contains(cleanArtist, ignoreCase = true)) {
            "$cleanTitle $cleanArtist"
        } else {
            cleanTitle
        }.trim()
    }

    suspend fun getLyricsForTrack(track: Track): LyricsState = withContext(Dispatchers.IO) {
        memoryCache[track.id]?.let { cached ->
            if (cached !is LyricsState.NotFound) return@withContext cached
        }

        // 1. User's locally saved / imported lyrics (always highest priority)
        readLocalSavedLyrics(track.id)?.let { localState ->
            memoryCache[track.id] = localState
            return@withContext localState
        }

        // 2. Community Cloud Lyrics from Firestore (when signed in)
        cloudLyricsRepository.getSharedLyrics(track.id)?.let { shared ->
            val state = parseRawLyrics(
                rawText = shared.lyricsText,
                source = "Community • ${shared.contributorName}",
            )
            if (state != null) {
                memoryCache[track.id] = state
                return@withContext state
            }
        }

        val cleanTitle = cleanTrackTitle(track.title)
        val cleanArtist = cleanArtistName(track.artist)
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it > 0 }

        // 3a. Exact lookup via LRCLIB /api/get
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

        // 3b. Smart fuzzy search via LRCLIB /api/search (handles multilingual & YouTube-formatted titles)
        val hyphenParts = cleanTitle.split(" - ", " – ", " — ").map { it.trim() }.filter { it.isNotBlank() }
        val searchQueries = linkedSetOf<String>().apply {
            if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) add("$cleanTitle $cleanArtist")
            if (cleanTitle.isNotBlank()) add(cleanTitle)
            if (hyphenParts.size >= 2) {
                add(hyphenParts.last())
                add("${hyphenParts.last()} ${hyphenParts.first()}")
            }
        }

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

        // 4. Official YouTube Music Lyrics & YouTube Video Subtitles (CC) fallback
        if (!track.isLocal) {
            youTubeLyricsClient.fetchFromYouTube(track.id)?.let { ytState ->
                memoryCache[track.id] = ytState
                return@withContext ytState
            }
        }

        LyricsState.NotFound()
    }

    /**
     * Manual Lyrics Search: lets the user refine the search query (e.g. Singlish, Sinhala, or clean song title)
     * and pick from matching LRCLIB results.
     */
    suspend fun searchManualCandidates(query: String): List<LyricsCandidate> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        val responses = runCatching {
            val res = lrcLibApi.searchLyrics(trimmed)
            if (res.isSuccessful) res.body().orEmpty() else emptyList()
        }.getOrDefault(emptyList())

        responses
            .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            .sortedWith(
                compareByDescending<LrcLibResponse> { !it.syncedLyrics.isNullOrBlank() }
                    .thenByDescending { !it.plainLyrics.isNullOrBlank() },
            )
            .take(15)
            .mapIndexed { idx, item ->
                LyricsCandidate(
                    id = item.id?.toString() ?: "cand_$idx",
                    trackName = item.trackName?.trim().orEmpty().ifBlank { trimmed },
                    artistName = item.artistName?.trim().orEmpty().ifBlank { "Unknown Artist" },
                    albumName = item.albumName?.trim().orEmpty(),
                    durationSec = item.duration?.toInt(),
                    syncedLyrics = item.syncedLyrics?.takeIf { it.isNotBlank() },
                    plainLyrics = item.plainLyrics?.takeIf { it.isNotBlank() },
                    source = "LRCLIB",
                )
            }
    }

    /**
     * Applies a manually selected lyrics candidate to the current track and persists it locally
     * so future plays remember the matched lyrics.
     */
    suspend fun applyManualCandidate(
        track: Track,
        candidate: LyricsCandidate,
    ): LyricsState = withContext(Dispatchers.IO) {
        val raw = candidate.syncedLyrics?.takeIf { it.isNotBlank() }
            ?: candidate.plainLyrics?.takeIf { it.isNotBlank() }
            ?: return@withContext LyricsState.NotFound()

        saveLocalLyricsFile(track.id, raw)
        val state = parseRawLyrics(raw, source = "${candidate.source} • Matched")
            ?: LyricsState.NotFound()
        memoryCache[track.id] = state
        state
    }

    /**
     * Saves user-pasted or edited lyrics (auto-detecting `.lrc` timestamps vs plain text)
     * locally on device AND optionally contributes them to JH Music Cloud (`/shared_lyrics`).
     */
    suspend fun saveCustomLyrics(
        track: Track,
        rawText: String,
        shareWithCommunity: Boolean,
    ): SaveLyricsOutcome = withContext(Dispatchers.IO) {
        val cleanText = rawText.trim().take(25_000)
        if (cleanText.isBlank()) {
            return@withContext SaveLyricsOutcome(
                lyricsState = LyricsState.NotFound("Lyrics text cannot be empty"),
                savedToCloud = false,
                message = "Please enter or paste lyrics first.",
            )
        }

        saveLocalLyricsFile(track.id, cleanText)
        val parsedLines = LrcParser.parse(cleanText)
        val isSynced = parsedLines.isNotEmpty()

        var cloudShared = false
        var statusMsg = "Lyrics saved on this device"

        if (shareWithCommunity && cloudLyricsRepository.isSignedIn()) {
            val cloudResult = cloudLyricsRepository.upsertSharedLyrics(
                track = track,
                lyricsText = cleanText,
                isSynced = isSynced,
            )
            cloudResult.onSuccess { uploaded ->
                if (uploaded) {
                    cloudShared = true
                    statusMsg = "Lyrics saved & shared with JH Music community"
                } else {
                    statusMsg = "Saved on your device (community lyrics already exist)"
                }
            }.onFailure {
                statusMsg = "Saved on your device (cloud upload skipped)"
            }
        }

        val sourceLabel = if (cloudShared) "Saved • Community Cloud" else "Saved Lyrics"
        val state = if (isSynced) {
            LyricsState.Synced(lines = parsedLines, source = sourceLabel, rawText = cleanText)
        } else {
            LyricsState.Plain(text = cleanText, source = sourceLabel)
        }
        memoryCache[track.id] = state

        SaveLyricsOutcome(
            lyricsState = state,
            savedToCloud = cloudShared,
            message = statusMsg,
        )
    }

    /**
     * Loads a local `.lrc` or `.txt` file selected by the user via Android Storage Access Framework
     * and persists it locally so it remains available next time this song plays.
     */
    suspend fun loadLocalLrcFile(trackId: String, uri: Uri): LyricsState = withContext(Dispatchers.IO) {
        val rawText = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
            }
        }.getOrNull().orEmpty().trim()

        if (rawText.isBlank()) {
            return@withContext LyricsState.NotFound("Selected .lrc file was empty")
        }

        saveLocalLyricsFile(trackId, rawText)
        val state = parseRawLyrics(rawText, source = "Local .lrc")
            ?: LyricsState.NotFound("Selected .lrc file was empty")
        memoryCache[trackId] = state
        state
    }

    private fun readLocalSavedLyrics(trackId: String): LyricsState? {
        val file = localLyricsFileFor(trackId)
        if (!file.exists()) return null
        val raw = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()?.trim()
        if (raw.isNullOrBlank()) return null
        return parseRawLyrics(raw, source = "Saved Lyrics")
    }

    private fun saveLocalLyricsFile(trackId: String, content: String) {
        runCatching {
            localLyricsFileFor(trackId).writeText(content, StandardCharsets.UTF_8)
        }
    }

    private fun localLyricsFileFor(trackId: String): File {
        val safeName = cloudLyricsRepository.sanitizeLyricsDocId(trackId)
        return File(localLyricsDir, "$safeName.txt")
    }

    private fun parseRawLyrics(rawText: String, source: String): LyricsState? {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return null
        val parsed = LrcParser.parse(trimmed)
        return if (parsed.isNotEmpty()) {
            LyricsState.Synced(lines = parsed, source = source, rawText = trimmed)
        } else {
            LyricsState.Plain(text = trimmed, source = source)
        }
    }

    private fun LrcLibResponse.toLyricsState(): LyricsState? {
        val synced = syncedLyrics?.takeIf { it.isNotBlank() }
        if (synced != null) {
            val parsed = LrcParser.parse(synced)
            if (parsed.isNotEmpty()) {
                return LyricsState.Synced(lines = parsed, source = "LRCLIB", rawText = synced)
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
            .replace(
                Regex(
                    """\s*[\(\[](official|music\s*video|lyric|lyrics|audio|hd|4k|visualizer|live|full\s*song|sinhala\s*song|video\s*song|slowed|reverb|8d|feat\.?[^\)\]]*)[\)\]]""",
                    RegexOption.IGNORE_CASE,
                ),
                "",
            )
            .replace(Regex("""\s*\|.*$"""), "")
            .replace(Regex("""\s*-\s*(official|lyric|audio|full\s*song|sinhala\s*song).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun cleanArtistName(raw: String): String {
        return raw
            .replace(" - Topic", "", ignoreCase = true)
            .replace("VEVO", "", ignoreCase = true)
            .replace("Official", "", ignoreCase = true)
            .substringBefore(",")
            .substringBefore("&")
            .substringBefore("feat.")
            .substringBefore("ft.")
            .trim()
            .ifBlank { raw.trim() }
    }
}
