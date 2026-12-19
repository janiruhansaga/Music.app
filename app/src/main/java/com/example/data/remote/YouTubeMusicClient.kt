package com.example.data.remote

import android.util.Log
import com.example.domain.model.HomeSection
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import com.example.player.SongDeduplicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct HTTP client for YouTube Music & YouTube internal `youtubei/v1` endpoints:
 * - `/youtubei/v1/browse` (`FEmusic_new_releases_videos`, `FEmusic_new_releases`,
 *   `FEmusic_explore`, `FEmusic_home`) for live New Releases & Home recommendations
 * - `/youtubei/v1/search` (YouTube Music Songs/Videos/Albums/Artists + YouTube upload-date
 *   sorted search so songs released today/yesterday appear immediately)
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
        filter: SearchFilter = SearchFilter.ALL,
    ): List<Track> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        when (filter) {
            SearchFilter.ALL -> searchAllSongsAndVideos(trimmed)
            SearchFilter.LATEST -> searchLatestUploads(trimmed)
            SearchFilter.SONGS -> searchSongsWithFreshUploads(trimmed)
            SearchFilter.LYRICS -> searchAllSongsAndVideos("$trimmed lyrics")
            SearchFilter.VIDEOS -> searchVideosWithFallback(trimmed)
            SearchFilter.ALBUMS,
            SearchFilter.ARTISTS,
            -> searchYouTubeMusicOnly(trimmed, filter.ytMusicParams)
        }
    }

    /**
     * Fetches brand-new songs & official music videos from YouTube Music's New Releases
     * browse endpoints (`FEmusic_new_releases_videos`, `FEmusic_new_releases`, `FEmusic_explore`)
     * combined with today/this-week upload-date-sorted YouTube music drops.
     */
    suspend fun getNewReleases(): List<Track> = withContext(Dispatchers.IO) {
        coroutineScope {
            val country = deviceCountryCode()
            val newVideosDeferred = async {
                runCatching { extractTracksFromBrowse(BROWSE_NEW_RELEASES_VIDEOS, country) }
                    .onFailure { Log.w(TAG, "$BROWSE_NEW_RELEASES_VIDEOS failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }
            val newReleasesDeferred = async {
                runCatching { extractTracksFromBrowse(BROWSE_NEW_RELEASES, country) }
                    .onFailure { Log.w(TAG, "$BROWSE_NEW_RELEASES failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }
            val exploreDeferred = async {
                runCatching {
                    browseMusicSections(BROWSE_EXPLORE, country)
                        .filter { section ->
                            val lower = section.title.lowercase(Locale.US)
                            lower.contains("new") ||
                                lower.contains("release") ||
                                lower.contains("video") ||
                                lower.contains("chart") ||
                                lower.contains("trending")
                        }
                        .flatMap { it.tracks }
                }.getOrDefault(emptyList())
            }
            val todayGlobalDeferred = async {
                runCatching {
                    searchWebVideos(
                        query = "new song official music video",
                        sp = SP_THIS_WEEK_UPLOAD_DATE,
                        gl = country,
                        strictSongDuration = true,
                    )
                }.getOrDefault(emptyList())
            }
            val todayLocalDeferred = async {
                runCatching {
                    searchWebVideos(
                        query = "new sinhala song official music video",
                        sp = SP_THIS_WEEK_UPLOAD_DATE,
                        gl = "LK",
                        strictSongDuration = true,
                    )
                }.getOrDefault(emptyList())
            }

            val merged = LinkedHashMap<String, Track>()
            // 1. Official YouTube Music New Releases & New Music Videos
            newVideosDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            newReleasesDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            // 2. Ultra-fresh songs uploaded today / this week
            todayLocalDeferred.await().take(12).forEach { merged.putIfAbsent(it.id, it) }
            todayGlobalDeferred.await().take(12).forEach { merged.putIfAbsent(it.id, it) }
            // 3. Explore New Releases / Trending Music Videos
            exploreDeferred.await().forEach { merged.putIfAbsent(it.id, it) }

            merged.values.take(36).toList()
        }
    }

    /**
     * Fetches the newest Sinhala songs uploaded today & this week via upload-date-sorted search
     * so brand-new releases appear even before YouTube Music's algorithm indexes them.
     */
    suspend fun getLatestSinhalaReleases(): List<Track> = withContext(Dispatchers.IO) {
        coroutineScope {
            val todayDeferred = async {
                runCatching {
                    searchWebVideos(
                        query = "new sinhala song official music video",
                        sp = SP_THIS_WEEK_UPLOAD_DATE,
                        gl = "LK",
                        strictSongDuration = true,
                    )
                }.getOrDefault(emptyList())
            }
            val newestAudioDeferred = async {
                runCatching {
                    searchWebVideos(
                        query = "sinhala new song official",
                        sp = SP_UPLOAD_DATE,
                        gl = "LK",
                        strictSongDuration = true,
                    )
                }.getOrDefault(emptyList())
            }
            val ytmSinhalaDeferred = async {
                runCatching {
                    searchYouTubeMusicOnly("new sinhala song official", SearchFilter.SONGS.ytMusicParams)
                }.getOrDefault(emptyList())
            }

            val merged = LinkedHashMap<String, Track>()
            todayDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            newestAudioDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            ytmSinhalaDeferred.await().take(10).forEach { merged.putIfAbsent(it.id, it) }
            merged.values.take(28).toList()
        }
    }

    suspend fun getHomeRecommendations(): List<HomeSection> = withContext(Dispatchers.IO) {
        coroutineScope {
            val country = deviceCountryCode()
            val newReleasesDeferred = async {
                runCatching { getNewReleases() }.getOrDefault(emptyList())
            }
            val latestSinhalaDeferred = async {
                runCatching { getLatestSinhalaReleases() }.getOrDefault(emptyList())
            }
            val homeDeferred = async {
                runCatching { browseMusicSections(BROWSE_HOME, country) }
                    .onFailure { Log.w(TAG, "$BROWSE_HOME browse failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }
            val exploreDeferred = async {
                runCatching { browseMusicSections(BROWSE_EXPLORE, country) }
                    .onFailure { Log.w(TAG, "$BROWSE_EXPLORE browse failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }

            val sections = mutableListOf<HomeSection>()
            val seenTitles = HashSet<String>()

            val newReleases = newReleasesDeferred.await()
            if (newReleases.isNotEmpty()) {
                sections += HomeSection(
                    title = "New Releases",
                    subtitle = "Latest songs & official videos dropped today and this week",
                    tracks = newReleases.take(18),
                )
                seenTitles += "new releases"
            }

            val freshSinhala = latestSinhalaDeferred.await()
            if (freshSinhala.isNotEmpty()) {
                sections += HomeSection(
                    title = "Just Dropped • Sinhala",
                    subtitle = "Newest Sinhala songs uploaded today & this week",
                    tracks = freshSinhala.take(16),
                )
                seenTitles += "just dropped • sinhala"
            }

            for (section in exploreDeferred.await()) {
                val key = section.title.trim().lowercase(Locale.US)
                if (section.tracks.isNotEmpty() && seenTitles.add(key)) {
                    sections += section
                }
            }

            for (section in homeDeferred.await()) {
                val key = section.title.trim().lowercase(Locale.US)
                if (section.tracks.isNotEmpty() && seenTitles.add(key)) {
                    sections += section
                }
            }

            if (sections.isEmpty()) {
                val quickPicks = runCatching { search("top global hits official audio", SearchFilter.SONGS) }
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
    }

    suspend fun getRelatedTracks(videoId: String): List<Track> = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext emptyList()
        val merged = LinkedHashMap<String, Track>()

        // Wave 1 (parallel, fast): YouTube Music WEB_REMIX + ANDROID_MUSIC Radio Automix (RDAMVM)
        coroutineScope {
            val webRemixDeferred = async {
                withTimeoutOrNull(7_000L) {
                    runCatching {
                        val ytmBody = buildBaseContext().apply {
                            put("videoId", videoId)
                            put("playlistId", "RDAMVM$videoId")
                            put("isAudioOnly", true)
                            put("enablePersistentPlaylistPanel", true)
                            put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
                        }
                        val json = postYouTubeMusic("next", ytmBody)
                        parseUpNextTracks(json).filter { it.id != videoId }
                    }.onFailure {
                        Log.w(TAG, "YTM RDAMVM next failed for $videoId: ${it.message}")
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val androidMusicDeferred = async {
                withTimeoutOrNull(7_000L) {
                    runCatching {
                        val androidMusicBody = buildAndroidMusicContext().apply {
                            put("videoId", videoId)
                            put("playlistId", "RDAMVM$videoId")
                            put("isAudioOnly", true)
                            put("enablePersistentPlaylistPanel", true)
                            put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
                        }
                        val json = postYouTubeAndroidMusic("next", androidMusicBody)
                        parseUpNextTracks(json).filter { it.id != videoId }
                    }.onFailure {
                        Log.w(TAG, "ANDROID_MUSIC RDAMVM next failed for $videoId: ${it.message}")
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }

            webRemixDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            androidMusicDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
        }

        // Wave 2 (parallel): YouTube Web Mix Radio (RD$videoId) + Watch-Next recommendations
        // Works on regular YouTube music uploads & Sinhala/indie MVs that lack a YTM Automix
        if (merged.size < 6) {
            coroutineScope {
                val webMixDeferred = async {
                    withTimeoutOrNull(7_000L) {
                        runCatching {
                            val webMixBody = buildWebClientContext().apply {
                                put("videoId", videoId)
                                put("playlistId", "RD$videoId")
                            }
                            val json = postYouTubeWeb("next", webMixBody)
                            parseUpNextTracks(json).filter { it.id != videoId }
                        }.onFailure {
                            Log.w(TAG, "YouTube Web RD mix next failed for $videoId: ${it.message}")
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
                val watchNextDeferred = async {
                    withTimeoutOrNull(7_000L) {
                        runCatching {
                            val watchNextBody = buildWebClientContext().apply {
                                put("videoId", videoId)
                            }
                            val json = postYouTubeWeb("next", watchNextBody)
                            parseUpNextTracks(json).filter { it.id != videoId }
                        }.onFailure {
                            Log.w(TAG, "YouTube Web watch-next failed for $videoId: ${it.message}")
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }

                webMixDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
                watchNextDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            }
        }

        // Wave 3: NewPipe Extractor v0.27.1 relatedItems fallback (battle-tested on mobile carrier networks)
        if (merged.size < 6) {
            withTimeoutOrNull(9_000L) {
                runCatching {
                    fetchRelatedViaNewPipe(videoId)
                        .filter { it.id != videoId }
                        .forEach { merged.putIfAbsent(it.id, it) }
                }.onFailure {
                    Log.w(TAG, "NewPipe relatedItems failed for $videoId: ${it.message}")
                }
            }
        }

        val candidates = merged.values.toList()
        runCatching {
            SongDeduplicator.filterUniqueCandidates(candidates, emptyList())
        }.getOrDefault(candidates)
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

    /**
     * Searches sorted strictly by Upload Date (`sp = CAI%3D`) so songs released minutes,
     * hours, or days ago appear right at the top.
     */
    private suspend fun searchLatestUploads(query: String): List<Track> = coroutineScope {
        val country = deviceCountryCode()
        val byDateDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = SP_UPLOAD_DATE,
                    gl = country,
                    strictSongDuration = false,
                )
            }.onFailure { Log.w(TAG, "YouTube upload-date search failed: ${it.message}") }
                .getOrDefault(emptyList())
        }
        val thisWeekDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = SP_THIS_WEEK_UPLOAD_DATE,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }

        val merged = LinkedHashMap<String, Track>()
        byDateDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
        thisWeekDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
        if (merged.isEmpty()) {
            searchYouTubeMusicOnly(query, SearchFilter.VIDEOS.ytMusicParams)
                .forEach { merged.putIfAbsent(it.id, it) }
        }
        merged.values.toList()
    }

    /**
     * Unified default "All" search that combines official YouTube Music songs, YouTube Music
     * videos, unfiltered Top Results, and full YouTube web video results in parallel.
     * Ensures songs that only exist as videos appear right at the top alongside official audio
     * tracks without forcing the user to switch to the Videos filter.
     */
    private suspend fun searchAllSongsAndVideos(query: String): List<Track> = coroutineScope {
        val country = deviceCountryCode()
        val ytmAllDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, "") }
                .getOrDefault(emptyList())
        }
        val ytmSongsDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, SearchFilter.SONGS.ytMusicParams) }
                .getOrDefault(emptyList())
        }
        val ytmVideosDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, SearchFilter.VIDEOS.ytMusicParams) }
                .getOrDefault(emptyList())
        }
        val webRelevanceDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = null,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }
        val freshWebDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = SP_THIS_WEEK_UPLOAD_DATE,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }

        val ytmAll = ytmAllDeferred.await()
        val ytmSongs = ytmSongsDeferred.await()
        val ytmVideos = ytmVideosDeferred.await()
        val webRelevance = webRelevanceDeferred.await()
        val freshWeb = freshWebDeferred.await()

        // Deduplicate while assigning each track a blended relevance score combining
        // source rank + query keyword match so video-only songs matching the exact query
        // rise to the top rather than getting buried behind loosely related catalog songs.
        data class ScoredTrack(val track: Track, val score: Double, val order: Int)

        val scoredById = LinkedHashMap<String, ScoredTrack>()
        var insertionOrder = 0

        fun addPool(list: List<Track>, baseWeight: Double, decay: Double) {
            list.forEachIndexed { index, track ->
                val rankScore = (baseWeight - index * decay).coerceAtLeast(1.0)
                val matchBoost = computeQueryMatchBoost(query, track)
                val totalScore = rankScore + matchBoost
                val existing = scoredById[track.id]
                if (existing == null) {
                    scoredById[track.id] = ScoredTrack(track, totalScore, insertionOrder++)
                } else {
                    // Track appeared in multiple sources (e.g. both YTM & Web): boost confidence
                    // while keeping the first (higher-metadata YTM) Track instance.
                    scoredById[track.id] = existing.copy(
                        score = maxOf(existing.score, totalScore) + 6.0,
                    )
                }
            }
        }

        // Unfiltered YTM top results + official Songs + YTM Videos + Web Videos all get balanced
        // base weights so both audio songs and video-only songs surface immediately at the top.
        addPool(ytmAll.take(15), baseWeight = 34.0, decay = 1.6)
        addPool(ytmSongs.take(15), baseWeight = 30.0, decay = 1.6)
        addPool(ytmVideos.take(15), baseWeight = 30.0, decay = 1.6)
        addPool(webRelevance.take(20), baseWeight = 29.0, decay = 1.3)
        addPool(freshWeb.filter { isRecentUpload(it.album) }.take(8), baseWeight = 25.0, decay = 1.5)

        // Append any remaining items from each source so long result lists remain rich
        addPool(ytmSongs.drop(15), baseWeight = 10.0, decay = 0.5)
        addPool(ytmVideos.drop(15), baseWeight = 10.0, decay = 0.5)
        addPool(webRelevance.drop(20), baseWeight = 9.0, decay = 0.5)

        val ranked = scoredById.values
            .sortedWith(compareByDescending<ScoredTrack> { it.score }.thenBy { it.order })
            .map { it.track }
            .take(45)

        if (ranked.size >= 4) {
            ranked
        } else {
            val fallback = runCatching { searchViaNewPipe(query) }.getOrDefault(emptyList())
            val combined = LinkedHashMap<String, Track>()
            ranked.forEach { combined.putIfAbsent(it.id, it) }
            fallback.forEach { combined.putIfAbsent(it.id, it) }
            combined.values.take(45).toList()
        }
    }

    /**
     * Scores how closely a track's title & artist match the user's search query so exact-title
     * video-only tracks jump ahead of partial/fuzzy catalog results.
     */
    private fun computeQueryMatchBoost(query: String, track: Track): Double {
        val cleanQuery = query.lowercase(Locale.ROOT).trim()
        if (cleanQuery.isBlank()) return 0.0
        val titleLower = track.title.lowercase(Locale.ROOT)
        val combinedLower = "$titleLower ${track.artist.lowercase(Locale.ROOT)}"

        var boost = 0.0
        if (titleLower == cleanQuery) {
            boost += 24.0
        } else if (titleLower.contains(cleanQuery)) {
            boost += 16.0
        } else if (combinedLower.contains(cleanQuery)) {
            boost += 10.0
        }

        val tokens = cleanQuery.split(Regex("\\s+")).filter { it.length >= 2 }
        if (tokens.isNotEmpty()) {
            val matchedInTitle = tokens.count { titleLower.contains(it) }
            val matchedInCombined = tokens.count { combinedLower.contains(it) }
            val titleRatio = matchedInTitle.toDouble() / tokens.size
            val combinedRatio = matchedInCombined.toDouble() / tokens.size
            boost += titleRatio * 14.0 + combinedRatio * 8.0
        }
        return boost
    }

    /**
     * Merges YouTube Music catalog songs with fresh YouTube uploads so searching for a brand-new
     * song released today/yesterday finds it immediately on the "Songs" tab as well.
     */
    private suspend fun searchSongsWithFreshUploads(query: String): List<Track> = coroutineScope {
        val country = deviceCountryCode()
        val ytmSongsDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, SearchFilter.SONGS.ytMusicParams) }
                .getOrDefault(emptyList())
        }
        val ytmVideosDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, SearchFilter.VIDEOS.ytMusicParams) }
                .getOrDefault(emptyList())
        }
        val freshWebDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = SP_THIS_WEEK_UPLOAD_DATE,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }
        val webRelevanceDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = null,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }

        val ytmSongs = ytmSongsDeferred.await()
        val ytmVideos = ytmVideosDeferred.await()
        val freshWeb = freshWebDeferred.await()
        val webRelevance = webRelevanceDeferred.await()

        val merged = LinkedHashMap<String, Track>()
        // Keep top 3 YTM catalog matches first for high-relevance classic searches
        ytmSongs.take(3).forEach { merged.putIfAbsent(it.id, it) }
        // Inject brand-new releases uploaded recently (hours/days/week ago) near the top
        freshWeb.filter { isRecentUpload(it.album) }.take(6).forEach { merged.putIfAbsent(it.id, it) }
        // Then web relevance matches that are recent uploads (captures exact new song titles)
        webRelevance.filter { isRecentUpload(it.album) }.take(6).forEach { merged.putIfAbsent(it.id, it) }
        // Interleave top music videos & remaining YTM songs so video-only tracks remain visible
        ytmVideos.take(6).forEach { merged.putIfAbsent(it.id, it) }
        ytmSongs.drop(3).forEach { merged.putIfAbsent(it.id, it) }
        ytmVideos.drop(6).take(8).forEach { merged.putIfAbsent(it.id, it) }
        // Remaining YouTube matches as catch-all for newly released/unindexed tracks
        webRelevance.forEach { merged.putIfAbsent(it.id, it) }

        merged.values.take(40).toList()
    }

    private suspend fun searchVideosWithFallback(query: String): List<Track> = coroutineScope {
        val country = deviceCountryCode()
        val ytmVideosDeferred = async {
            runCatching { searchYouTubeMusicOnly(query, SearchFilter.VIDEOS.ytMusicParams) }
                .getOrDefault(emptyList())
        }
        val webDeferred = async {
            runCatching {
                searchWebVideos(
                    query = query,
                    sp = null,
                    gl = country,
                    strictSongDuration = false,
                )
            }.getOrDefault(emptyList())
        }

        val merged = LinkedHashMap<String, Track>()
        ytmVideosDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
        webDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
        merged.values.take(35).toList()
    }

    private fun searchYouTubeMusicOnly(query: String, params: String): List<Track> {
        val body = buildBaseContext().apply {
            put("query", query)
            if (params.isNotBlank()) put("params", params)
        }
        val responseJson = postYouTubeMusic("search", body)
        val parsed = parseSearchTracks(responseJson)
        if (parsed.isNotEmpty()) return parsed

        val fallbackBody = buildBaseContext().apply {
            put("query", query)
        }
        return parseSearchTracks(postYouTubeMusic("search", fallbackBody))
    }

    private fun browseMusicSections(
        browseId: String,
        gl: String = deviceCountryCode(),
    ): List<HomeSection> {
        val body = buildBaseContext(gl).apply {
            put("browseId", browseId)
        }
        val json = postYouTubeMusic("browse", body)
        return parseBrowseSections(json)
    }

    private fun extractTracksFromBrowse(
        browseId: String,
        gl: String = deviceCountryCode(),
    ): List<Track> {
        val body = buildBaseContext(gl).apply {
            put("browseId", browseId)
        }
        val json = postYouTubeMusic("browse", body)
        val tracks = LinkedHashMap<String, Track>()

        parseBrowseSections(json).forEach { section ->
            section.tracks.forEach { tracks.putIfAbsent(it.id, it) }
        }

        // Also scan directly for any two-row or responsive items (e.g., FEmusic_new_releases_videos grids)
        val twoRowItems = mutableListOf<JSONObject>()
        collectObjectsByKey(json, "musicTwoRowItemRenderer", twoRowItems)
        for (item in twoRowItems) {
            parseTwoRowItem(item)?.let { tracks.putIfAbsent(it.id, it) }
        }
        val responsiveItems = mutableListOf<JSONObject>()
        collectObjectsByKey(json, "musicResponsiveListItemRenderer", responsiveItems)
        for (item in responsiveItems) {
            parseResponsiveListItem(item)?.let { tracks.putIfAbsent(it.id, it) }
        }

        return tracks.values.toList()
    }

    private fun searchWebVideos(
        query: String,
        sp: String?,
        gl: String = deviceCountryCode(),
        strictSongDuration: Boolean,
    ): List<Track> {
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
                            put("gl", gl)
                        },
                    )
                },
            )
            put("query", query)
            if (!sp.isNullOrBlank()) {
                put("params", sp)
            }
        }
        val json = postYouTubeWeb("search", payload)
        return parseWebVideoRenderers(json, strictSongDuration)
    }

    private fun postYouTubeMusic(endpoint: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url("$BASE_URL/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_REMIX_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("Cookie", YOUTUBE_CONSENT_COOKIE)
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

    private fun postYouTubeAndroidMusic(endpoint: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url("$BASE_URL/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", ANDROID_MUSIC_USER_AGENT)
            .header("Cookie", YOUTUBE_CONSENT_COOKIE)
            .header("X-YouTube-Client-Name", "21")
            .header("X-YouTube-Client-Version", ANDROID_MUSIC_VERSION)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Android Music $endpoint failed with HTTP ${response.code}")
            }
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun postYouTubeWeb(endpoint: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url("$WEB_BASE_URL/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_REMIX_USER_AGENT)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .header("Cookie", YOUTUBE_CONSENT_COOKIE)
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", WEB_CLIENT_VERSION)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("YouTube $endpoint failed with HTTP ${response.code}")
            }
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun fetchRelatedViaNewPipe(videoId: String): List<Track> {
        ensureNewPipeReady()
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
        extractor.fetchPage()
        val relatedItems = extractor.relatedItems?.items.orEmpty()
        return parseNewPipeStreamItems(relatedItems)
    }

    private fun searchViaNewPipe(query: String): List<Track> {
        ensureNewPipeReady()
        val extractor = ServiceList.YouTube.getSearchExtractor(query)
        extractor.fetchPage()
        val items = extractor.initialPage?.items.orEmpty()
        return parseNewPipeStreamItems(items)
    }

    private fun parseNewPipeStreamItems(items: List<*>): List<Track> {
        val tracks = LinkedHashMap<String, Track>()
        for (item in items) {
            val stream = item as? StreamInfoItem ?: continue
            val videoId = extractVideoIdFromUrl(stream.url) ?: continue
            val title = stream.name?.trim().orEmpty()
            if (title.isBlank()) continue
            val durationMs = if (stream.duration > 0L) stream.duration * 1000L else 0L
            if (durationMs > 0L && durationMs !in 30_000L..900_000L) continue
            val artist = stream.uploaderName?.trim().orEmpty().ifBlank { "YouTube" }
            val bestThumb = stream.thumbnails
                ?.maxByOrNull { it.width }
                ?.url
                ?.takeIf { it.isNotBlank() }
                ?: highResThumbnailUrl(videoId)
            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = upgradeThumbnailResolution(bestThumb),
                ),
            )
        }
        return tracks.values.toList()
    }

    private fun extractVideoIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = VIDEO_ID_URL_REGEX.find(url)
        return match?.groupValues?.getOrNull(1)?.takeIf { it.length == 11 }
    }

    private fun ensureNewPipeReady() {
        if (NewPipe.getDownloader() == null) {
            runCatching { NewPipe.init(OkHttpNewPipeDownloader(okHttpClient)) }
        }
    }

    private fun buildAndroidMusicContext(gl: String = deviceCountryCode()): JSONObject = JSONObject().apply {
        put(
            "context",
            JSONObject().apply {
                put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "ANDROID_MUSIC")
                        put("clientVersion", ANDROID_MUSIC_VERSION)
                        put("androidSdkVersion", 34)
                        put("hl", "en")
                        put("gl", gl)
                    },
                )
            },
        )
    }

    private fun buildWebClientContext(gl: String = deviceCountryCode()): JSONObject = JSONObject().apply {
        put(
            "context",
            JSONObject().apply {
                put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", WEB_CLIENT_VERSION)
                        put("hl", "en")
                        put("gl", gl)
                    },
                )
            },
        )
    }

    private fun buildBaseContext(gl: String = deviceCountryCode()): JSONObject = JSONObject().apply {
        put(
            "context",
            JSONObject().apply {
                put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", WEB_REMIX_VERSION)
                        put("hl", "en")
                        put("gl", gl)
                    },
                )
            },
        )
    }

    private fun deviceCountryCode(): String {
        return Locale.getDefault().country
            .uppercase(Locale.US)
            .takeIf { it.length == 2 }
            ?: "LK"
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

    private fun parseWebVideoRenderers(
        root: JSONObject,
        strictSongDuration: Boolean,
    ): List<Track> {
        val renderers = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "videoRenderer", renderers)

        val tracks = LinkedHashMap<String, Track>()
        for (video in renderers) {
            val videoId = video.optString("videoId")
            if (videoId.isBlank()) continue

            val title = extractRunsText(video.optJSONObject("title")).ifBlank { continue }
            val lengthText = extractRunsText(video.optJSONObject("lengthText"))
            val durationMs = parseDurationText(lengthText)
            // Skip livestreams & upcoming premieres that have no playable duration yet
            if (durationMs <= 0L) continue
            if (strictSongDuration) {
                // Keep real full songs (1 min to 12 min), skip Shorts & hour-long compilations
                if (durationMs !in 60_000L..720_000L) continue
            } else {
                // For user searches, only skip ultra-short non-song snippets (< 25s)
                if (durationMs < 25_000L) continue
            }

            val artist = extractRunsText(video.optJSONObject("ownerText"))
                .ifBlank { extractRunsText(video.optJSONObject("longBylineText")) }
                .ifBlank { extractRunsText(video.optJSONObject("shortBylineText")) }
                .ifBlank { "YouTube" }
            val publishedTime = extractRunsText(video.optJSONObject("publishedTimeText"))
            val thumb = extractBestThumbnail(video.optJSONObject("thumbnail"))
                ?: highResThumbnailUrl(videoId)

            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    album = publishedTime,
                    durationMs = durationMs,
                    thumbnailUrl = upgradeThumbnailResolution(thumb),
                ),
            )
        }
        return tracks.values.toList()
    }

    private fun parseBrowseSections(root: JSONObject): List<HomeSection> {
        val sections = mutableListOf<HomeSection>()

        // 1. Standard carousel shelves (FEmusic_home, FEmusic_explore, FEmusic_new_releases)
        val carousels = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicCarouselShelfRenderer", carousels)
        for (shelf in carousels) {
            val headerTitle = shelf
                .optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
                ?.let { extractRunsText(it) }
                .orEmpty()
                .ifBlank { "Recommended" }

            val contents = shelf.optJSONArray("contents") ?: continue
            val tracks = parseShelfItemsArray(contents)
            if (tracks.isNotEmpty()) {
                sections += HomeSection(title = headerTitle, tracks = tracks)
            }
        }

        // 2. Vertical musicShelfRenderer sections
        val musicShelves = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicShelfRenderer", musicShelves)
        for (shelf in musicShelves) {
            val headerTitle = extractRunsText(shelf.optJSONObject("title"))
                .ifBlank { "New Releases" }
            val contents = shelf.optJSONArray("contents") ?: continue
            val tracks = parseShelfItemsArray(contents)
            if (tracks.isNotEmpty()) {
                sections += HomeSection(title = headerTitle, tracks = tracks)
            }
        }

        // 3. Grid sections (used by FEmusic_new_releases_videos & FEmusic_new_releases)
        val grids = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "gridRenderer", grids)
        for (grid in grids) {
            val headerTitle = grid
                .optJSONObject("header")
                ?.optJSONObject("gridHeaderRenderer")
                ?.optJSONObject("title")
                ?.let { extractRunsText(it) }
                .orEmpty()
                .ifBlank { "New Releases" }
            val items = grid.optJSONArray("items") ?: continue
            val tracks = parseShelfItemsArray(items)
            if (tracks.isNotEmpty()) {
                sections += HomeSection(title = headerTitle, tracks = tracks)
            }
        }

        return sections
    }

    private fun parseShelfItemsArray(items: JSONArray): List<Track> {
        val tracks = LinkedHashMap<String, Track>()
        for (i in 0 until items.length()) {
            val entry = items.optJSONObject(i) ?: continue
            entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                parseResponsiveListItem(r)?.let { tracks.putIfAbsent(it.id, it) }
            }
            entry.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                parseTwoRowItem(r)?.let { tracks.putIfAbsent(it.id, it) }
            }
        }
        return tracks.values.toList()
    }

    private fun parseUpNextTracks(root: JSONObject): List<Track> {
        val tracks = LinkedHashMap<String, Track>()

        // 1. Standard YouTube Music & YouTube Mix playlist panel items
        val panelItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "playlistPanelVideoRenderer", panelItems)
        for (item in panelItems) {
            val videoId = item.optString("videoId")
            if (videoId.isBlank()) continue
            val title = extractRunsText(item.optJSONObject("title")).ifBlank { continue }
            val artist = extractRunsText(item.optJSONObject("shortBylineText"))
                .ifBlank { extractRunsText(item.optJSONObject("longBylineText")) }
                .ifBlank { "Unknown Artist" }
            val durationMs = parseDurationText(extractRunsText(item.optJSONObject("lengthText")))
            if (durationMs > 900_000L) continue
            val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
                ?: highResThumbnailUrl(videoId)

            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = upgradeThumbnailResolution(thumb),
                ),
            )
        }

        // 2. YouTube Web Watch-Next classic sidebar items (compactVideoRenderer)
        val compactItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "compactVideoRenderer", compactItems)
        for (item in compactItems) {
            val videoId = item.optString("videoId")
            if (videoId.isBlank()) continue
            val title = extractRunsText(item.optJSONObject("title")).ifBlank { continue }
            val durationMs = parseDurationText(extractRunsText(item.optJSONObject("lengthText")))
            // Skip livestreams, Shorts (<35s), and long full-hour mixes (>15m)
            if (durationMs !in 35_000L..900_000L) continue
            val artist = extractRunsText(item.optJSONObject("shortBylineText"))
                .ifBlank { extractRunsText(item.optJSONObject("longBylineText")) }
                .ifBlank { "YouTube" }
            val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
                ?: highResThumbnailUrl(videoId)

            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = upgradeThumbnailResolution(thumb),
                ),
            )
        }

        // 3. Modern YouTube 2025/2026 Watch-Next sidebar items (lockupViewModel)
        val lockupItems = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "lockupViewModel", lockupItems)
        for (lockup in lockupItems) {
            val contentType = lockup.optString("contentType")
            if (contentType.isNotBlank() && contentType != "LOCKUP_CONTENT_TYPE_VIDEO") continue
            val videoId = lockup.optString("contentId")
            if (videoId.length != 11) continue

            val metaVm = lockup.optJSONObject("metadata")
                ?.optJSONObject("lockupMetadataViewModel")
                ?: continue
            val title = metaVm.optJSONObject("title")?.optString("content")?.trim().orEmpty()
            if (title.isBlank()) continue

            val artist = metaVm.optJSONObject("metadata")
                ?.optJSONObject("contentMetadataViewModel")
                ?.optJSONArray("metadataRows")
                ?.optJSONObject(0)
                ?.optJSONArray("metadataParts")
                ?.optJSONObject(0)
                ?.optJSONObject("text")
                ?.optString("content")
                ?.trim()
                .orEmpty()
                .ifBlank { "YouTube" }

            var durationMs = 0L
            val badgeObjects = mutableListOf<JSONObject>()
            collectObjectsByKey(lockup, "thumbnailBadgeViewModel", badgeObjects)
            for (badge in badgeObjects) {
                val parsed = parseDurationText(badge.optString("text"))
                if (parsed > 0L) {
                    durationMs = parsed
                    break
                }
            }
            if (durationMs > 0L && durationMs !in 35_000L..900_000L) continue

            val thumb = extractLockupThumbnail(lockup) ?: highResThumbnailUrl(videoId)
            tracks.putIfAbsent(
                videoId,
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = upgradeThumbnailResolution(thumb),
                ),
            )
        }

        return tracks.values.toList()
    }

    private fun extractLockupThumbnail(lockup: JSONObject): String? {
        val sources = lockup.optJSONObject("contentImage")
            ?.optJSONObject("thumbnailViewModel")
            ?.optJSONObject("image")
            ?.optJSONArray("sources")
            ?: return null
        var bestUrl: String? = null
        var bestWidth = -1
        for (i in 0 until sources.length()) {
            val src = sources.optJSONObject(i) ?: continue
            val url = src.optString("url")
            val width = src.optInt("width", 0)
            if (url.isNotBlank() && width >= bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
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
            ?: extractVideoId(item)
            ?: return null

        val title = extractRunsText(item.optJSONObject("title"))
        if (title.isBlank()) return null

        val subtitleParts = extractCleanMetadataParts(item.optJSONObject("subtitle")?.optJSONArray("runs"))
            .filterNot { isNoiseLabel(it) }
        val artist = subtitleParts.firstOrNull() ?: "YouTube Music"
        val album = subtitleParts.getOrNull(1).orEmpty()
        val thumbnail = extractBestThumbnail(
            item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail"),
        ) ?: highResThumbnailUrl(videoId)

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            album = album,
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
        val lower = text.lowercase(Locale.US)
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

    private fun isRecentUpload(publishedTimeText: String): Boolean {
        if (publishedTimeText.isBlank()) return false
        val lower = publishedTimeText.lowercase(Locale.US)
        return lower.contains("second") ||
            lower.contains("minute") ||
            lower.contains("hour") ||
            lower.contains("day") ||
            lower.contains("week") ||
            lower.contains("today") ||
            lower.contains("yesterday")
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

    private fun upgradeThumbnailResolution(url: String): String =
        com.example.util.ArtworkUrlNormalizer.normalize(url, maxDimension = 720) ?: url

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
        private const val WEB_BASE_URL = "https://www.youtube.com/youtubei/v1"
        private const val WEB_REMIX_VERSION = "1.20250501.01.00"
        private const val WEB_CLIENT_VERSION = "2.20250501.00.00"
        private const val ANDROID_MUSIC_VERSION = "7.29.52"
        private const val ANDROID_MUSIC_USER_AGENT =
            "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14; en_US; Pixel 8) gzip"
        private const val YOUTUBE_CONSENT_COOKIE = "SOCS=CAI"
        private const val WEB_REMIX_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private val VIDEO_ID_URL_REGEX = Regex("""(?:v=|youtu\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})""")

        // YouTube Music Explore & New Releases Browse IDs
        private const val BROWSE_HOME = "FEmusic_home"
        private const val BROWSE_EXPLORE = "FEmusic_explore"
        private const val BROWSE_NEW_RELEASES = "FEmusic_new_releases"
        private const val BROWSE_NEW_RELEASES_VIDEOS = "FEmusic_new_releases_videos"

        // YouTube InnerTube Search Sort/Filter Params (`sp`)
        private const val SP_UPLOAD_DATE = "CAI%3D"             // Sort by Upload Date (newest first)
        private const val SP_THIS_WEEK_UPLOAD_DATE = "CAISBAgDEAE%3D" // This Week + Sort by Upload Date

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
