package com.example.ui.viewmodel

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.chat.archive.DriveAuthOutcome
import com.example.commute.CommuteAlarmManager
import com.example.commute.CommuteAlarmState
import com.example.data.backup.DriveBackupFrequency
import com.example.data.backup.GoogleDriveMusicBackupManager
import com.example.data.backup.MusicDriveBackupConfig
import com.example.data.backup.RemoteMusicBackupInfo
import com.example.data.backup.formatDriveBackupBytes
import com.example.data.cloud.CloudAppRelease
import com.example.data.cloud.ListeningPresence
import com.example.data.cloud.PublicPlaylist
import com.example.data.local.ListeningSessionEntity
import com.example.data.local.PlaylistWithSongs
import com.example.data.lyrics.LrcParser
import com.example.data.preferences.AppColorPalette
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.AudioQuality
import com.example.data.preferences.SnowfallMode
import com.example.data.preferences.UserPreferences
import com.example.data.remote.YouTubeImportProgress
import com.example.data.repository.MusicRepository
import com.example.data.spotify.SpotifyImportProgress
import com.example.data.update.AppUpdateChecker
import com.example.data.update.UpdateCheckResult
import com.example.domain.model.ArtistDetail
import com.example.domain.model.ArtistItem
import com.example.domain.model.AutoVibePlaylist
import com.example.domain.model.HomeSection
import com.example.domain.model.LyricsCandidate
import com.example.domain.model.LyricsState
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import com.example.domain.vibe.AutoVibePlaylistEngine
import com.example.player.AudioBeatAnalyzer
import com.example.player.AudioBeatState
import com.example.player.AudioEffectsController
import com.example.player.AudioEffectsState
import com.example.player.DualEarbudPlayerManager
import com.example.player.DualEarbudUiState
import com.example.player.EarbudChannelSide
import com.example.player.PlaybackController
import com.example.player.PlaybackUiState
import com.example.player.SongDeduplicator
import com.example.player.SpatialAudioState
import com.example.player.SpatialReverbAudioProcessor
import com.example.security.SecurityIntegrityManager
import com.example.security.SecurityIntegrityReport
import com.example.widget.JHMusicWidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class HomeMood(val label: String, val searchQuery: String?) {
    ALL("All", null),
    NEW_RELEASES("New Releases", null),
    SINHALA("Sinhala", "new sinhala trending songs official audio"),
    CHRISTMAS("Christmas", "cozy christmas hits holiday songs official audio"),
    TAMIL("Tamil", "trending tamil hit songs official audio"),
    HINDI("Hindi", "trending bollywood hindi songs official audio"),
    CHILL("Chill", "chill vibes relax acoustic songs"),
    LOFI("Lo-Fi", "lofi hip hop study beats chill"),
    WORKOUT("Workout", "workout gym motivation hype music"),
    PARTY("Party", "dance party club hits 2026"),
}

@Immutable
data class HomeUiState(
    val isLoading: Boolean = true,
    val selectedMood: HomeMood = HomeMood.ALL,
    val sections: List<HomeSection> = emptyList(),
    val moodTracks: List<Track> = emptyList(),
    val isMoodLoading: Boolean = false,
    val similarSeedTrack: Track? = null,
    val similarTracks: List<Track> = emptyList(),
    val isSimilarLoading: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class SearchUiState(
    val query: String = "",
    val filter: SearchFilter = SearchFilter.ALL,
    val isLoading: Boolean = false,
    val artists: List<ArtistItem> = emptyList(),
    val results: List<Track> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val errorMessage: String? = null,
    val hasSearched: Boolean = false,
)

@Immutable
data class ArtistUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val artist: ArtistItem? = null,
    val detail: ArtistDetail? = null,
    val errorMessage: String? = null,
)

@Immutable
data class LibraryUiState(
    val playlists: List<PlaylistWithSongs> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val downloads: List<Track> = emptyList(),
    val history: List<Track> = emptyList(),
    val localTracks: List<Track> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val downloadedIds: Set<String> = emptySet(),
    val isScanningLocal: Boolean = false,
)

@Immutable
data class MusicDriveBackupUiState(
    val boundUserId: String? = null,
    val config: MusicDriveBackupConfig = MusicDriveBackupConfig(),
    val remoteBackup: RemoteMusicBackupInfo? = null,
    val isBusy: Boolean = false,
    val isAutoRestoring: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingConsentIntent: PendingIntent? = null,
    val showReinstallRestorePrompt: Boolean = false,
)

