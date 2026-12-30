package com.example.story

import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "IsrcFinderClient"

@Immutable
data class IsrcTrackResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val isrc: String,
    val artworkUrl: String?,
    val durationSec: Int,
    val source: String,
) {
    /** Exact query string ready to paste directly into Instagram Story's Music Sticker search bar. */
    val instagramSearchQuery: String
        get() = "isrc:${isrc.trim().uppercase()}"
}

/**
 * Real-time public ISRC Finder using Deezer Public Catalog API + MusicBrainz Recording API
 * (no API key required).
 *
 * Users search any song -> see its exact `isrc:XXXXXXXXXXXX` code right next to the track ->
 * copy & paste into Instagram Story's native Music Sticker search bar to pull the track directly
 * from Instagram's music servers!
 */
@Singleton
class IsrcFinderClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val lookupClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Cleans noisy YouTube titles like `"Song Name (Official Video) | Artist [4K]"` so catalog
     * ISRC lookups hit the exact official release on the first try.
     */
    fun buildCleanSearchQuery(rawTitle: String, rawArtist: String = ""): String {
        val cleanTitle = rawTitle
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(
                Regex(
                    """\((?:[^)]*(?:official|video|audio|lyric|lyrics|hd|4k|mv|visualizer|full song|sinhala|music)[^)]*)\)""",
                    RegexOption.IGNORE_CASE,
                ),
                " ",
            )
            .replace(Regex("""\|.*$"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val cleanArtist = rawArtist
            .replace(Regex("""\b(?:official|vevo|music|topic)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return when {
            cleanTitle.isBlank() -> cleanArtist
            cleanArtist.isBlank() -> cleanTitle
            cleanTitle.contains(cleanArtist, ignoreCase = true) -> cleanTitle
            else -> "$cleanTitle $cleanArtist"
        }.trim()
    }

    suspend fun searchIsrc(rawQuery: String): List<IsrcTrackResult> = withContext(Dispatchers.IO) {
        val query = rawQuery.trim()
        if (query.isBlank()) return@withContext emptyList()

        val collected = LinkedHashMap<String, IsrcTrackResult>()

        // 1) Deezer public catalog search + parallel track detail lookup for real ISRCs
        val deezerResults = runCatching { searchViaDeezer(query) }
            .onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "Deezer ISRC search failed: ${err.message}")
            }
            .getOrDefault(emptyList())

        deezerResults.forEach { item ->
            val key = item.isrc.uppercase()
            if (key.isNotBlank() && !collected.containsKey(key)) {
                collected[key] = item
            }
        }

        // 2) MusicBrainz public recording search (great fallback for regional / indie / Sinhala releases)
        if (collected.size < 4) {
            val mbResults = runCatching { searchViaMusicBrainz(query) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "MusicBrainz ISRC search failed: ${err.message}")
                }
                .getOrDefault(emptyList())

            mbResults.forEach { item ->
                val key = item.isrc.uppercase()
                if (key.isNotBlank() && !collected.containsKey(key)) {
                    collected[key] = item
                }
            }
        }

        collected.values.toList()
    }

    private suspend fun searchViaDeezer(query: String): List<IsrcTrackResult> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "https://api.deezer.com/search?q=$encoded&limit=10"
        val req = Request.Builder()
            .url(searchUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "JHMusic/1.9.2")
            .get()
            .build()

        val trackIds = mutableListOf<Long>()
        lookupClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@coroutineScope emptyList()
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@coroutineScope emptyList()
            val root = JSONObject(body)
            val data = root.optJSONArray("data") ?: JSONArray()
            for (i in 0 until minOf(data.length(), 10)) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optLong("id", -1L)
                if (id > 0L) trackIds += id
            }
        }

        if (trackIds.isEmpty()) return@coroutineScope emptyList()

        // Fetch individual Deezer track objects concurrently to obtain exact verified ISRC codes
        val deferred = trackIds.map { id ->
            async(Dispatchers.IO) {
                runCatching { fetchDeezerTrackDetail(id) }.getOrNull()
            }
        }
        deferred.awaitAll().filterNotNull()
    }

    private fun fetchDeezerTrackDetail(trackId: Long): IsrcTrackResult? {
        val req = Request.Builder()
            .url("https://api.deezer.com/track/$trackId")
            .header("Accept", "application/json")
            .header("User-Agent", "JHMusic/1.9.2")
            .get()
            .build()

        lookupClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            val json = JSONObject(body)
            val isrc = json.optString("isrc").trim().uppercase()
            if (isrc.length < 8) return null
            val title = json.optString("title").trim().ifBlank { return null }
            val artist = json.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                .ifBlank { "Unknown Artist" }
            val albumObj = json.optJSONObject("album")
            val album = albumObj?.optString("title")?.trim().orEmpty()
            val artwork = albumObj?.optString("cover_medium")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("cover")?.takeIf { it.isNotBlank() }
            val durationSec = json.optInt("duration", 0).coerceAtLeast(0)

            return IsrcTrackResult(
                id = "dz_$trackId",
                title = title,
                artist = artist,
                album = album,
                isrc = isrc,
                artworkUrl = artwork,
                durationSec = durationSec,
                source = "Deezer Catalog",
            )
        }
    }

    private fun searchViaMusicBrainz(query: String): List<IsrcTrackResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://musicbrainz.org/ws/2/recording/?query=$encoded&fmt=json&inc=isrcs&limit=10"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "JHMusic/1.9.2 (https://janiruportfolo.vercel.app/download)")
            .get()
            .build()

        lookupClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return emptyList()
            val root = JSONObject(body)
            val recordings = root.optJSONArray("recordings") ?: return emptyList()
            val out = mutableListOf<IsrcTrackResult>()
            for (i in 0 until recordings.length()) {
                val rec = recordings.optJSONObject(i) ?: continue
                val isrcs = rec.optJSONArray("isrcs") ?: continue
                if (isrcs.length() == 0) continue
                val isrc = isrcs.optString(0).trim().uppercase()
                if (isrc.length < 8) continue

                val id = rec.optString("id").ifBlank { "mb_$i" }
                val title = rec.optString("title").trim().ifBlank { continue }
                val artistCredit = rec.optJSONArray("artist-credit")
                val artistName = buildString {
                    if (artistCredit != null) {
                        for (a in 0 until artistCredit.length()) {
                            val item = artistCredit.optJSONObject(a) ?: continue
                            val name = item.optString("name").ifBlank {
                                item.optJSONObject("artist")?.optString("name").orEmpty()
                            }
                            val joinPhrase = item.optString("joinphrase")
                            if (name.isNotBlank()) {
                                append(name)
                                append(joinPhrase)
                            }
                        }
                    }
                }.trim().ifBlank { "Unknown Artist" }

                val releases = rec.optJSONArray("releases")
                val albumName = releases?.optJSONObject(0)?.optString("title").orEmpty()
                val durationSec = (rec.optLong("length", 0L) / 1000L).toInt().coerceAtLeast(0)

                out += IsrcTrackResult(
                    id = "mb_$id",
                    title = title,
                    artist = artistName,
                    album = albumName,
                    isrc = isrc,
                    artworkUrl = null,
                    durationSec = durationSec,
                    source = "MusicBrainz",
                )
            }
            return out
        }
    }
}
