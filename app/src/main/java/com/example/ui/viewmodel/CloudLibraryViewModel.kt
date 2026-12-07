package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudFavoriteTrack
import com.example.data.cloud.CloudLibraryRepository
import com.example.data.cloud.CloudPlaylist
import com.example.data.cloud.UserProfile
import com.example.data.local.PlaylistWithSongs
import com.example.domain.model.Track
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

class CloudLibraryViewModel(
    private val repository: CloudLibraryRepository,
    private val currentUserId: String,
) : ViewModel() {

    val userProfile: StateFlow<CloudUiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, CloudUiState<UserProfile?>> { CloudUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing user profile", rootError)
            emit(CloudUiState.Error(rootError.message ?: "Unable to sync profile"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CloudUiState.Loading,
        )

    val cloudFavorites: StateFlow<CloudUiState<List<CloudFavoriteTrack>>> =
        repository.observeCloudFavorites(currentUserId)
            .map<List<CloudFavoriteTrack>, CloudUiState<List<CloudFavoriteTrack>>> { CloudUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud favorites", rootError)
                emit(CloudUiState.Error(rootError.message ?: "Unable to sync favorites"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading,
            )

    val cloudPlaylists: StateFlow<CloudUiState<List<CloudPlaylist>>> =
        repository.observeCloudPlaylists(currentUserId)
            .map<List<CloudPlaylist>, CloudUiState<List<CloudPlaylist>>> { CloudUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud playlists", rootError)
                emit(CloudUiState.Error(rootError.message ?: "Unable to sync playlists"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading,
            )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    fun syncProfile(user: FirebaseUser) {
        if (user.uid != currentUserId) return
        viewModelScope.launch {
            repository.syncUserProfile(user)
        }
    }

    fun syncFavoriteChanged(track: Track, isNowFavorite: Boolean) {
        if (track.isLocal) return
        viewModelScope.launch {
            if (isNowFavorite) {
                repository.upsertFavorite(track)
            } else {
                repository.deleteFavorite(track.id)
            }
        }
    }

    fun syncPlaylistDeleted(localPlaylistId: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(localPlaylistId)
        }
    }

    fun backupLibraryNow(
        favorites: List<Track>,
        playlists: List<PlaylistWithSongs>,
        onComplete: (String) -> Unit,
    ) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            var syncedFavs = 0
            var syncedPlaylists = 0
            var failures = 0

            favorites.filter { !it.isLocal }.forEach { track ->
                repository.upsertFavorite(track)
                    .onSuccess { syncedFavs++ }
                    .onFailure { failures++ }
            }

            playlists.forEach { entry ->
                repository.upsertPlaylist(
                    localPlaylistId = entry.playlist.playlistId,
                    name = entry.playlist.name,
                    description = entry.playlist.description,
                    coverUrl = entry.playlist.coverUrl,
                    trackCount = entry.songs.size,
                )
                    .onSuccess { syncedPlaylists++ }
                    .onFailure { failures++ }
            }

            _isSyncing.value = false
            val msg = if (failures == 0) {
                "Cloud backup complete ($syncedFavs favorites, $syncedPlaylists playlists)"
            } else {
                "Backed up $syncedFavs favorites & $syncedPlaylists playlists ($failures failed)"
            }
            onComplete(msg)
        }
    }

    private companion object {
        const val TAG = "CloudLibraryVM"
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