private enum class PendingMusicDriveAction {
    CONNECT_AND_SYNC,
    BACKUP_NOW,
    RESTORE_NOW,
    DELETE_BACKUP,
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: MusicRepository,
    val playbackController: PlaybackController,
    val audioEffectsController: AudioEffectsController,
    val audioBeatAnalyzer: AudioBeatAnalyzer,
    val spatialReverbAudioProcessor: SpatialReverbAudioProcessor,
    val commuteAlarmManager: CommuteAlarmManager,
    private val preferencesRepository: AppPreferencesRepository,
    private val appUpdateChecker: AppUpdateChecker,
    private val widgetUpdater: JHMusicWidgetUpdater,
    private val securityIntegrityManager: SecurityIntegrityManager,
    private val musicDriveBackupManager: GoogleDriveMusicBackupManager,
    val dualEarbudManager: DualEarbudPlayerManager,
) : ViewModel() {

    private val _securityReport = MutableStateFlow<SecurityIntegrityReport?>(null)
    val securityReport: StateFlow<SecurityIntegrityReport?> = _securityReport.asStateFlow()

    val playbackState: StateFlow<PlaybackUiState> = playbackController.state
    val audioEffectsState: StateFlow<AudioEffectsState> = audioEffectsController.state
    val spatialAudioState: StateFlow<SpatialAudioState> = spatialReverbAudioProcessor.state
    val beatState: StateFlow<AudioBeatState> = audioBeatAnalyzer.beatState
    val commuteAlarmState: StateFlow<CommuteAlarmState> = commuteAlarmManager.state
    val dualEarbudState: StateFlow<DualEarbudUiState> = dualEarbudManager.state

    private val _dualPickerSearchResults = MutableStateFlow<List<Track>>(emptyList())
    val dualPickerSearchResults: StateFlow<List<Track>> = _dualPickerSearchResults.asStateFlow()

    private val _isSearchingDualPicker = MutableStateFlow(false)
    val isSearchingDualPicker: StateFlow<Boolean> = _isSearchingDualPicker.asStateFlow()

    val userPreferences: StateFlow<UserPreferences> = preferencesRepository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UserPreferences(),
        )

    val searchHistory: StateFlow<List<String>> = repository.observeSearchHistory()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    val listeningSessions: StateFlow<List<ListeningSessionEntity>> = repository.observeListeningSessions()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    private val _songFinderResults = MutableStateFlow<List<Track>>(emptyList())
    val songFinderResults: StateFlow<List<Track>> = _songFinderResults.asStateFlow()

    private val _isSearchingSongFinder = MutableStateFlow(false)
    val isSearchingSongFinder: StateFlow<Boolean> = _isSearchingSongFinder.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _artistState = MutableStateFlow(ArtistUiState())
    val artistState: StateFlow<ArtistUiState> = _artistState.asStateFlow()

    private val _localTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _isScanningLocal = MutableStateFlow(false)

    val libraryState: StateFlow<LibraryUiState> = combine(
        repository.observePlaylists(),
        repository.observeFavorites(),
        repository.observeDownloads(),
        repository.observeHistory(),
        repository.observeFavoriteIds(),
        repository.observeDownloadedIds(),
        _localTracks,
        _isScanningLocal,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        LibraryUiState(
            playlists = values[0] as List<PlaylistWithSongs>,
            favorites = values[1] as List<Track>,
            downloads = values[2] as List<Track>,
            history = values[3] as List<Track>,
            favoriteIds = values[4] as Set<String>,
            downloadedIds = values[5] as Set<String>,
            localTracks = values[6] as List<Track>,
            isScanningLocal = values[7] as Boolean,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState(),
    )

    private val _vibeExtraTracks = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    private val _enrichingVibeId = MutableStateFlow<String?>(null)
    val enrichingVibeId: StateFlow<String?> = _enrichingVibeId.asStateFlow()

    val autoVibePlaylists: StateFlow<List<AutoVibePlaylist>> = combine(
        libraryState,
        listeningSessions,
        playbackState,
        _homeState,
        _vibeExtraTracks,
    ) { library, sessions, playback, home, extraFresh ->
        AutoVibePlaylistEngine.buildVibePlaylists(
            history = library.history,
            favorites = library.favorites,
            downloads = library.downloads,
            sessions = sessions,
            currentTrack = playback.currentTrack,
            similarTracks = home.similarTracks,
            extraFreshByVibeId = extraFresh,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    private val _lyricsState = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()

    private val _manualLyricsSearchResults = MutableStateFlow<List<LyricsCandidate>>(emptyList())
    val manualLyricsSearchResults: StateFlow<List<LyricsCandidate>> =
        _manualLyricsSearchResults.asStateFlow()

    private val _isSearchingManualLyrics = MutableStateFlow(false)
    val isSearchingManualLyrics: StateFlow<Boolean> = _isSearchingManualLyrics.asStateFlow()

    private val _isSavingCustomLyrics = MutableStateFlow(false)
    val isSavingCustomLyrics: StateFlow<Boolean> = _isSavingCustomLyrics.asStateFlow()

    private val _spotifyImportProgress = MutableStateFlow<SpotifyImportProgress?>(null)
    val spotifyImportProgress: StateFlow<SpotifyImportProgress?> = _spotifyImportProgress.asStateFlow()

    private val _youtubeImportProgress = MutableStateFlow<YouTubeImportProgress?>(null)
    val youtubeImportProgress: StateFlow<YouTubeImportProgress?> = _youtubeImportProgress.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateState: StateFlow<UpdateCheckResult> = _updateState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private var lastPromptedReleaseKey: String? = null
    private var latestKnownCloudRelease: CloudAppRelease? = null
    private var autoUpdateCheckJob: Job? = null

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _musicDriveBackupState = MutableStateFlow(MusicDriveBackupUiState())
    val musicDriveBackupState: StateFlow<MusicDriveBackupUiState> =
        _musicDriveBackupState.asStateFlow()

    private var driveConfigObserverJob: Job? = null
    private var driveInitialCheckJob: Job? = null
    private var driveAutoBackupDebounceJob: Job? = null
    private var pendingMusicDriveAction: PendingMusicDriveAction? = null

    private var searchJob: Job? = null
    private var latestSearchRequestId: Long = 0L
    private var inFlightSearchKey: String? = null
    private var suggestionJob: Job? = null
    private var artistJob: Job? = null
    private var moodJob: Job? = null
    private var similarTracksJob: Job? = null
    private var lyricsJob: Job? = null
    private var spotifyImportJob: Job? = null
    private var youtubeImportJob: Job? = null

    init {
        loadHomeRecommendations()
        observeRecentHistoryForSuggestions()
        observeCurrentTrackForLyrics()
        observeActiveLyricForWidget()
        observeAudioPreferences()
        viewModelScope.launch {
            _securityReport.value = securityIntegrityManager.ensureAuditCompleted()
        }
        viewModelScope.launch {
            delay(1_200L)
            refreshCacheSize()
        }
        checkUpdatesOnStartup()
    }

    private fun observeActiveLyricForWidget() {
        viewModelScope.launch {
            runCatching {
                combine(playbackState, lyricsState) { pb, lyr ->
                    when (lyr) {
                        is LyricsState.Synced -> {
                            val idx = LrcParser.findActiveLineIndex(lyr.lines, pb.positionMs)
                            lyr.lines.getOrNull(idx)?.text
                        }
                        is LyricsState.Plain -> lyr.text.lineSequence().firstOrNull { it.isNotBlank() }
                        else -> null
                    }
                }.collect { activeLine ->
                    widgetUpdater.updateActiveLyric(activeLine)
                }
            }
        }
    }

    private fun observeRecentHistoryForSuggestions() {
        viewModelScope.launch {
            runCatching {
                repository.observeHistory()
                    .distinctUntilChangedBy { history -> history.firstOrNull { !it.isLocal }?.id }
                    .collect { history ->
                        val seed = history.firstOrNull { !it.isLocal }
                        if (seed == null) {
                            _homeState.update {
                                it.copy(
                                    similarSeedTrack = null,
                                    similarTracks = emptyList(),
                                    isSimilarLoading = false,
                                )
                            }
                        } else {
                            loadSimilarSuggestionsFor(seed)
                            scheduleAutoDriveBackupCheckIfDue()
                        }
                    }
            }
        }
    }

    private fun loadSimilarSuggestionsFor(seed: Track) {
        similarTracksJob?.cancel()
        similarTracksJob = viewModelScope.launch {
            _homeState.update {
                it.copy(
                    similarSeedTrack = seed,
                    isSimilarLoading = true,
                )
            }
            val collected = LinkedHashMap<String, Track>()
            runCatching { repository.fetchRelatedTracks(seed.id) }
                .getOrDefault(emptyList())
                .filter { it.id != seed.id }
                .forEach { collected.putIfAbsent(it.id, it) }

            if (collected.size < 6) {
                val query = "${seed.artist} ${seed.title}".trim()
                runCatching { repository.searchOnline(query, SearchFilter.ALL) }
                    .getOrDefault(emptyList())
                    .filter { it.id != seed.id }
                    .forEach { collected.putIfAbsent(it.id, it) }
            }

            _homeState.update {
                it.copy(
                    similarSeedTrack = seed,
                    similarTracks = collected.values.take(10).toList(),
                    isSimilarLoading = false,
                )
            }
        }
    }

    private fun observeAudioPreferences() {
        viewModelScope.launch {
            runCatching {
                preferencesRepository.preferences.collect { prefs ->
                    repository.applyAudioQuality(prefs.audioQuality)
                }
            }
        }
    }

    private fun checkUpdatesOnStartup() {
        scheduleConsolidatedAutoUpdateCheck(initialDelayMs = 1_800L, allowRetryOnError = true)
    }

    private fun scheduleConsolidatedAutoUpdateCheck(
        initialDelayMs: Long,
        allowRetryOnError: Boolean,
    ) {
        autoUpdateCheckJob?.cancel()
        autoUpdateCheckJob = viewModelScope.launch {
            runCatching {
                if (initialDelayMs > 0L) delay(initialDelayMs)
                val prefs = preferencesRepository.preferences.first()
                val effectiveFeed = prefs.updateFeedUrl.ifBlank { com.example.BuildConfig.UPDATE_FEED_URL }
                if (effectiveFeed.isBlank() && latestKnownCloudRelease == null) return@launch

                var result = appUpdateChecker.checkForUpdate(effectiveFeed, latestKnownCloudRelease)
                if (allowRetryOnError && result is UpdateCheckResult.Error) {
                    delay(5_000L)
                    result = appUpdateChecker.checkForUpdate(effectiveFeed, latestKnownCloudRelease)
                }

                when (result) {
                    is UpdateCheckResult.Available -> {
                        applyResolvedUpdate(
                            incoming = result.info,
                            prefs = prefs,
                            isManualCheck = false,
                        )
                    }
                    is UpdateCheckResult.UpToDate -> {
                        if (_updateState.value !is UpdateCheckResult.Available) {
                            _updateState.value = result
                        }
                    }
                    else -> {
                        if (_updateState.value !is UpdateCheckResult.Available) {
                            _updateState.value = result
                        }
                    }
                }
            }
        }
    }

    private fun applyResolvedUpdate(
        incoming: com.example.data.update.AppUpdateInfo,
        prefs: UserPreferences,
        isManualCheck: Boolean,
    ) {
        if (!incoming.isUpdateAvailable || incoming.downloadUrl.isBlank()) return

        // Never overwrite a newer already-discovered release with an older one from another source
        val existing = (_updateState.value as? UpdateCheckResult.Available)?.info
        if (existing != null && appUpdateChecker.isHigherVersion(existing, incoming)) {
            if (isManualCheck) {
                _showUpdateDialog.value = true
            }
            return
        }

        _updateState.value = UpdateCheckResult.Available(incoming)

        val releaseKey = "${incoming.latestVersionCode}:${incoming.latestVersionName.trim()}"
        if (isManualCheck) {
            lastPromptedReleaseKey = releaseKey
            _showUpdateDialog.value = true
            return
        }

        // Only auto-show the popup ONCE for the single newest release; never re-prompt
        // for a version the user already dismissed or any older version.
        val isNewerThanDismissed = prefs.lastDismissedUpdateVersionCode <= 0 && prefs.lastDismissedUpdateVersionName.isBlank() ||
            appUpdateChecker.isNewerVersion(
                candidateCode = incoming.latestVersionCode,
                candidateName = incoming.latestVersionName,
                baselineCode = prefs.lastDismissedUpdateVersionCode,
                baselineName = prefs.lastDismissedUpdateVersionName,
            )

        if (isNewerThanDismissed && releaseKey != lastPromptedReleaseKey) {
            lastPromptedReleaseKey = releaseKey
            _showUpdateDialog.value = true
        }
    }

    private fun observeCurrentTrackForLyrics() {
        viewModelScope.launch {
            playbackState
                .distinctUntilChangedBy { it.currentTrack?.id }
                .collect { state ->
                    val track = state.currentTrack
                    if (track == null) {
                        _lyricsState.value = LyricsState.Idle
                    } else {
                        fetchLyrics(track)
                    }
                }
        }
    }

    // Home & Mood Chips
    fun loadHomeRecommendations() {
        viewModelScope.launch {
            _homeState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { repository.fetchHomeRecommendations() }
                .onSuccess { sections ->
                    _homeState.update {
                        it.copy(
                            isLoading = false,
                            sections = sections,
                            errorMessage = if (sections.isEmpty()) "No recommendations returned. Try searching directly." else null,
                        )
                    }
                }
                .onFailure { err ->
                    _homeState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to connect to YouTube Music",
                        )
                    }
                }
        }
    }

    fun selectHomeMood(mood: HomeMood) {
        moodJob?.cancel()
        _homeState.update { it.copy(selectedMood = mood) }
        if (mood == HomeMood.ALL) return

        moodJob = viewModelScope.launch {
            _homeState.update { it.copy(isMoodLoading = true) }
            runCatching {
                when (mood) {
                    HomeMood.NEW_RELEASES -> repository.fetchNewReleases()
                    HomeMood.SINHALA -> {
                        val latest = runCatching { repository.fetchLatestSinhalaReleases() }
                            .getOrDefault(emptyList())
                        val trending = mood.searchQuery?.let { q ->
                            runCatching { repository.fetchMoodTracks(q) }.getOrDefault(emptyList())
                        }.orEmpty()
                        val merged = LinkedHashMap<String, Track>()
                        latest.forEach { merged.putIfAbsent(it.id, it) }
                        trending.forEach { merged.putIfAbsent(it.id, it) }
                        merged.values.toList()
                    }
                    else -> {
                        val query = mood.searchQuery ?: return@runCatching emptyList()
                        repository.fetchMoodTracks(query)
                    }
                }
            }
                .onSuccess { tracks ->
                    _homeState.update { it.copy(isMoodLoading = false, moodTracks = tracks) }
                }
                .onFailure {
                    _homeState.update { it.copy(isMoodLoading = false) }
                }
        }
    }

    // Search, Suggestions & Search History
    fun onSearchQueryChanged(newQuery: String) {
        _searchState.update { it.copy(query = newQuery, errorMessage = null) }
        searchJob?.cancel()
        inFlightSearchKey = null
        suggestionJob?.cancel()
        if (newQuery.isBlank()) {
            latestSearchRequestId++
            _searchState.update {
                it.copy(
                    artists = emptyList(),
                    results = emptyList(),
                    suggestions = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    hasSearched = false,
                )
            }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(200L)
            val liveSuggestions = try {
                repository.getSearchSuggestions(newQuery)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            ensureActive()
            if (_searchState.value.query == newQuery) {
                _searchState.update { it.copy(suggestions = liveSuggestions) }
            }
        }
        val filterSnapshot = _searchState.value.filter
        val key = searchKey(newQuery, filterSnapshot)
        val reqId = ++latestSearchRequestId
        inFlightSearchKey = key
        searchJob = viewModelScope.launch {
            delay(450L)
            executeSearch(newQuery, filterSnapshot, saveHistory = false, requestId = reqId)
        }
    }

    fun onSearchFilterSelected(filter: SearchFilter) {
        _searchState.update { it.copy(filter = filter) }
        val query = _searchState.value.query
        if (query.isNotBlank()) {
            searchJob?.cancel()
            val reqId = ++latestSearchRequestId
            inFlightSearchKey = searchKey(query, filter)
            searchJob = viewModelScope.launch {
                executeSearch(query, filter, saveHistory = false, requestId = reqId)
            }
        }
    }

    fun selectSearchSuggestionOrHistory(term: String) {
        _searchState.update { it.copy(query = term, suggestions = emptyList(), errorMessage = null) }
        searchJob?.cancel()
        suggestionJob?.cancel()
        val filterSnapshot = _searchState.value.filter
        val reqId = ++latestSearchRequestId
        inFlightSearchKey = searchKey(term, filterSnapshot)
        searchJob = viewModelScope.launch {
            executeSearch(term, filterSnapshot, saveHistory = true, requestId = reqId)
        }
    }

    fun submitSearchImmediately() {
        val query = _searchState.value.query.trim()
        if (query.isBlank()) return
        val filterSnapshot = _searchState.value.filter
        val key = searchKey(query, filterSnapshot)
        suggestionJob?.cancel()
        _searchState.update { it.copy(suggestions = emptyList(), errorMessage = null) }

        // If the exact same search is already actively loading, let it finish instead of cancelling & restarting!
        if (searchJob?.isActive == true && inFlightSearchKey == key && _searchState.value.isLoading) {
            viewModelScope.launch {
                runCatching { repository.saveSearchQuery(query) }
            }
            return
        }

        searchJob?.cancel()
        val reqId = ++latestSearchRequestId
        inFlightSearchKey = key
        searchJob = viewModelScope.launch {
            executeSearch(query, filterSnapshot, saveHistory = true, requestId = reqId)
        }
    }

    fun deleteSearchHistoryItem(query: String) {
        viewModelScope.launch { repository.deleteSearchQuery(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            repository.clearSearchHistory()
            showMessage("Search history cleared")
        }
    }

    private fun searchKey(query: String, filter: SearchFilter): String =
        "${query.trim().lowercase()}|${filter.name}"

    private suspend fun executeSearch(
        query: String,
        filter: SearchFilter,
        saveHistory: Boolean,
        requestId: Long,
    ) {
        if (requestId != latestSearchRequestId) return
        _searchState.update { it.copy(isLoading = true, errorMessage = null, hasSearched = true) }
        if (saveHistory) {
            try {
                repository.saveSearchQuery(query)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal history write failure
            }
        }

        try {
            var outcome = fetchSearchBatch(query, filter)
            // Single silent fast retry if transient network hiccup returned empty on first try
            if (outcome.first.isEmpty() && outcome.second.isEmpty()) {
                delay(220L)
                if (requestId != latestSearchRequestId) return
                outcome = fetchSearchBatch(query, filter)
            }
            if (requestId != latestSearchRequestId) return
            inFlightSearchKey = null
            _searchState.update {
                it.copy(
                    isLoading = false,
                    artists = outcome.first,
                    results = outcome.second,
                    errorMessage = null,
                )
            }
        } catch (ce: CancellationException) {
            // Never surface coroutine cancellation to the UI
            throw ce
        } catch (firstErr: Throwable) {
            // One silent automatic retry before showing any network error so first search succeeds reliably
            try {
                delay(250L)
                if (requestId != latestSearchRequestId) return
                val retryOutcome = fetchSearchBatch(query, filter)
                if (requestId != latestSearchRequestId) return
                inFlightSearchKey = null
                _searchState.update {
                    it.copy(
                        isLoading = false,
                        artists = retryOutcome.first,
                        results = retryOutcome.second,
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (requestId != latestSearchRequestId) return
                inFlightSearchKey = null
                val friendly = firstErr.message
                    ?.takeUnless { it.contains("cancel", ignoreCase = true) }
                    ?.takeIf { it.isNotBlank() }
                    ?: "Couldn't load results right now. Please check your internet and try again."
                _searchState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = friendly,
                    )
                }
            }
        }
    }

    private suspend fun fetchSearchBatch(
        query: String,
        filter: SearchFilter,
    ): Pair<List<ArtistItem>, List<Track>> = when (filter) {
        SearchFilter.ARTISTS -> coroutineScope {
            val artistsDeferred = async {
                try {
                    repository.searchArtists(query)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val songsDeferred = async {
                try {
                    repository.searchOnline(query, SearchFilter.ALL)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            artistsDeferred.await() to songsDeferred.await()
        }
        SearchFilter.ALL,
        SearchFilter.SONGS,
        -> coroutineScope {
            val artistsDeferred = async {
                try {
                    repository.searchArtists(query).take(3)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val songsDeferred = async {
                repository.searchOnline(query, filter)
            }
            artistsDeferred.await() to songsDeferred.await()
        }
        else -> {
            emptyList<ArtistItem>() to repository.searchOnline(query, filter)
        }
    }

    // Artist Profile & Songs Browser
    fun openArtist(artist: ArtistItem) {
        artistJob?.cancel()
        _artistState.value = ArtistUiState(
            isOpen = true,
            isLoading = true,
            artist = artist,
            detail = null,
            errorMessage = null,
        )
        artistJob = viewModelScope.launch {
            try {
                val detail = repository.fetchArtistDetail(artist)
                ensureActive()
                _artistState.update {
                    it.copy(
                        isLoading = false,
                        artist = detail.artist,
                        detail = detail,
                        errorMessage = if (detail.allSongs.isEmpty()) "No songs found for ${detail.artist.name}" else null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                _artistState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message
                            ?.takeUnless { it.contains("cancel", ignoreCase = true) }
                            ?: "Could not load artist songs",
                    )
                }
            }
        }
    }

    fun openArtistByName(artistName: String, thumbnailUrl: String? = null) {
        val cleanName = artistName
            .split(Regex("\\s*(?:,|&|feat\\.?|ft\\.?|x|•|·)\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
            .ifBlank { artistName.trim() }
        if (cleanName.isBlank() || cleanName.equals("Unknown Artist", ignoreCase = true)) {
            showMessage("Artist info not available for this track")
            return
        }
        openArtist(
            ArtistItem(
                browseId = "",
                name = cleanName,
                thumbnailUrl = thumbnailUrl,
            ),
        )
    }

    fun closeArtist() {
        artistJob?.cancel()
        _artistState.value = ArtistUiState()
    }

    // Playback Actions
    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        dualEarbudManager.pauseAll()
        playbackController.playTrack(track, queue)
    }

    fun playNext(track: Track) {
        playbackController.playNext(track)
        showMessage("Playing \"${track.title}\" next")
    }

    fun playTrackWithRadio(track: Track) {
        dualEarbudManager.pauseAll()
        playbackController.playTrack(track, listOf(track))
        if (!track.isLocal) {
            viewModelScope.launch {
                runCatching { repository.fetchRelatedTracks(track.id) }
                    .onSuccess { related ->
                        val liveExisting = (listOf(track) + playbackState.value.queue).distinctBy { it.id }
                        val uniqueRelated = SongDeduplicator.filterUniqueCandidates(
                            candidates = related,
                            existing = liveExisting,
                        )
                        uniqueRelated.take(12).forEach { playbackController.addToQueue(it) }
                    }
            }
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        dualEarbudManager.pauseAll()
        playbackController.playQueue(tracks, startIndex)
    }

    // Split Earbud / Neckband Dual Song Actions
    fun sendTrackToDualEarbud(side: EarbudChannelSide, track: Track) {
        dualEarbudManager.loadTrack(side = side, track = track, autoPlay = true)
        val sideLabel = if (side == EarbudChannelSide.LEFT) "Left Earbud (L)" else "Right Earbud (R)"
        showMessage("Playing \"${track.title}\" in $sideLabel")
    }

    fun searchForDualEarbudPicker(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) {
            _dualPickerSearchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isSearchingDualPicker.value = true
            _dualPickerSearchResults.value = runCatching {
                repository.searchOnline(clean, SearchFilter.SONGS)
            }.getOrDefault(emptyList())
            _isSearchingDualPicker.value = false
        }
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
        showMessage("Added \"${track.title}\" to Up Next")
    }

    // Settings & Preferences
    fun setAutoplayEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoplayEnabled(enabled) }
    }

    fun refreshAutoplayQueue(force: Boolean = false) {
        playbackController.refreshAutoplayQueue(force)
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setCrossfadeSeconds(seconds)
            showMessage(
                if (seconds == 0) "Crossfade turned off"
                else "Smooth Crossfade set to ${seconds}s",
            )
        }
    }

    fun setGaplessPlaybackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setGaplessPlaybackEnabled(enabled)
            showMessage(if (enabled) "Gapless playback enabled" else "Gapless playback disabled")
        }
    }

    fun setShakeToSkipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShakeToSkipEnabled(enabled)
            showMessage(
                if (enabled) "Shake to Skip ON — shake phone while playing to skip"
                else "Shake to Skip OFF",
            )
        }
    }

    fun setShakeSensitivity(level: Int) {
        viewModelScope.launch {
            preferencesRepository.setShakeSensitivity(level)
            val label = when (level) {
                1 -> "Gentle"
                3 -> "Firm"
                else -> "Normal"
            }
            showMessage("Shake sensitivity: $label")
        }
    }

    fun searchSongFinderByLyrics(lyricsQuery: String) {
        val clean = lyricsQuery.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            _isSearchingSongFinder.value = true
            val tracks = runCatching { repository.searchByLyrics(clean) }
                .getOrDefault(emptyList())
            _songFinderResults.value = tracks
            _isSearchingSongFinder.value = false
        }
    }

    fun clearSongFinderResults() {
        _songFinderResults.value = emptyList()
        _isSearchingSongFinder.value = false
    }

    fun setGlassUiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setGlassUiEnabled(enabled)
            showMessage(if (enabled) "Apple Liquid Glass UI enabled" else "Standard dark UI restored")
        }
    }

    fun setColorPalette(palette: AppColorPalette) {
        viewModelScope.launch {
            preferencesRepository.setColorPalette(palette)
            showMessage("Color palette changed to ${palette.label}")
        }
    }

    fun setSnowfallEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSnowfallEnabled(enabled)
            showMessage(if (enabled) "Fireworks effect enabled" else "Fireworks effect turned off")
        }
    }

    fun setSnowfallMode(mode: SnowfallMode) {
        viewModelScope.launch {
            preferencesRepository.setSnowfallMode(mode)
            showMessage("Fireworks schedule: ${mode.label}")
        }
    }

    fun setSnowfallIntervalSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setSnowfallIntervalSeconds(seconds)
            val label = if (seconds >= 60 && seconds % 60 == 0) {
                "${seconds / 60} min"
            } else {
                "${seconds}s"
            }
            showMessage("Fireworks repeat gap set to $label")
        }
    }

    fun setSnowfallScale(scale: Float) {
        viewModelScope.launch {
            preferencesRepository.setSnowfallScale(scale)
        }
    }

    fun setAppWideScreenProtection(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAppWideScreenProtection(enabled)
            showMessage(
                if (enabled) "App-wide screenshot protection (FLAG_SECURE) enabled"
                else "App-wide screenshot block off (Private Chat stays protected)",
            )
        }
    }

    fun setShareListeningActivity(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShareListeningActivity(enabled)
            showMessage(
                if (enabled) {
                    "Friends can now see what you're listening to"
                } else {
                    "Live listening activity hidden from friends"
                },
            )
        }
    }

    fun playFriendListeningTrack(presence: ListeningPresence) {
        val directTrack = presence.toDomainTrackOrNull()
        if (directTrack != null) {
            playTrackWithRadio(directTrack)
            showMessage("Playing ${presence.displayName}'s song: ${directTrack.title}")
            return
        }
        val query = "${presence.trackTitle} ${presence.trackArtist}".trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            showMessage("Finding \"${presence.trackTitle}\"…")
            val match = runCatching { repository.searchOnline(query, SearchFilter.ALL) }
                .getOrDefault(emptyList())
                .firstOrNull()
            if (match != null) {
                playTrackWithRadio(match)
            } else {
                showMessage("Could not find \"${presence.trackTitle}\" online")
            }
        }
    }

    fun setAudioQuality(quality: AudioQuality) {
        viewModelScope.launch {
            preferencesRepository.setAudioQuality(quality)
            showMessage("Audio quality set to ${quality.label}")
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        audioEffectsController.setEnabled(enabled)
        viewModelScope.launch { preferencesRepository.setEqualizerEnabled(enabled) }
    }

    fun applyEqualizerPreset(preset: String) {
        audioEffectsController.applyPreset(preset)
        viewModelScope.launch { preferencesRepository.setEqualizerPreset(preset) }
    }

    fun setEqualizerBand(bandIndex: Int, levelMb: Int) {
        audioEffectsController.setBandLevel(bandIndex, levelMb)
    }

    fun setBassBoost(strength: Int) {
        audioEffectsController.setBassBoostStrength(strength)
        viewModelScope.launch { preferencesRepository.setBassBoostStrength(strength) }
    }

    // Slowed + Reverb & 8D Spatial Audio Controls
    fun toggleSlowedReverb(enabled: Boolean) {
        spatialReverbAudioProcessor.setSlowedReverbEnabled(enabled)
        if (enabled) {
            val speed = spatialAudioState.value.slowedSpeed
            playbackController.setPlaybackParameters(speed = speed, pitch = speed)
            showMessage("Slowed + Reverb ON (${"%.2f".format(speed)}x)")
        } else {
            playbackController.setPlaybackParameters(speed = 1.0f, pitch = 1.0f)
            showMessage("Slowed + Reverb OFF")
        }
    }

    fun setSlowedSpeed(speed: Float) {
        spatialReverbAudioProcessor.setSlowedSpeed(speed)
        if (spatialAudioState.value.slowedReverbEnabled) {
            playbackController.setPlaybackParameters(speed = speed, pitch = speed)
        }
    }

    fun setReverbAmount(amount: Float) {
        spatialReverbAudioProcessor.setReverbAmount(amount)
    }

    fun toggleAudio8d(enabled: Boolean) {
        spatialReverbAudioProcessor.setAudio8dEnabled(enabled)
        showMessage(
            if (enabled) "8D Spatial Audio ON — Best with headphones" else "8D Spatial Audio OFF",
        )
    }

    fun setAudio8dSpeed(speedHz: Float) {
        spatialReverbAudioProcessor.setAudio8dSpeedHz(speedHz)
    }

    fun setNormalPlaybackSpeed(speed: Float) {
        if (spatialAudioState.value.slowedReverbEnabled) {
            spatialReverbAudioProcessor.setSlowedReverbEnabled(false)
        }
        playbackController.setPlaybackSpeed(speed)
    }

    // Cache Management
    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheSizeBytes.value = repository.getAudioCacheSizeBytes()
        }
    }

    fun clearAudioCache() {
        viewModelScope.launch {
            val remaining = repository.clearNonDownloadedCache()
            _cacheSizeBytes.value = remaining
            showMessage("Cleared streaming cache (offline downloads kept)")
        }
    }

    // In-App Update Checker (Firestore Live Broadcast + GitHub/Website Feeds)
    fun onCloudReleaseReceived(cloudRelease: CloudAppRelease?) {
        if (cloudRelease == null) return
        val prev = latestKnownCloudRelease
        latestKnownCloudRelease = cloudRelease
        if (prev != null &&
            prev.latestVersionCode == cloudRelease.latestVersionCode &&
            prev.latestVersionName == cloudRelease.latestVersionName
        ) {
            return
        }
        // Coalesce with all update feeds instead of firing a separate popup for a potentially stale broadcast
        val info = appUpdateChecker.evaluateCloudRelease(cloudRelease) ?: return
        if (info.isUpdateAvailable && info.downloadUrl.isNotBlank()) {
            scheduleConsolidatedAutoUpdateCheck(initialDelayMs = 400L, allowRetryOnError = false)
        }
    }

    fun checkForUpdatesNow(cloudRelease: CloudAppRelease? = null) {
        if (cloudRelease != null) {
            latestKnownCloudRelease = cloudRelease
        }
        autoUpdateCheckJob?.cancel()
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val targetUrl = prefs.updateFeedUrl
                .ifBlank { com.example.BuildConfig.UPDATE_FEED_URL }
            _updateState.value = UpdateCheckResult.Checking
            val result = appUpdateChecker.checkForUpdate(targetUrl, cloudRelease ?: latestKnownCloudRelease)
            when (result) {
                is UpdateCheckResult.Available -> {
                    applyResolvedUpdate(
                        incoming = result.info,
                        prefs = prefs,
                        isManualCheck = true,
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateState.value = result
                    showMessage("JH Music v${result.currentVersionName} is up to date")
                }
                is UpdateCheckResult.Error -> {
                    _updateState.value = result
                    showMessage(result.message)
                }
                else -> _updateState.value = result
            }
        }
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
        val dismissedInfo = (_updateState.value as? UpdateCheckResult.Available)?.info ?: return
        lastPromptedReleaseKey = "${dismissedInfo.latestVersionCode}:${dismissedInfo.latestVersionName.trim()}"
        viewModelScope.launch {
            runCatching {
                preferencesRepository.setLastDismissedUpdate(
                    versionCode = dismissedInfo.latestVersionCode,
                    versionName = dismissedInfo.latestVersionName,
                )
            }
        }
    }

    // Favorites & Offline Downloads
    fun toggleFavorite(track: Track, onToggled: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val isNowFav = repository.toggleFavorite(track)
            onToggled?.invoke(isNowFav)
            showMessage(if (isNowFav) "Saved to Favorites" else "Removed from Favorites")
        }
    }

    fun restoreCloudFavorites(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            tracks.forEach { track ->
                repository.restoreCloudFavoriteIfMissing(track)
            }
        }
    }

    fun toggleDownload(track: Track) {
        if (track.isLocal) {
            showMessage("Local device track is already available offline")
            return
        }
        viewModelScope.launch {
            val wasDownloaded = libraryState.value.downloadedIds.contains(track.id)
            repository.toggleDownload(track)
            showMessage(
                if (wasDownloaded) {
                    "Removed offline download"
                } else {
                    "Downloading \"${track.title}\" for offline playback…"
                },
            )
        }
    }

    // Local MediaStore Audio
    fun scanLocalAudio() {
        viewModelScope.launch {
            _isScanningLocal.value = true
            val scanned = repository.scanLocalAudio()
            _localTracks.value = scanned
            _isScanningLocal.value = false
        }
    }

    // Playlist Management
    fun createPlaylist(
        name: String,
        description: String,
        isPublic: Boolean = false,
        onCreated: ((PlaylistWithSongs) -> Unit)? = null,
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createPlaylist(name, description, isPublic = isPublic)
            val created = repository.getPlaylistWithSongsById(id)
            if (created != null) {
                onCreated?.invoke(created)
            }
            showMessage(
                if (isPublic) "Created public playlist \"$name\"" else "Created playlist \"$name\"",
            )
        }
    }

    fun renamePlaylist(
        playlistId: Long,
        name: String,
        description: String,
        isPublic: Boolean = false,
        onUpdated: ((PlaylistWithSongs) -> Unit)? = null,
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, name, description, isPublic)
            val updated = repository.getPlaylistWithSongsById(playlistId)
            if (updated != null) {
                onUpdated?.invoke(updated)
            }
            showMessage("Updated playlist \"$name\"")
        }
    }

    fun setPlaylistPublic(
        playlistId: Long,
        isPublic: Boolean,
        onUpdated: ((PlaylistWithSongs) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            repository.setPlaylistPublic(playlistId, isPublic)
            val updated = repository.getPlaylistWithSongsById(playlistId)
            if (updated != null) {
                onUpdated?.invoke(updated)
            }
            showMessage(
                if (isPublic) "Playlist is now Public — anyone on JH Music can listen" else "Playlist switched to Private",
            )
        }
    }

    fun savePublicPlaylistToLibrary(publicPlaylist: PublicPlaylist) {
        val tracks = publicPlaylist.toDomainTracks()
        viewModelScope.launch {
            repository.savePublicPlaylistCopy(
                name = publicPlaylist.name,
                description = buildString {
                    if (!publicPlaylist.description.isNullOrBlank()) {
                        append(publicPlaylist.description)
                        append(" • ")
                    }
                    append("Saved from ${publicPlaylist.creatorName}")
                },
                coverUrl = publicPlaylist.effectiveCoverUrl(),
                tracks = tracks,
            )
            showMessage("Saved \"${publicPlaylist.name}\" (${tracks.size} songs) to your Library")
        }
    }

    fun saveGroupJamAsPlaylist(roomName: String, hostName: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val safeName = roomName.trim().ifBlank { "Group Jam" }
        val playlistName = "$safeName (Jam)"
        viewModelScope.launch {
            repository.savePublicPlaylistCopy(
                name = playlistName,
                description = "Collaborative Group Jam hosted by $hostName",
                coverUrl = tracks.firstOrNull()?.thumbnailUrl,
                tracks = tracks,
            )
            showMessage("Saved \"$playlistName\" (${tracks.size} songs) to your Library")
        }
    }

    fun playVibeMix(vibeMix: AutoVibePlaylist, shuffle: Boolean = false) {
        val queue = vibeMix.domainTracks
        if (queue.isEmpty()) return
        val playList = if (shuffle) queue.shuffled() else queue
        playbackController.playQueue(playList, startIndex = 0)
        showMessage(
            if (shuffle) "Shuffling ${vibeMix.title}" else "Playing ${vibeMix.title}",
        )
    }

    fun enrichVibeMixWithFreshTracks(vibeMix: AutoVibePlaylist) {
        if (_enrichingVibeId.value == vibeMix.id) return
        viewModelScope.launch {
            _enrichingVibeId.value = vibeMix.id
            try {
                val seedTrack = vibeMix.domainTracks.firstOrNull { !it.isLocal }
                val fetched = buildList<Track> {
                    if (seedTrack != null) {
                        val similar = try {
                            repository.fetchRelatedTracks(seedTrack.id)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            emptyList()
                        }
                        addAll(similar)
                    }
                    if (size < 8) {
                        val searched = try {
                            repository.searchOnline(vibeMix.discoveryQuery, SearchFilter.SONGS)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            emptyList()
                        }
                        addAll(searched)
                    }
                }.distinctBy { it.id }

                if (fetched.isNotEmpty()) {
                    _vibeExtraTracks.update { current ->
                        val existing = current[vibeMix.id].orEmpty()
                        current + (vibeMix.id to (existing + fetched).distinctBy { it.id }.take(15))
                    }
                    showMessage("Blended fresh ${vibeMix.title} tracks with your favorites")
                } else {
                    showMessage("No extra tracks found for this vibe right now")
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (_enrichingVibeId.value == vibeMix.id) {
                    _enrichingVibeId.value = null
                }
            }
        }
    }

    fun saveVibeMixAsPlaylist(vibeMix: AutoVibePlaylist) {
        val tracks = vibeMix.domainTracks
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            repository.savePublicPlaylistCopy(
                name = vibeMix.title,
                description = "${vibeMix.subtitle} • Auto Vibe Mix",
                coverUrl = vibeMix.coverArtUrls.firstOrNull(),
                tracks = tracks,
            )
            showMessage("Saved \"${vibeMix.title}\" (${tracks.size} songs) to your Library")
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
            showMessage("Deleted playlist")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlistId, track)
            showMessage("Added to \"$playlistName\"")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, songId: String) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, songId)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            showMessage("Play history cleared")
        }
    }

    // Lyrics
    fun fetchLyrics(track: Track) {
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _lyricsState.value = LyricsState.Loading
            _lyricsState.value = runCatching { repository.getLyrics(track) }
                .getOrElse { LyricsState.NotFound("Couldn't load lyrics right now.") }
        }
    }

    fun importLocalLrc(uri: Uri) {
        val currentTrack = playbackState.value.currentTrack ?: return
        viewModelScope.launch {
            _lyricsState.value = LyricsState.Loading
            val state = repository.loadLocalLrc(currentTrack.id, uri)
            _lyricsState.value = state
            if (state is LyricsState.Synced || state is LyricsState.Plain) {
                showMessage("Loaded & saved local .lrc lyrics")
            }
        }
    }

    fun buildDefaultLyricsQuery(track: Track): String = repository.buildDefaultLyricsQuery(track)

    fun isCloudLyricsSignedIn(): Boolean = repository.isCloudLyricsSignedIn()

    fun clearManualLyricsResults() {
        _manualLyricsSearchResults.value = emptyList()
        _isSearchingManualLyrics.value = false
    }

    fun searchLyricsManual(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            _manualLyricsSearchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isSearchingManualLyrics.value = true
            val results = runCatching { repository.searchLyricsManual(trimmed) }
                .getOrDefault(emptyList())
            _manualLyricsSearchResults.value = results
            _isSearchingManualLyrics.value = false
        }
    }

    fun applyLyricsCandidate(candidate: LyricsCandidate) {
        val currentTrack = playbackState.value.currentTrack ?: return
        viewModelScope.launch {
            _lyricsState.value = LyricsState.Loading
            val state = repository.applyLyricsCandidate(currentTrack, candidate)
            _lyricsState.value = state
            showMessage("Matched lyrics: ${candidate.trackName}")
        }
    }

    fun saveCustomLyrics(
        rawText: String,
        shareWithCommunity: Boolean,
        onFinished: () -> Unit = {},
    ) {
        val currentTrack = playbackState.value.currentTrack ?: return
        viewModelScope.launch {
            _isSavingCustomLyrics.value = true
            val outcome = repository.saveCustomLyrics(
                track = currentTrack,
                rawText = rawText,
                shareWithCommunity = shareWithCommunity,
            )
            _lyricsState.value = outcome.lyricsState
            _isSavingCustomLyrics.value = false
            showMessage(outcome.message)
            onFinished()
        }
    }

    // Spotify Public Playlist Importer
    fun startSpotifyImport(url: String) {
        spotifyImportJob?.cancel()
        spotifyImportJob = viewModelScope.launch {
            repository.importSpotifyPlaylist(url).collect { progress ->
                _spotifyImportProgress.value = progress
                if (progress is SpotifyImportProgress.Completed) {
                    showMessage("Imported \"${progress.playlistName}\" (${progress.matchedTracks.size} tracks)")
                }
            }
        }
    }

    fun dismissSpotifyImport() {
        spotifyImportJob?.cancel()
        _spotifyImportProgress.value = null
    }

    // YouTube Music Playlist Importer (Collects all full songs into a local playlist)
    fun startYouTubeImport(url: String) {
        youtubeImportJob?.cancel()
        youtubeImportJob = viewModelScope.launch {
            repository.importYouTubePlaylist(url).collect { progress ->
                _youtubeImportProgress.value = progress
                if (progress is YouTubeImportProgress.Completed) {
                    showMessage("Imported \"${progress.playlistName}\" (${progress.tracks.size} full songs)")
                }
            }
        }
    }

    fun dismissYouTubeImport() {
        youtubeImportJob?.cancel()
        _youtubeImportProgress.value = null
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showUserMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    suspend fun getOrCreateDeviceSessionId(): String =
        preferencesRepository.getOrCreateDeviceSessionId()

    // =========================================================================
    // Google Drive History & Library Auto-Backup + Reinstall Restore (WhatsApp-style)
    // =========================================================================

    fun bindGoogleUserForDriveBackup(uid: String?) {
        if (_musicDriveBackupState.value.boundUserId == uid && uid != null && driveConfigObserverJob?.isActive == true) {
            return
        }
        driveConfigObserverJob?.cancel()
        driveInitialCheckJob?.cancel()
        driveAutoBackupDebounceJob?.cancel()
        pendingMusicDriveAction = null

        if (uid.isNullOrBlank()) {
            _musicDriveBackupState.value = MusicDriveBackupUiState()
            return
        }

        _musicDriveBackupState.value = MusicDriveBackupUiState(boundUserId = uid)

        driveConfigObserverJob = viewModelScope.launch {
            musicDriveBackupManager.observeConfig(uid).collect { cfg ->
                _musicDriveBackupState.update { it.copy(config = cfg) }
            }
        }

        driveInitialCheckJob = viewModelScope.launch {
            // Stagger slightly so app startup stays completely lag-free
            delay(1_800L)
            runInitialReinstallRestoreAndAutoBackup(uid)
        }
    }

    private suspend fun runInitialReinstallRestoreAndAutoBackup(uid: String) {
        runCatching {
            val config = musicDriveBackupManager.getConfig(uid)

            // 1. Auto-connect Google Cloud Backup & inspect remote snapshot on sign-in / reinstall
            val auth = musicDriveBackupManager.requestDriveAuthorization()
            if (auth is DriveAuthOutcome.Authorized) {
                val inspect = musicDriveBackupManager.inspectRemoteBackup(auth.accessToken, uid)
                val remote = inspect.getOrNull()
                if (remote != null) {
                    _musicDriveBackupState.update { it.copy(remoteBackup = remote) }
                }

                if (!config.hasCompletedInitialRestoreCheck) {
                    if (remote != null) {
                        // Non-destructive merge restore on first sign-in (works for both fresh reinstalls
                        // and linking a 2nd device even if songs were played in Guest Mode first).
                        _musicDriveBackupState.update {
                            it.copy(
                                isBusy = true,
                                isAutoRestoring = true,
                                remoteBackup = remote,
                                statusMessage = "Syncing your history & library from Google Cloud…",
                                errorMessage = null,
                            )
                        }
                        performRestoreWithToken(auth.accessToken, uid, isAutoReinstallRestore = true)
                    }
                    musicDriveBackupManager.markInitialRestoreChecked(uid)
                }
            }

            // 2. Scheduled WhatsApp-style auto-backup check
            maybeRunScheduledAutoBackup(explicitUid = uid)
        }.onFailure {
            _musicDriveBackupState.update { it.copy(isBusy = false, isAutoRestoring = false) }
        }
    }

    fun scheduleAutoDriveBackupCheckIfDue() {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        val cfg = _musicDriveBackupState.value.config
        if (!musicDriveBackupManager.isEligibleForAutoBackupNow(cfg)) return
        driveAutoBackupDebounceJob?.cancel()
        driveAutoBackupDebounceJob = viewModelScope.launch {
            delay(6_000L)
            maybeRunScheduledAutoBackup(explicitUid = uid)
        }
    }

    fun maybeRunScheduledAutoBackup(explicitUid: String? = null) {
        val uid = explicitUid ?: _musicDriveBackupState.value.boundUserId ?: return
        if (_musicDriveBackupState.value.isBusy) return
        viewModelScope.launch {
            runCatching {
                val cfg = musicDriveBackupManager.getConfig(uid)
                if (!musicDriveBackupManager.isEligibleForAutoBackupNow(cfg)) return@launch

                val payload = repository.exportMusicBackupPayload(
                    includeSearchHistory = cfg.includeSearchHistory,
                    includePlaylistsAndFavorites = cfg.includePlaylistsAndFavorites,
                )
                if (!payload.hasAnyData()) return@launch

                when (val auth = musicDriveBackupManager.requestDriveAuthorization()) {
                    is DriveAuthOutcome.Authorized -> {
                        _musicDriveBackupState.update {
                            it.copy(
                                isBusy = true,
                                statusMessage = "Auto-backing up history to Google Cloud…",
                                errorMessage = null,
                            )
                        }
                        val uploadResult = musicDriveBackupManager.uploadMusicBackup(
                            accessToken = auth.accessToken,
                            ownerUid = uid,
                            payload = payload,
                        )
                        uploadResult.fold(
                            onSuccess = { info ->
                                _musicDriveBackupState.update {
                                    it.copy(
                                        isBusy = false,
                                        remoteBackup = info,
                                        statusMessage = "Auto-backed up to Google Cloud (${formatDriveBackupBytes(info.sizeBytes)})",
                                        errorMessage = null,
                                    )
                                }
                            },
                            onFailure = {
                                _musicDriveBackupState.update {
                                    it.copy(isBusy = false, statusMessage = null)
                                }
                            },
                        )
                    }
                    else -> Unit
                }
            }.onFailure {
                _musicDriveBackupState.update { it.copy(isBusy = false, statusMessage = null) }
            }
        }
    }

    fun connectMusicDriveBackup() {
        val uid = _musicDriveBackupState.value.boundUserId
        if (uid.isNullOrBlank()) {
            showUserMessage("Sign in with Google first to connect Cloud Backup")
            return
        }
        startMusicDriveAuthorizedAction(PendingMusicDriveAction.CONNECT_AND_SYNC, uid)
    }

    fun backupMusicToDriveNow() {
        val uid = _musicDriveBackupState.value.boundUserId
        if (uid.isNullOrBlank()) {
            showUserMessage("Sign in with Google first to back up to Google Cloud")
            return
        }
        startMusicDriveAuthorizedAction(PendingMusicDriveAction.BACKUP_NOW, uid)
    }

    fun restoreMusicFromDriveNow() {
        val uid = _musicDriveBackupState.value.boundUserId
        if (uid.isNullOrBlank()) {
            showUserMessage("Sign in with Google first to restore from Google Cloud")
            return
        }
        startMusicDriveAuthorizedAction(PendingMusicDriveAction.RESTORE_NOW, uid)
    }

    fun deleteMusicDriveBackup() {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        startMusicDriveAuthorizedAction(PendingMusicDriveAction.DELETE_BACKUP, uid)
    }

    fun confirmReinstallRestoreFromPrompt() {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        _musicDriveBackupState.update { it.copy(showReinstallRestorePrompt = false) }
        viewModelScope.launch {
            musicDriveBackupManager.markInitialRestoreChecked(uid)
        }
        startMusicDriveAuthorizedAction(PendingMusicDriveAction.RESTORE_NOW, uid)
    }

    fun dismissReinstallRestorePrompt() {
        val uid = _musicDriveBackupState.value.boundUserId
        _musicDriveBackupState.update { it.copy(showReinstallRestorePrompt = false) }
        if (!uid.isNullOrBlank()) {
            viewModelScope.launch {
                musicDriveBackupManager.markInitialRestoreChecked(uid)
            }
        }
    }

    fun setDriveBackupFrequency(frequency: DriveBackupFrequency) {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        viewModelScope.launch {
            musicDriveBackupManager.setFrequency(uid, frequency)
            if (frequency.isAutomatic) {
                maybeRunScheduledAutoBackup(uid)
            }
        }
    }

    fun setDriveBackupWifiOnly(wifiOnly: Boolean) {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        viewModelScope.launch {
            musicDriveBackupManager.setWifiOnly(uid, wifiOnly)
        }
    }

    fun setDriveIncludeSearchHistory(enabled: Boolean) {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        viewModelScope.launch {
            musicDriveBackupManager.setIncludeSearchHistory(uid, enabled)
        }
    }

    fun setDriveIncludePlaylistsAndFavorites(enabled: Boolean) {
        val uid = _musicDriveBackupState.value.boundUserId ?: return
        viewModelScope.launch {
            musicDriveBackupManager.setIncludePlaylistsAndFavorites(uid, enabled)
        }
    }

    fun onMusicDriveConsentLaunched() {
        _musicDriveBackupState.update { it.copy(pendingConsentIntent = null) }
    }

    fun onMusicDriveConsentResult(data: Intent?) {
        val action = pendingMusicDriveAction ?: return
        pendingMusicDriveAction = null
        val uid = _musicDriveBackupState.value.boundUserId ?: return

        val tokenResult = musicDriveBackupManager.extractAccessTokenFromConsentResult(data)
        tokenResult.fold(
            onSuccess = { token ->
                viewModelScope.launch {
                    executeMusicDriveActionWithToken(action, token, uid)
                }
            },
            onFailure = { err ->
                _musicDriveBackupState.update {
                    it.copy(
                        isBusy = false,
                        isAutoRestoring = false,
                        statusMessage = null,
                        errorMessage = err.localizedMessage ?: "Cloud backup sign-in was cancelled.",
                    )
                }
            },
        )
    }

    private fun startMusicDriveAuthorizedAction(
        action: PendingMusicDriveAction,
        uid: String,
    ) {
        if (_musicDriveBackupState.value.isBusy) return
        viewModelScope.launch {
            _musicDriveBackupState.update {
                it.copy(
                    isBusy = true,
                    statusMessage = "Connecting to Google Cloud…",
                    errorMessage = null,
                )
            }
            when (val outcome = musicDriveBackupManager.requestDriveAuthorization()) {
                is DriveAuthOutcome.Authorized -> {
                    executeMusicDriveActionWithToken(action, outcome.accessToken, uid)
                }
                is DriveAuthOutcome.NeedsUserConsent -> {
                    pendingMusicDriveAction = action
                    _musicDriveBackupState.update {
                        it.copy(
                            isBusy = true,
                            statusMessage = "Approve Cloud Backup access…",
                            pendingConsentIntent = outcome.pendingIntent,
                        )
                    }
                }
                is DriveAuthOutcome.Failed -> {
                    _musicDriveBackupState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = null,
                            errorMessage = outcome.message,
                        )
                    }
                }
            }
        }
    }

    private suspend fun executeMusicDriveActionWithToken(
        action: PendingMusicDriveAction,
        accessToken: String,
        uid: String,
    ) {
        when (action) {
            PendingMusicDriveAction.CONNECT_AND_SYNC -> {
                _musicDriveBackupState.update {
                    it.copy(isBusy = true, statusMessage = "Checking Google Cloud backup…", errorMessage = null)
                }
                val inspect = musicDriveBackupManager.inspectRemoteBackup(accessToken, uid)
                inspect.fold(
                    onSuccess = { remote ->
                        musicDriveBackupManager.markInitialRestoreChecked(uid)
                        val isLocalEmpty = repository.isLocalHistoryAndLibraryEmpty()
                        if (remote != null && isLocalEmpty) {
                            performRestoreWithToken(accessToken, uid, isAutoReinstallRestore = true)
                        } else if (remote == null) {
                            val cfg = musicDriveBackupManager.getConfig(uid)
                            val payload = repository.exportMusicBackupPayload(
                                includeSearchHistory = cfg.includeSearchHistory,
                                includePlaylistsAndFavorites = cfg.includePlaylistsAndFavorites,
                            )
                            if (payload.hasAnyData()) {
                                performBackupWithToken(accessToken, uid)
                            } else {
                                _musicDriveBackupState.update {
                                    it.copy(
                                        isBusy = false,
                                        remoteBackup = null,
                                        statusMessage = "Google Cloud connected! Your listening history will auto-back up.",
                                        errorMessage = null,
                                    )
                                }
                                showUserMessage("Google Cloud connected for auto-backup")
                            }
                        } else {
                            _musicDriveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    remoteBackup = remote,
                                    statusMessage = "Google Cloud connected • Backup found (${formatDriveBackupBytes(remote.sizeBytes)})",
                                    errorMessage = null,
                                )
                            }
                            showUserMessage("Google Cloud connected!")
                        }
                    },
                    onFailure = { err ->
                        _musicDriveBackupState.update {
                            it.copy(
                                isBusy = false,
                                statusMessage = null,
                                errorMessage = err.localizedMessage ?: "Failed to connect Google Cloud Backup.",
                            )
                        }
                    },
                )
            }

            PendingMusicDriveAction.BACKUP_NOW -> {
                performBackupWithToken(accessToken, uid)
            }

            PendingMusicDriveAction.RESTORE_NOW -> {
                performRestoreWithToken(accessToken, uid, isAutoReinstallRestore = false)
            }

            PendingMusicDriveAction.DELETE_BACKUP -> {
                _musicDriveBackupState.update {
                    it.copy(isBusy = true, statusMessage = "Deleting Google Cloud backup…", errorMessage = null)
                }
                val res = musicDriveBackupManager.deleteRemoteBackup(accessToken, uid)
                res.fold(
                    onSuccess = { deleted ->
                        _musicDriveBackupState.update {
                            it.copy(
                                isBusy = false,
                                remoteBackup = null,
                                statusMessage = if (deleted) "Google Cloud backup deleted." else "No Google Cloud backup found to delete.",
                                errorMessage = null,
                            )
                        }
                        showUserMessage(if (deleted) "Deleted Google Cloud history backup" else "No Cloud backup found")
                    },
                    onFailure = { err ->
                        _musicDriveBackupState.update {
                            it.copy(
                                isBusy = false,
                                statusMessage = null,
                                errorMessage = err.localizedMessage ?: "Could not delete Google Cloud backup.",
                            )
                        }
                    },
                )
            }
        }
    }

    private suspend fun performBackupWithToken(
        accessToken: String,
        uid: String,
    ) {
        _musicDriveBackupState.update {
            it.copy(isBusy = true, statusMessage = "Backing up history & library to Google Cloud…", errorMessage = null)
        }
        val cfg = musicDriveBackupManager.getConfig(uid)
        val payload = repository.exportMusicBackupPayload(
            includeSearchHistory = cfg.includeSearchHistory,
            includePlaylistsAndFavorites = cfg.includePlaylistsAndFavorites,
        )
        if (!payload.hasAnyData()) {
            _musicDriveBackupState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = "Play a song or save favorites first to back up to Google Cloud.",
                    errorMessage = null,
                )
            }
            showUserMessage("No history or library data to back up yet")
            return
        }

        val res = musicDriveBackupManager.uploadMusicBackup(
            accessToken = accessToken,
            ownerUid = uid,
            payload = payload,
        )
        res.fold(
            onSuccess = { info ->
                val summary = "Backed up ${payload.historyEntries.size} history songs, " +
                    "${payload.searchHistory.size} searches, ${payload.playlists.size} playlists " +
                    "(${formatDriveBackupBytes(info.sizeBytes)})"
                _musicDriveBackupState.update {
                    it.copy(
                        isBusy = false,
                        remoteBackup = info,
                        statusMessage = summary,
                        errorMessage = null,
                    )
                }
                showUserMessage("Saved history & library backup to Google Cloud!")
            },
            onFailure = { err ->
                _musicDriveBackupState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.localizedMessage ?: "Google Cloud backup failed.",
                    )
                }
            },
        )
    }

    private suspend fun performRestoreWithToken(
        accessToken: String,
        uid: String,
        isAutoReinstallRestore: Boolean,
    ) {
        _musicDriveBackupState.update {
            it.copy(
                isBusy = true,
                isAutoRestoring = isAutoReinstallRestore,
                statusMessage = "Downloading history & library from Google Cloud…",
                errorMessage = null,
            )
        }
        val downloadResult = musicDriveBackupManager.downloadMusicBackup(
            accessToken = accessToken,
            ownerUid = uid,
        )
        downloadResult.fold(
            onSuccess = { (payload, sizeBytes) ->
                val summary = repository.restoreMusicBackupPayload(payload, sizeBytes)
                val statusText = buildString {
                    append("Restored ")
                    append("${summary.historyRestored} history songs")
                    if (summary.searchesRestored > 0) append(", ${summary.searchesRestored} searches")
                    if (summary.favoritesRestored > 0) append(", ${summary.favoritesRestored} favorites")
                    if (summary.playlistsRestored > 0) append(", ${summary.playlistsRestored} playlists")
                    append(" from Google Cloud")
                }
                _musicDriveBackupState.update {
                    it.copy(
                        isBusy = false,
                        isAutoRestoring = false,
                        statusMessage = statusText,
                        errorMessage = null,
                    )
                }
                showUserMessage(statusText)
            },
            onFailure = { err ->
                val msg = err.localizedMessage ?: "No backup found in Google Cloud yet."
                _musicDriveBackupState.update {
                    it.copy(
                        isBusy = false,
                        isAutoRestoring = false,
                        statusMessage = if (isAutoReinstallRestore) null else it.statusMessage,
                        errorMessage = if (isAutoReinstallRestore) null else msg,
                    )
                }
                if (!isAutoReinstallRestore) {
                    showUserMessage(msg)
                }
            },
        )
    }
}
