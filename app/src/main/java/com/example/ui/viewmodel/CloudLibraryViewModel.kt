package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudAppRelease
import com.example.data.cloud.CloudFavoriteTrack
import com.example.data.cloud.CloudLibraryRepository
import com.example.data.cloud.CloudPlaylist
import com.example.data.cloud.ListeningPresence
import com.example.data.cloud.PublicPlaylist
import com.example.data.cloud.UserDeviceSession
import com.example.data.cloud.UserProfile
import com.example.data.local.PlaylistWithSongs
import com.example.domain.model.Track
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    val publicPlaylists: StateFlow<List<PublicPlaylist>> =
        repository.observePublicPlaylists(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing public playlists", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    val friendsListening: StateFlow<Map<String, ListeningPresence>> =
        repository.observeFriendsListeningPresence(currentUserId)
            .map { list -> list.associateBy { it.userId.ifBlank { it.id } } }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing friends listening presence", error)
                emit(emptyMap())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyMap(),
            )

    private val clockTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000L)
        }
    }

    val liveActiveUsersCount: StateFlow<Int> =
        combine(
            repository.observeActiveAppPresences(currentUserId),
            clockTicker,
        ) { presences, nowMs ->
            val freshActiveCount = presences
                .filter { it.isCurrentlyActive(nowMs) }
                .map { it.userId.ifBlank { it.id } }
                .distinct()
                .size
            freshActiveCount.coerceAtLeast(1)
        }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing live active users count", error)
                emit(1)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = 1,
            )

    val latestCloudRelease: StateFlow<CloudAppRelease?> =
        repository.observeLatestAppRelease(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing latest cloud app release", error)
                emit(null)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = null,
            )

    val linkedDevices: StateFlow<List<UserDeviceSession>> =
        repository.observeLinkedDevices(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing linked devices", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isPublishingRelease = MutableStateFlow(false)
    val isPublishingRelease: StateFlow<Boolean> = _isPublishingRelease.asStateFlow()

    suspend fun fetchLatestCloudReleaseOnce(): CloudAppRelease? =
        repository.fetchLatestAppReleaseOnce()

    fun publishAppRelease(
        versionCode: Int,
        versionName: String,
        releaseNotes: String,
        downloadUrl: String,
        sha256: String = "",
        signature: String = "",
        onResult: (Result<Unit>) -> Unit,
    ) {
        if (_isPublishingRelease.value) return
        viewModelScope.launch {
            _isPublishingRelease.value = true
            val result = repository.publishAppReleaseUpdate(
                versionCode = versionCode,
                versionName = versionName,
                releaseNotes = releaseNotes,
                downloadUrl = downloadUrl,
                sha256 = sha256,
                signature = signature,
            )
            _isPublishingRelease.value = false
            onResult(result)
        }
    }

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
            repository.unpublishPublicPlaylist(localPlaylistId)
        }
    }

    fun syncPublicPlaylist(
        user: FirebaseUser,
        displayNameOverride: String?,
        playlistWithSongs: PlaylistWithSongs,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (user.uid != currentUserId) return
        viewModelScope.launch {
            val result = if (playlistWithSongs.playlist.isPublic) {
                repository.publishOrUpdatePublicPlaylist(
                    user = user,
                    displayNameOverride = displayNameOverride,
                    playlistWithSongs = playlistWithSongs,
                )
            } else {
                repository.unpublishPublicPlaylist(playlistWithSongs.playlist.playlistId)
            }
            onResult?.invoke(result.isSuccess)
        }
    }

    fun unpublishPublicPlaylist(localPlaylistId: Long) {
        viewModelScope.launch {
            repository.unpublishPublicPlaylist(localPlaylistId)
        }
    }

    fun togglePublicPlaylistLike(
        playlist: PublicPlaylist,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (playlist.id.isBlank()) return
        viewModelScope.launch {
            repository.togglePublicPlaylistLike(playlist.id)
                .onSuccess { nowLiked -> onResult?.invoke(nowLiked) }
        }
    }

    fun recordPublicPlaylistSave(playlist: PublicPlaylist) {
        if (playlist.id.isBlank()) return
        viewModelScope.launch {
            repository.incrementPublicPlaylistSaves(playlist.id)
        }
    }

    fun updateListeningPresence(
        user: FirebaseUser,
        displayNameOverride: String?,
        listening: Boolean,
        track: Track?,
        friendUids: List<String>,
        shareEnabled: Boolean,
    ) {
        if (user.uid != currentUserId) return
        viewModelScope.launch {
            repository.updateListeningPresence(
                user = user,
                displayNameOverride = displayNameOverride,
                listening = listening,
                track = track,
                friendUids = friendUids,
                shareEnabled = shareEnabled,
            )
        }
    }

    fun setAppPresenceActive(
        active: Boolean,
        deviceId: String? = null,
        deviceName: String? = null,
        osVersion: String? = null,
    ) {
        viewModelScope.launch {
            if (!deviceId.isNullOrBlank() && !deviceName.isNullOrBlank() && !osVersion.isNullOrBlank()) {
                repository.upsertDeviceSession(
                    deviceId = deviceId,
                    deviceName = deviceName,
                    osVersion = osVersion,
                    active = active,
                )
            }
            val otherActive = hasOtherActiveDevice(currentDeviceId = deviceId)
            repository.updateAppPresence(
                active = active,
                otherDeviceActive = otherActive,
            )
        }
    }

    fun removeLinkedDevice(
        deviceId: String,
        onComplete: (String) -> Unit = {},
    ) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.removeDeviceSession(deviceId).fold(
                onSuccess = { onComplete("Device removed from linked list") },
                onFailure = { onComplete("Unable to remove device right now") },
            )
        }
    }

    suspend fun markAppPresenceInactiveBeforeSignOut(currentDeviceId: String? = null) {
        withContext(NonCancellable) {
            if (!currentDeviceId.isNullOrBlank()) {
                repository.removeDeviceSession(currentDeviceId)
            }
            val otherActive = hasOtherActiveDevice(currentDeviceId = currentDeviceId)
            repository.updateAppPresence(
                active = false,
                otherDeviceActive = otherActive,
            )
        }
    }

    private fun hasOtherActiveDevice(currentDeviceId: String?): Boolean {
        val nowMs = System.currentTimeMillis()
        return linkedDevices.value.any { session ->
            val id = session.effectiveDeviceId()
            id.isNotBlank() && id != currentDeviceId && session.isRecentlyActive(nowMs)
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
