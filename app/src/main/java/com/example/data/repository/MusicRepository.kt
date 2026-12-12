package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import com.example.data.backup.BackupHistoryEntryDto
import com.example.data.backup.BackupListeningSessionDto
import com.example.data.backup.BackupPlaylistDto
import com.example.data.backup.BackupSearchDto
import com.example.data.backup.BackupTrackDto
import com.example.data.backup.MusicDriveBackupPayload
import com.example.data.backup.RestoredMusicBackupSummary
import com.example.data.local.HistoryDao
import com.example.data.local.ListeningSessionEntity
import com.example.data.local.ListeningStatsDao
import com.example.data.local.LocalAudioScanner
import com.example.data.local.PlayHistoryEntity
import com.example.data.local.PlaylistDao
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistSongCrossRef
import com.example.data.local.PlaylistWithSongs
import com.example.data.local.SearchHistoryDao
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.SongDao
import com.example.data.local.SongEntity
import com.example.data.lyrics.LyricsRepository
import com.example.data.preferences.AudioQuality
import com.example.data.remote.NewPipeStreamExtractor
import com.example.data.remote.YouTubeArtistClient
import com.example.data.remote.YouTubeImportProgress
import com.example.data.remote.YouTubeMusicClient
import com.example.data.remote.YouTubePlaylistImporter
import com.example.data.spotify.SpotifyImportProgress
import com.example.data.spotify.SpotifyPlaylistImporter
import com.example.domain.model.ArtistDetail
import com.example.domain.model.ArtistItem
import com.example.domain.model.HomeSection
import com.example.domain.model.LyricsState
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import com.example.player.JHMusicDownloadService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class MusicRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val youTubeMusicClient: YouTubeMusicClient,
    private val youTubeArtistClient: YouTubeArtistClient,
    private val streamExtractor: NewPipeStreamExtractor,
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val historyDao: HistoryDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val listeningStatsDao: ListeningStatsDao,
    private val localAudioScanner: LocalAudioScanner,
    private val lyricsRepository: LyricsRepository,
    private val spotifyImporter: SpotifyPlaylistImporter,
    private val youTubePlaylistImporter: YouTubePlaylistImporter,
    private val downloadManager: DownloadManager,
    private val audioCache: Cache,
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        downloadManager.addListener(
            object : DownloadManager.Listener {
                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?,
                ) {
                    val songId = download.request.id
                    when (download.state) {
                        Download.STATE_COMPLETED -> {
                            repoScope.launch { songDao.updateDownloaded(songId, true) }
                        }
                        Download.STATE_REMOVING,
                        Download.STATE_FAILED,
                        -> {
                            repoScope.launch { songDao.updateDownloaded(songId, false) }
                        }
                        else -> Unit
                    }
                }

                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download,
                ) {
                    val songId = download.request.id
                    repoScope.launch { songDao.updateDownloaded(songId, false) }
                }
            },
        )
    }

    // Audio quality preference applied to NewPipe stream extraction
    fun applyAudioQuality(quality: AudioQuality) {
        streamExtractor.setPreferredMaxBitrateKbps(quality.targetMaxKbps)
    }

    // Online YouTube Music
    suspend fun fetchHomeRecommendations(): List<HomeSection> =
        youTubeMusicClient.getHomeRecommendations()

    suspend fun fetchNewReleases(): List<Track> =
        youTubeMusicClient.getNewReleases()

    suspend fun fetchLatestSinhalaReleases(): List<Track> =
        youTubeMusicClient.getLatestSinhalaReleases()

    suspend fun fetchMoodTracks(moodQuery: String): List<Track> =
        youTubeMusicClient.getMoodTracks(moodQuery)

    suspend fun searchOnline(query: String, filter: SearchFilter): List<Track> =
        if (filter == SearchFilter.LYRICS) {
            searchByLyrics(query)
        } else {
            youTubeMusicClient.search(query, filter)
        }

    /**
     * Finds playable tracks from remembered lyrics phrases or hummed/sung speech transcripts
     * by combining LRCLIB lyrics matches with targeted YouTube Music song queries.
     */
    suspend fun searchByLyrics(lyricsQuery: String): List<Track> = withContext(Dispatchers.IO) {
        val clean = lyricsQuery.trim()
        if (clean.isBlank()) return@withContext emptyList()
        coroutineScope {
            val lrcDeferred = async {
                runCatching { lyricsRepository.searchManualCandidates(clean) }
                    .getOrDefault(emptyList())
            }
            val ytDirectDeferred = async {
                runCatching { youTubeMusicClient.search("$clean lyrics song", SearchFilter.ALL) }
                    .getOrDefault(emptyList())
            }

            val candidates = lrcDeferred.await().take(3)
            val candidateTracksDeferred = candidates.map { candidate ->
                async {
                    val q = "${candidate.trackName} ${candidate.artistName}".trim()
                    runCatching { youTubeMusicClient.search(q, SearchFilter.ALL).take(2) }
                        .getOrDefault(emptyList())
                }
            }

            val combined = LinkedHashMap<String, Track>()
            candidateTracksDeferred.awaitAll().flatten().forEach { track ->
                combined.putIfAbsent(track.id, track)
            }
            ytDirectDeferred.await().forEach { track ->
                combined.putIfAbsent(track.id, track)
            }
            combined.values.toList()
        }
    }

    suspend fun searchArtists(query: String): List<ArtistItem> =
        youTubeArtistClient.searchArtists(query)

    suspend fun fetchArtistDetail(artist: ArtistItem): ArtistDetail =
        youTubeArtistClient.getArtistDetail(artist)

    suspend fun getSearchSuggestions(input: String): List<String> =
        youTubeMusicClient.getSearchSuggestions(input)

    suspend fun fetchRelatedTracks(videoId: String): List<Track> =
        youTubeMusicClient.getRelatedTracks(videoId)

    // Search History
    fun observeSearchHistory(): Flow<List<String>> =
        searchHistoryDao.observeRecentSearches().map { list -> list.map { it.query } }

    suspend fun saveSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.isNotBlank()) {
            searchHistoryDao.upsertQuery(SearchHistoryEntity(query = clean))
        }
    }

    suspend fun deleteSearchQuery(query: String) {
        searchHistoryDao.deleteQuery(query)
    }

    suspend fun clearSearchHistory() {
        searchHistoryDao.clearAll()
    }

    // Local MediaStore Audio
    suspend fun scanLocalAudio(): List<Track> = localAudioScanner.scanDeviceAudio()

    // Reactive Room Flows
    fun observeFavorites(): Flow<List<Track>> =
        songDao.observeFavorites().map { list -> list.map { it.toDomain() } }

    fun observeFavoriteIds(): Flow<Set<String>> =
        songDao.observeFavoriteIds().map { it.toSet() }

    fun observeDownloads(): Flow<List<Track>> =
        songDao.observeDownloads().map { list -> list.map { it.toDomain() } }

    fun observeDownloadedIds(): Flow<Set<String>> =
        songDao.observeDownloadedIds().map { it.toSet() }

    fun observeHistory(): Flow<List<Track>> =
        historyDao.observeRecentHistory(50).map { list ->
            list.map { it.song.toDomain() }.distinctBy { it.id }
        }

    fun observePlaylists(): Flow<List<PlaylistWithSongs>> =
        playlistDao.observePlaylistsWithSongs()

    fun observeListeningSessions(): Flow<List<ListeningSessionEntity>> =
        listeningStatsDao.observeAllSessions()

    // Favorites
    suspend fun toggleFavorite(track: Track): Boolean {
        val existing = songDao.getSongById(track.id)
        return if (existing == null) {
            songDao.upsert(SongEntity.fromDomain(track.copy(isFavorite = true)))
            true
        } else {
            val nextFav = !existing.isFavorite
            songDao.updateFavorite(track.id, nextFav)
            nextFav
        }
    }

    suspend fun restoreCloudFavoriteIfMissing(track: Track) {
        val existing = songDao.getSongById(track.id)
        if (existing == null) {
            songDao.upsert(SongEntity.fromDomain(track.copy(isFavorite = true)))
        } else if (!existing.isFavorite) {
            songDao.updateFavorite(track.id, true)
        }
    }

    // Offline Downloads
    suspend fun toggleDownload(track: Track) {
        if (track.isLocal) return
        val existing = songDao.getSongById(track.id)
        if (existing == null) {
            songDao.insertIgnore(SongEntity.fromDomain(track))
        }
        if (existing?.isDownloaded == true) {
            JHMusicDownloadService.removeTrackDownload(context, track.id)
            songDao.updateDownloaded(track.id, false)
        } else {
            JHMusicDownloadService.enqueueTrackDownload(context, track)
        }
    }

    // Audio Cache Inspection & Cleanup
    suspend fun getAudioCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        runCatching { audioCache.cacheSpace }.getOrDefault(0L)
    }

    suspend fun clearNonDownloadedCache(): Long = withContext(Dispatchers.IO) {
        runCatching {
            val downloadedIds = buildSet {
                val cursor = downloadManager.downloadIndex.getDownloads(Download.STATE_COMPLETED)
                cursor.use {
                    while (it.moveToNext()) {
                        add(it.download.request.id)
                    }
                }
            }
            audioCache.keys.toList().forEach { key ->
                if (key !in downloadedIds) {
                    audioCache.removeResource(key)
                }
            }
            audioCache.cacheSpace
        }.getOrDefault(0L)
    }

    // Playlists CRUD
    suspend fun createPlaylist(
        name: String,
        description: String = "",
        coverUrl: String? = null,
        isPublic: Boolean = false,
    ): Long {
        return playlistDao.insertPlaylist(
            PlaylistEntity(
                name = name.trim(),
                description = description.trim(),
                coverUrl = coverUrl,
                isPublic = isPublic,
            ),
        )
    }

    suspend fun renamePlaylist(
        playlistId: Long,
        newName: String,
        newDescription: String,
        isPublic: Boolean,
    ) {
        playlistDao.renamePlaylist(playlistId, newName.trim(), newDescription.trim(), isPublic)
    }

    suspend fun setPlaylistPublic(playlistId: Long, isPublic: Boolean) {
        playlistDao.setPlaylistPublic(playlistId, isPublic)
    }

    suspend fun getPlaylistWithSongsById(playlistId: Long): PlaylistWithSongs? =
        playlistDao.getPlaylistWithSongsById(playlistId)

    suspend fun savePublicPlaylistCopy(
        name: String,
        description: String,
        coverUrl: String?,
        tracks: List<Track>,
    ): Long {
        val playlistId = createPlaylist(
            name = name,
            description = description,
            coverUrl = coverUrl,
            isPublic = false,
        )
        tracks.forEach { track ->
            addTrackToPlaylist(playlistId, track)
        }
        return playlistId
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, track: Track) {
        val existing = songDao.getSongById(track.id)
        if (existing == null) {
            songDao.insertIgnore(SongEntity.fromDomain(track))
        }
        val count = playlistDao.getSongCount(playlistId)
        playlistDao.addSongToPlaylist(
            PlaylistSongCrossRef(
                playlistId = playlistId,
                songId = track.id,
                position = count,
            ),
        )
        if (count == 0 && !track.thumbnailUrl.isNullOrBlank()) {
            playlistDao.updateCover(playlistId, track.thumbnailUrl)
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, songId: String) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    suspend fun clearHistory() {
        historyDao.clearHistory()
    }

    // Google Drive History & Library Backup Export / Restore
    suspend fun isLocalHistoryAndLibraryEmpty(): Boolean = withContext(Dispatchers.IO) {
        val historyCount = historyDao.getHistoryCount()
        val searchCount = searchHistoryDao.getSearchCount()
        val playlistCount = playlistDao.getPlaylistsWithSongsSnapshot().size
        historyCount == 0 && searchCount == 0 && playlistCount == 0
    }

    suspend fun exportMusicBackupPayload(
        includeSearchHistory: Boolean = true,
        includePlaylistsAndFavorites: Boolean = true,
    ): MusicDriveBackupPayload = withContext(Dispatchers.IO) {
        val historySnapshot = historyDao.getRecentHistorySnapshot(limit = 500)
            .filter { !it.song.isLocal }
            .map { entry ->
                BackupHistoryEntryDto(
                    track = entry.song.toBackupDto(),
                    playedAt = entry.history.playedAt,
                )
            }

        val searchesSnapshot = if (includeSearchHistory) {
            searchHistoryDao.getAllSearchesSnapshot().map { s ->
                BackupSearchDto(
                    query = s.query,
                    searchedAt = s.searchedAt,
                )
            }
        } else {
            emptyList()
        }

        val sessionsSnapshot = listeningStatsDao.getAllSessionsSnapshot(limit = 2000).map { s ->
            BackupListeningSessionDto(
                songId = s.songId,
                title = s.title,
                artist = s.artist,
                thumbnailUrl = s.thumbnailUrl,
                listenedMs = s.listenedMs,
                playedAt = s.playedAt,
            )
        }

        val favoritesSnapshot = if (includePlaylistsAndFavorites) {
            songDao.getFavoritesSnapshot()
                .filter { !it.isLocal }
                .map { it.toBackupDto() }
        } else {
            emptyList()
        }

        val playlistsSnapshot = if (includePlaylistsAndFavorites) {
            playlistDao.getPlaylistsWithSongsSnapshot().map { p ->
                BackupPlaylistDto(
                    name = p.playlist.name,
                    description = p.playlist.description,
                    coverUrl = p.playlist.coverUrl,
                    isPublic = p.playlist.isPublic,
                    createdAt = p.playlist.createdAt,
                    tracks = p.songs.filter { !it.isLocal }.map { it.toBackupDto() },
                )
            }
        } else {
            emptyList()
        }

        MusicDriveBackupPayload(
            schemaVersion = 1,
            exportedAtMs = System.currentTimeMillis(),
            historyEntries = historySnapshot,
            favoriteTracks = favoritesSnapshot,
            searchHistory = searchesSnapshot,
            listeningSessions = sessionsSnapshot,
            playlists = playlistsSnapshot,
        )
    }

    suspend fun restoreMusicBackupPayload(
        payload: MusicDriveBackupPayload,
        fileSizeBytes: Long = 0L,
    ): RestoredMusicBackupSummary = withContext(Dispatchers.IO) {
        var historyRestored = 0
        var searchesRestored = 0
        var favoritesRestored = 0
        var playlistsRestored = 0
        var sessionsRestored = 0

        // 1. Restore YouTube-style play history preserving original playedAt timestamps
        val existingHistoryBySong = historyDao.getRecentHistorySnapshot(limit = 1000)
            .associateBy { it.history.songId }
        payload.historyEntries.forEach { entry ->
            if (entry.track.id.isBlank()) return@forEach
            val existingSong = songDao.getSongById(entry.track.id)
            if (existingSong == null) {
                songDao.insertIgnore(entry.track.toSongEntity(isFavoriteOverride = entry.track.isFavorite))
            }
            val existingHist = existingHistoryBySong[entry.track.id]
            if (existingHist == null) {
                historyDao.insertHistory(
                    PlayHistoryEntity(
                        songId = entry.track.id,
                        playedAt = entry.playedAt,
                    ),
                )
                historyRestored++
            } else if (entry.playedAt > existingHist.history.playedAt) {
                historyDao.deleteEntriesForSong(entry.track.id)
                historyDao.insertHistory(
                    PlayHistoryEntity(
                        songId = entry.track.id,
                        playedAt = entry.playedAt,
                    ),
                )
                historyRestored++
            }
        }

        // 2. Restore Favorites (non-destructive merge)
        payload.favoriteTracks.forEach { fav ->
            if (fav.id.isBlank()) return@forEach
            val existing = songDao.getSongById(fav.id)
            if (existing == null) {
                songDao.upsert(fav.toSongEntity(isFavoriteOverride = true))
                favoritesRestored++
            } else if (!existing.isFavorite) {
                songDao.updateFavorite(fav.id, true)
                favoritesRestored++
            }
        }

        // 3. Restore Search History
        val existingSearches = searchHistoryDao.getAllSearchesSnapshot().associateBy { it.query }
        payload.searchHistory.forEach { item ->
            val clean = item.query.trim()
            if (clean.isBlank()) return@forEach
            val existing = existingSearches[clean]
            if (existing == null || item.searchedAt > existing.searchedAt) {
                searchHistoryDao.upsertQuery(
                    SearchHistoryEntity(
                        query = clean,
                        searchedAt = item.searchedAt,
                    ),
                )
                searchesRestored++
            }
        }

        // 4. Restore JH Wrapped Listening Sessions (deduplicated by songId + playedAt)
        val existingSessionKeys = listeningStatsDao.getAllSessionsSnapshot(limit = 3000)
            .mapTo(HashSet()) { "${it.songId}|${it.playedAt}" }
        payload.listeningSessions.forEach { session ->
            val key = "${session.songId}|${session.playedAt}"
            if (session.songId.isNotBlank() && existingSessionKeys.add(key)) {
                listeningStatsDao.insertSession(
                    ListeningSessionEntity(
                        songId = session.songId,
                        title = session.title,
                        artist = session.artist,
                        thumbnailUrl = session.thumbnailUrl,
                        listenedMs = session.listenedMs,
                        playedAt = session.playedAt,
                    ),
                )
                sessionsRestored++
            }
        }

        // 5. Restore Custom Playlists (merge by case-insensitive name to prevent duplicates)
        val existingPlaylistsByName = playlistDao.getPlaylistsWithSongsSnapshot()
            .associateBy { it.playlist.name.trim().lowercase() }
        payload.playlists.forEach { backupPl ->
            val cleanName = backupPl.name.trim()
            if (cleanName.isBlank()) return@forEach
            val existing = existingPlaylistsByName[cleanName.lowercase()]
            val playlistId = if (existing != null) {
                existing.playlist.playlistId
            } else {
                playlistsRestored++
                playlistDao.insertPlaylist(
                    PlaylistEntity(
                        name = cleanName,
                        description = backupPl.description,
                        coverUrl = backupPl.coverUrl,
                        isPublic = backupPl.isPublic,
                        createdAt = if (backupPl.createdAt > 0L) backupPl.createdAt else System.currentTimeMillis(),
                    ),
                )
            }
            var position = playlistDao.getSongCount(playlistId)
            backupPl.tracks.forEach { trackDto ->
                if (trackDto.id.isBlank()) return@forEach
                if (songDao.getSongById(trackDto.id) == null) {
                    songDao.insertIgnore(trackDto.toSongEntity(isFavoriteOverride = trackDto.isFavorite))
                }
                playlistDao.addSongToPlaylist(
                    PlaylistSongCrossRef(
                        playlistId = playlistId,
                        songId = trackDto.id,
                        position = position++,
                    ),
                )
            }
            if (backupPl.coverUrl != null && existing?.playlist?.coverUrl.isNullOrBlank()) {
                playlistDao.updateCover(playlistId, backupPl.coverUrl)
            }
        }

        RestoredMusicBackupSummary(
            historyRestored = historyRestored,
            searchesRestored = searchesRestored,
            favoritesRestored = favoritesRestored,
            playlistsRestored = playlistsRestored,
            sessionsRestored = sessionsRestored,
            fileSizeBytes = fileSizeBytes,
        )
    }

    private fun SongEntity.toBackupDto(): BackupTrackDto = BackupTrackDto(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isFavorite = isFavorite,
        addedAt = addedAt,
    )

    private fun BackupTrackDto.toSongEntity(isFavoriteOverride: Boolean): SongEntity = SongEntity(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isLocal = false,
        localUri = null,
        isFavorite = isFavoriteOverride,
        isDownloaded = false,
        addedAt = if (addedAt > 0L) addedAt else System.currentTimeMillis(),
    )

    // Lyrics
    suspend fun getLyrics(track: Track): LyricsState = lyricsRepository.getLyricsForTrack(track)

    suspend fun loadLocalLrc(trackId: String, uri: Uri): LyricsState =
        lyricsRepository.loadLocalLrcFile(trackId, uri)

    suspend fun searchLyricsManual(query: String): List<com.example.domain.model.LyricsCandidate> =
        lyricsRepository.searchManualCandidates(query)

    suspend fun applyLyricsCandidate(
        track: Track,
        candidate: com.example.domain.model.LyricsCandidate,
    ): LyricsState = lyricsRepository.applyManualCandidate(track, candidate)

    suspend fun saveCustomLyrics(
        track: Track,
        rawText: String,
        shareWithCommunity: Boolean,
    ): com.example.data.lyrics.SaveLyricsOutcome =
        lyricsRepository.saveCustomLyrics(track, rawText, shareWithCommunity)

    fun buildDefaultLyricsQuery(track: Track): String =
        lyricsRepository.buildDefaultSearchQuery(track)

    fun isCloudLyricsSignedIn(): Boolean = lyricsRepository.isCloudLyricsSignedIn()

    // Public Spotify Playlist Import -> Saved as Local Room Playlist
    fun importSpotifyPlaylist(url: String): Flow<SpotifyImportProgress> {
        return spotifyImporter.importPublicPlaylist(url).onEach { progress ->
            if (progress is SpotifyImportProgress.Completed) {
                val playlistId = createPlaylist(
                    name = progress.playlistName,
                    description = "Imported from Spotify (${progress.matchedTracks.size}/${progress.totalRequested} tracks)",
                    coverUrl = progress.coverUrl,
                )
                progress.matchedTracks.forEach { track ->
                    addTrackToPlaylist(playlistId, track)
                }
            }
        }
    }

    // YouTube Music / YouTube Playlist Import -> Collects all full songs & saves into Room Playlist
    fun importYouTubePlaylist(url: String): Flow<YouTubeImportProgress> {
        return youTubePlaylistImporter.importPlaylist(url).onEach { progress ->
            if (progress is YouTubeImportProgress.Completed) {
                val playlistId = createPlaylist(
                    name = progress.playlistName,
                    description = "Imported from YouTube Music (${progress.tracks.size} full songs)",
                    coverUrl = progress.coverUrl,
                )
                progress.tracks.forEach { track ->
                    addTrackToPlaylist(playlistId, track)
                }
            }
        }
    }
}
