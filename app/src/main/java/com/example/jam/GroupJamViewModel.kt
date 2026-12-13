package com.example.jam

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.Track
import com.example.player.PlaybackController
import com.example.player.PlaybackUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Coordinates real-time Group Jam sessions between Firestore and [PlaybackController].
 *
 * - **Host**: Any play/pause, track change, skip, or seek broadcasts immediately to Firestore so
 *   all joined friends hear the exact same song and position together.
 * - **Guests**: Automatically follow the Host's active song, play/pause state, and live position
 *   (with drift compensation and anti-feedback guards). Guests can collaboratively build the shared
 *   group song queue, send live emoji reactions, and optionally co-DJ when the Host enables it.
 */
class GroupJamViewModel(
    private val repository: GroupJamRepository,
    private val playbackController: PlaybackController,
    val currentUserId: String,
    private var currentDisplayName: String,
    private var currentPhotoUrl: String?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(JamUiState())
    val uiState: StateFlow<JamUiState> = _uiState.asStateFlow()

    private var activeSessionJob: Job? = null
    private var hostBroadcastJob: Job? = null
    private var pendingGuestSeekJob: Job? = null

    // Sync state trackers to avoid infinite Firestore <-> MediaController ping-pong loops
    private var lastBroadcastTrackId: String = ""
    private var lastBroadcastPlaying: Boolean = false
    private var lastBroadcastPositionMs: Long = 0L
    private var lastBroadcastEpochMs: Long = 0L
    private var suppressHostBroadcastUntilMs: Long = 0L

    private var lastAppliedRemoteSignature: String = ""
    private var lastSeenReactionAtMs: Long = 0L

    init {
        observeAvailableFriendJams()
        observeHostPlaybackChanges()
    }

    fun updateUserProfileMeta(displayName: String?, photoUrl: String?) {
        val clean = displayName?.trim().orEmpty()
        if (clean.isNotBlank()) currentDisplayName = clean
        if (!photoUrl.isNullOrBlank()) currentPhotoUrl = photoUrl.trim()
    }

    private fun observeAvailableFriendJams() {
        viewModelScope.launch {
            repository.observeAvailableJams(currentUserId).collect { jams ->
                _uiState.update { it.copy(availableFriendJams = jams) }
            }
        }
    }

    private fun attachToSession(sessionId: String, initialSession: JamSession? = null) {
        activeSessionJob?.cancel()
        lastAppliedRemoteSignature = ""
        lastSeenReactionAtMs = initialSession?.lastReactionAtMs ?: 0L
        if (initialSession != null) {
            _uiState.update {
                it.copy(
                    activeSession = initialSession,
                    errorMessage = null,
                    lastSyncedAtMs = System.currentTimeMillis(),
                )
            }
        }

        activeSessionJob = viewModelScope.launch {
            repository.observeSession(sessionId).collect { session ->
                if (session == null) {
                    handleSessionTerminated("This Group Jam session has ended.")
                    return@collect
                }
                if (!session.active) {
                    handleSessionTerminated("Host ended the Group Jam.")
                    return@collect
                }
                if (!session.memberUids.contains(currentUserId)) {
                    handleSessionTerminated("You are no longer in this Group Jam.")
                    return@collect
                }

                // Trigger live floating emoji animation when a fresh reaction arrives
                val reactionTs = session.lastReactionAtMs ?: 0L
                val reactionEmoji = session.lastReactionEmoji.orEmpty()
                val reactionBy = session.lastReactionBy.orEmpty()
                val nowMs = System.currentTimeMillis()
                val newBurst = if (
                    reactionTs > lastSeenReactionAtMs &&
                    reactionEmoji.isNotBlank() &&
                    (nowMs - reactionTs) < 15_000L
                ) {
                    lastSeenReactionAtMs = reactionTs
                    JamReactionBurst(
                        id = reactionTs,
                        emoji = reactionEmoji,
                        senderName = reactionBy.ifBlank { "Friend" },
                    )
                } else {
                    null
                }

                _uiState.update { state ->
                    val updatedReactions = if (newBurst != null) {
                        (state.recentReactions + newBurst).takeLast(8)
                    } else {
                        state.recentReactions
                    }
                    state.copy(
                        activeSession = session,
                        lastSyncedAtMs = nowMs,
                        recentReactions = updatedReactions,
                    )
                }

                // If I am NOT the host (or a co-DJ updated playback), synchronize my local player!
                if (!session.isHost(currentUserId)) {
                    applyRemotePlaybackSync(session, force = false)
                } else if (session.guestsCanControl) {
                    // If a co-DJ changed the track or play/pause more recently than my last broadcast, follow it!
                    val remoteUpdated = session.playbackUpdatedAtMs
                    if (remoteUpdated > lastBroadcastEpochMs + 1_200L && session.currentTrackId.isNotBlank()) {
                        suppressHostBroadcastUntilMs = System.currentTimeMillis() + 2_000L
                        applyRemotePlaybackSync(session, force = false)
                    }
                }
            }
        }
    }

    private fun handleSessionTerminated(reason: String) {
        activeSessionJob?.cancel()
        activeSessionJob = null
        pendingGuestSeekJob?.cancel()
        _uiState.update {
            it.copy(
                activeSession = null,
                statusBanner = reason,
                recentReactions = emptyList(),
            )
        }
    }

    /**
     * Watches local [PlaybackController] when the current user is the Host and pushes
     * play/pause, track change, and manual seek updates to Firestore in real time.
     */
    private fun observeHostPlaybackChanges() {
        viewModelScope.launch {
            playbackController.state.collect { playerState ->
                val session = _uiState.value.activeSession ?: return@collect
                if (!session.active || !session.isHost(currentUserId)) return@collect
                val nowMs = System.currentTimeMillis()
                if (nowMs < suppressHostBroadcastUntilMs) return@collect

                val track = playerState.currentTrack
                if (track == null || track.isLocal) return@collect

                val trackChanged = track.id != lastBroadcastTrackId
                val playStateChanged = playerState.isPlaying != lastBroadcastPlaying
                val expectedPos = if (lastBroadcastPlaying && lastBroadcastEpochMs > 0L) {
                    lastBroadcastPositionMs + (nowMs - lastBroadcastEpochMs).coerceAtLeast(0L)
                } else {
                    lastBroadcastPositionMs
                }
                val seekJumped = !trackChanged && abs(playerState.positionMs - expectedPos) > SEEK_BROADCAST_THRESHOLD_MS

                if (!trackChanged && !playStateChanged && !seekJumped) return@collect

                val delayMs = if (trackChanged || playStateChanged) 120L else 420L
                hostBroadcastJob?.cancel()
                hostBroadcastJob = viewModelScope.launch {
                    delay(delayMs)
                    pushHostPlaybackSnapshot(session, playerState)
                }
            }
        }
    }

    private suspend fun pushHostPlaybackSnapshot(session: JamSession, playerState: PlaybackUiState) {
        val track = playerState.currentTrack ?: return
        if (track.isLocal) return
        val parsedQueue = session.parsedQueue()
        val matchedIndex = parsedQueue.indexOfFirst { it.trackId == track.id }
            .let { if (it >= 0) it else session.currentQueueIndex }

        lastBroadcastTrackId = track.id
        lastBroadcastPlaying = playerState.isPlaying
        lastBroadcastPositionMs = playerState.positionMs.coerceAtLeast(0L)
        lastBroadcastEpochMs = System.currentTimeMillis()

        repository.syncPlaybackState(
            sessionId = session.id,
            track = track,
            queueIndex = matchedIndex,
            playing = playerState.isPlaying,
            positionMs = playerState.positionMs,
        )
    }

    /**
     * Synchronizes local [PlaybackController] with the Jam session's live playback state.
     */
    private fun applyRemotePlaybackSync(session: JamSession, force: Boolean) {
        val targetTrack = session.currentTrackAsDomain() ?: return
        val targetPositionMs = session.estimatedLivePositionMs()
        val signature = "${session.currentTrackId}|${session.playing}|${session.playbackUpdatedAtMs}"
        if (!force && signature == lastAppliedRemoteSignature) {
            return
        }
        lastAppliedRemoteSignature = signature

        val localState = playbackController.state.value
        val localTrackId = localState.currentTrack?.id

        if (localTrackId != targetTrack.id) {
            // Load the full Group Jam queue so artwork, queue, and track metadata stay aligned
            val queueTracks = session.parsedQueue().map { it.toTrack() }
            val startIdx = queueTracks.indexOfFirst { it.id == targetTrack.id }
            if (queueTracks.isNotEmpty() && startIdx >= 0) {
                playbackController.playQueue(queueTracks, startIdx)
            } else {
                playbackController.playQueue(listOf(targetTrack), 0)
            }

            // Once stream prepares, align position and pause state with Host
            pendingGuestSeekJob?.cancel()
            pendingGuestSeekJob = viewModelScope.launch {
                for (attempt in 0 until 20) {
                    delay(350L)
                    val st = playbackController.state.value
                    if (st.currentTrack?.id == targetTrack.id && !st.isBuffering) {
                        val livePos = session.estimatedLivePositionMs()
                        if (abs(st.positionMs - livePos) > GUEST_DRIFT_THRESHOLD_MS) {
                            playbackController.seekTo(livePos)
                        }
                        if (!session.playing && st.isPlaying) {
                            playbackController.pausePlayback()
                        } else if (session.playing && !st.isPlaying) {
                            playbackController.togglePlayPause()
                        }
                        break
                    }
                }
            }
        } else {
            // Same song: sync play/pause and seek if drifted beyond threshold
            if (session.playing && !localState.isPlaying && !localState.isBuffering) {
                playbackController.togglePlayPause()
            } else if (!session.playing && localState.isPlaying) {
                playbackController.pausePlayback()
            }
            val driftMs = abs(localState.positionMs - targetPositionMs)
            if (force || driftMs > GUEST_DRIFT_THRESHOLD_MS) {
                playbackController.seekTo(targetPositionMs)
            }
        }
    }

    // --- Public Actions for UI ---

    fun createGroupJam(
        roomName: String,
        invitedFriendUids: List<String>,
        guestsCanAdd: Boolean,
        guestsCanControl: Boolean,
        onCreated: (JamSession) -> Unit = {},
    ) {
        if (_uiState.value.isCreating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCreating = true, errorMessage = null, statusBanner = null) }
            val currentPlayback = playbackController.state.value
            val result = repository.createSession(
                roomName = roomName,
                hostDisplayName = currentDisplayName,
                hostPhotoUrl = currentPhotoUrl,
                invitedFriendUids = invitedFriendUids,
                initialTrack = currentPlayback.currentTrack,
                initialPlaying = currentPlayback.isPlaying,
                initialPositionMs = currentPlayback.positionMs,
                guestsCanAdd = guestsCanAdd,
                guestsCanControl = guestsCanControl,
            )
            result.onSuccess { session ->
                lastBroadcastTrackId = session.currentTrackId
                lastBroadcastPlaying = session.playing
                lastBroadcastPositionMs = session.positionMs
                lastBroadcastEpochMs = session.playbackUpdatedAtMs
                _uiState.update {
                    it.copy(
                        isCreating = false,
                        statusBanner = "Group Jam started! Share code ${session.roomCode} with friends.",
                    )
                }
                attachToSession(session.id, initialSession = session)
                onCreated(session)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreating = false,
                        errorMessage = err.message ?: "Failed to start Group Jam.",
                    )
                }
            }
        }
    }

    fun joinByCode(rawCode: String, onJoined: (JamSession) -> Unit = {}) {
        if (_uiState.value.isJoining) return
        viewModelScope.launch {
            _uiState.update { it.copy(isJoining = true, errorMessage = null, statusBanner = null) }
            val result = repository.joinSessionByCode(
                rawCode = rawCode,
                displayName = currentDisplayName,
                photoUrl = currentPhotoUrl,
            )
            result.onSuccess { session ->
                _uiState.update {
                    it.copy(
                        isJoining = false,
                        statusBanner = "Joined ${session.name}!",
                    )
                }
                attachToSession(session.id, initialSession = session)
                if (!session.isHost(currentUserId)) {
                    applyRemotePlaybackSync(session, force = true)
                }
                onJoined(session)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isJoining = false,
                        errorMessage = err.message ?: "Unable to join Group Jam.",
                    )
                }
            }
        }
    }

    fun joinExistingSession(session: JamSession) {
        joinByCode(session.roomCode)
    }

    fun leaveOrEndSession() {
        val session = _uiState.value.activeSession ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdating = true, errorMessage = null) }
            val wasHost = session.isHost(currentUserId)
            val result = repository.leaveSession(session)
            activeSessionJob?.cancel()
            activeSessionJob = null
            pendingGuestSeekJob?.cancel()
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        activeSession = null,
                        isUpdating = false,
                        statusBanner = if (wasHost) "Group Jam ended for everyone." else "Left Group Jam.",
                        recentReactions = emptyList(),
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeSession = null,
                        isUpdating = false,
                        errorMessage = err.message,
                    )
                }
            }
        }
    }

    suspend fun leaveActiveJamBeforeSignOut() = withContext(NonCancellable) {
        val session = _uiState.value.activeSession
        activeSessionJob?.cancel()
        activeSessionJob = null
        pendingGuestSeekJob?.cancel()
        if (session != null && session.active) {
            runCatching { repository.leaveSession(session) }
        }
        _uiState.update { it.copy(activeSession = null, availableFriendJams = emptyList()) }
    }

    fun addSongToGroupQueue(track: Track, onAdded: () -> Unit = {}) {
        val session = _uiState.value.activeSession ?: return
        viewModelScope.launch {
            val result = repository.addTrackToQueue(
                session = session,
                track = track,
                adderName = currentDisplayName,
            )
            result.onSuccess { entry ->
                // If Host just added the very first track to an empty Jam, start local playback too!
                if (session.isHost(currentUserId) && session.currentTrackId.isBlank()) {
                    suppressHostBroadcastUntilMs = System.currentTimeMillis() + 1_200L
                    lastBroadcastTrackId = entry.trackId
                    lastBroadcastPlaying = true
                    lastBroadcastPositionMs = 0L
                    lastBroadcastEpochMs = System.currentTimeMillis()
                    playbackController.playQueue(listOf(entry.toTrack()), 0)
                }
                _uiState.update { it.copy(statusBanner = "Added \"${track.title}\" to Group Jam!") }
                onAdded()
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Could not add song.") }
            }
        }
    }

    fun removeSongFromGroupQueue(entryId: String) {
        val session = _uiState.value.activeSession ?: return
        viewModelScope.launch {
            repository.removeTrackFromQueue(session, entryId).onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Could not remove song.") }
            }
        }
    }

    fun playQueueEntry(index: Int) {
        val session = _uiState.value.activeSession ?: return
        if (!session.canUserControlPlayback(currentUserId)) {
            _uiState.update { it.copy(statusBanner = "Only the Host can switch tracks right now.") }
            return
        }
        val queue = session.parsedQueue()
        val entry = queue.getOrNull(index) ?: return
        val domainQueue = queue.map { it.toTrack() }

        suppressHostBroadcastUntilMs = System.currentTimeMillis() + 1_500L
        lastBroadcastTrackId = entry.trackId
        lastBroadcastPlaying = true
        lastBroadcastPositionMs = 0L
        lastBroadcastEpochMs = System.currentTimeMillis()

        playbackController.playQueue(domainQueue, index)
        viewModelScope.launch {
            repository.syncPlaybackState(
                sessionId = session.id,
                track = entry.toTrack(),
                queueIndex = index,
                playing = true,
                positionMs = 0L,
            )
        }
    }

    fun toggleJamPlayPause() {
        val session = _uiState.value.activeSession ?: return
        if (!session.canUserControlPlayback(currentUserId)) {
            syncNowWithHost()
            return
        }
        val queue = session.parsedQueue()
        val currentTrack = playbackController.state.value.currentTrack
            ?.takeIf { !it.isLocal }
            ?: session.currentTrackAsDomain()
            ?: queue.firstOrNull()?.toTrack()
            ?: return

        val nextPlaying = !session.playing
        val currentPos = if (playbackController.state.value.currentTrack?.id == currentTrack.id) {
            playbackController.state.value.positionMs
        } else {
            session.estimatedLivePositionMs()
        }

        suppressHostBroadcastUntilMs = System.currentTimeMillis() + 1_200L
        lastBroadcastTrackId = currentTrack.id
        lastBroadcastPlaying = nextPlaying
        lastBroadcastPositionMs = currentPos
        lastBroadcastEpochMs = System.currentTimeMillis()

        if (playbackController.state.value.currentTrack?.id != currentTrack.id) {
            val startIdx = queue.indexOfFirst { it.trackId == currentTrack.id }.coerceAtLeast(0)
            val domainQueue = if (queue.isNotEmpty()) queue.map { it.toTrack() } else listOf(currentTrack)
            playbackController.playQueue(domainQueue, startIdx)
            if (!nextPlaying) playbackController.pausePlayback()
        } else {
            if (nextPlaying && !playbackController.state.value.isPlaying) {
                playbackController.togglePlayPause()
            } else if (!nextPlaying && playbackController.state.value.isPlaying) {
                playbackController.pausePlayback()
            }
        }

        val queueIdx = queue.indexOfFirst { it.trackId == currentTrack.id }.let { if (it >= 0) it else session.currentQueueIndex }
        viewModelScope.launch {
            repository.syncPlaybackState(
                sessionId = session.id,
                track = currentTrack,
                queueIndex = queueIdx,
                playing = nextPlaying,
                positionMs = currentPos,
            )
        }
    }

    fun skipNextInJam() {
        val session = _uiState.value.activeSession ?: return
        if (!session.canUserControlPlayback(currentUserId)) return
        val queue = session.parsedQueue()
        if (queue.isEmpty()) return
        val currentIdx = queue.indexOfFirst { it.trackId == session.currentTrackId }
            .let { if (it >= 0) it else session.currentQueueIndex }
        val nextIdx = if (currentIdx + 1 < queue.size) currentIdx + 1 else 0
        playQueueEntry(nextIdx)
    }

    fun skipPreviousInJam() {
        val session = _uiState.value.activeSession ?: return
        if (!session.canUserControlPlayback(currentUserId)) return
        val queue = session.parsedQueue()
        if (queue.isEmpty()) return
        val currentIdx = queue.indexOfFirst { it.trackId == session.currentTrackId }
            .let { if (it >= 0) it else session.currentQueueIndex }
        val prevIdx = if (currentIdx - 1 >= 0) currentIdx - 1 else queue.lastIndex
        playQueueEntry(prevIdx)
    }

    fun syncNowWithHost() {
        val session = _uiState.value.activeSession ?: return
        applyRemotePlaybackSync(session, force = true)
        _uiState.update { it.copy(statusBanner = "Synced with Host ${session.hostName}!") }
    }

    fun sendReaction(emoji: String) {
        val session = _uiState.value.activeSession ?: return
        viewModelScope.launch {
            repository.sendReaction(session.id, emoji, currentDisplayName)
        }
    }

    fun updatePermissions(guestsCanAdd: Boolean, guestsCanControl: Boolean) {
        val session = _uiState.value.activeSession ?: return
        if (!session.isHost(currentUserId)) return
        viewModelScope.launch {
            repository.updatePermissions(session.id, guestsCanAdd, guestsCanControl)
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to update permissions.") }
                }
        }
    }

    fun inviteFriends(friendUids: List<String>) {
        val session = _uiState.value.activeSession ?: return
        if (!session.isHost(currentUserId) || friendUids.isEmpty()) return
        viewModelScope.launch {
            repository.inviteFriends(session, friendUids)
                .onSuccess {
                    _uiState.update {
                        it.copy(statusBanner = "Invited ${friendUids.size} friend(s) to ${session.name}!")
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to invite friends.") }
                }
        }
    }

    fun transferHost(targetUid: String) {
        val session = _uiState.value.activeSession ?: return
        if (!session.isHost(currentUserId)) return
        val targetName = session.memberDisplayName(targetUid)
        viewModelScope.launch {
            repository.transferHost(session, targetUid)
                .onSuccess {
                    _uiState.update { it.copy(statusBanner = "$targetName is now the Group Jam Host!") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to transfer Host.") }
                }
        }
    }

    fun kickMember(targetUid: String) {
        val session = _uiState.value.activeSession ?: return
        if (!session.isHost(currentUserId)) return
        val targetName = session.memberDisplayName(targetUid)
        viewModelScope.launch {
            repository.kickMember(session, targetUid)
                .onSuccess {
                    _uiState.update { it.copy(statusBanner = "Removed $targetName from the Jam.") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to remove member.") }
                }
        }
    }

    fun clearStatusAndErrors() {
        _uiState.update { it.copy(statusBanner = null, errorMessage = null) }
    }

    companion object {
        private const val SEEK_BROADCAST_THRESHOLD_MS = 2_800L
        private const val GUEST_DRIFT_THRESHOLD_MS = 2_500L
    }
}
