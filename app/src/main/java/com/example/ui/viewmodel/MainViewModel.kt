package com.example.ui.viewmodel

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.PlaylistWithSongs
import com.example.data.repository.MusicRepository
import com.example.data.spotify.SpotifyImportProgress
import com.example.domain.model.HomeSection
import com.example.domain.model.LyricsState
import com.example.domain.model.SearchFilter
import com.example.domain.model.Track
import com.example.player.PlaybackController
import com.example.player.PlaybackUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class HomeUiState(
    val isLoading: Boolean = true,
    val sections: List<HomeSection> = emptyList(),
    val errorMessage: String? = null,
)

@Immutable
data class SearchUiState(
    val query: String = "",
    val filter: SearchFilter = SearchFilter.SONGS,
    val isLoading: Boolean = false,
    val results: List<Track> = emptyList(),
    val errorMessage: String? = null,
    val hasSearched: Boolean = false,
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

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: MusicRepository,
    val playbackController: PlaybackController,
) : ViewModel() {

    val playbackState: StateFlow<PlaybackUiState> = playbackController.state

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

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

    private val _lyricsState = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()

    private val _spotifyImportProgress = MutableStateFlow<SpotifyImportProgress?>(null)
    val spotifyImportProgress: StateFlow<SpotifyImportProgress?> = _spotifyImportProgress.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var searchJob: Job? = null
    private var spotifyImportJob: Job? = null

    init {
        loadHomeRecommendations()
        observeCurrentTrackForLyrics()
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

    fun onSearchQueryChanged(newQuery: String) {
        _searchState.update { it.copy(query = newQuery) }
        searchJob?.cancel()
        if (newQuery.isBlank()) {
            _searchState.update {
                it.copy(results = emptyList(), isLoading = false, errorMessage = null, hasSearched = false)
            }
            return
        }
        searchJob = viewModelScope.launch {
            delay(450L)
            executeSearch(newQuery, _searchState.value.filter)
        }
    }

    fun onSearchFilterSelected(filter: SearchFilter) {
        _searchState.update { it.copy(filter = filter) }
        val query = _searchState.value.query
        if (query.isNotBlank()) {
            searchJob?.cancel()
            searchJob = viewModelScope.launch {
                executeSearch(query, filter)
            }
        }
    }

    fun submitSearchImmediately() {
        val query = _searchState.value.query
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            executeSearch(query, _searchState.value.filter)
        }
    }

    private suspend fun executeSearch(query: String, filter: SearchFilter) {
        _searchState.update { it.copy(isLoading = true, errorMessage = null, hasSearched = true) }
        runCatching { repository.searchOnline(query, filter) }
            .onSuccess { tracks ->
                _searchState.update { it.copy(isLoading = false, results = tracks) }
            }
            .onFailure { err ->
                _searchState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Search failed",
                    )
                }
            }
    }

    // Playback Actions
    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        playbackController.playTrack(track, queue)
    }

    fun playTrackWithRadio(track: Track) {
        playbackController.playTrack(track, listOf(track))
        if (!track.isLocal) {
            viewModelScope.launch {
                runCatching { repository.fetchRelatedTracks(track.id) }
                    .onSuccess { related ->
                        related.take(12).forEach { playbackController.addToQueue(it) }
                    }
            }
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        playbackController.playQueue(tracks, startIndex)
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
        showMessage("Added \"${track.title}\" to Up Next")
    }

    // Favorites & Offline Downloads
    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            val wasFav = libraryState.value.favoriteIds.contains(track.id)
            repository.toggleFavorite(track)
            showMessage(if (wasFav) "Removed from Favorites" else "Saved to Favorites")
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
    fun createPlaylist(name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createPlaylist(name, description)
            showMessage("Created playlist \"$name\"")
        }
    }

    fun renamePlaylist(playlistId: Long, name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, name, description)
            showMessage("Updated playlist \"$name\"")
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
        viewModelScope.launch {
            _lyricsState.value = LyricsState.Loading
            _lyricsState.value = repository.getLyrics(track)
        }
    }

    fun importLocalLrc(uri: Uri) {
        val currentTrack = playbackState.value.currentTrack ?: return
        viewModelScope.launch {
            _lyricsState.value = LyricsState.Loading
            val state = repository.loadLocalLrc(currentTrack.id, uri)
            _lyricsState.value = state
            if (state is LyricsState.Synced || state is LyricsState.Plain) {
                showMessage("Loaded local .lrc lyrics")
            }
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

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    private fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }
}
