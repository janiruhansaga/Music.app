package com.example.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ChatHubTab { CHATS, COMMUNITIES, PEOPLE, REQUESTS }

data class ChatVaultUiState(
    val isUnlocked: Boolean = false,
    val lockConfig: ChatLockConfig = ChatLockConfig(),
    val biometricAvailable: Boolean = false,
    val lockError: String? = null,
    val selectedTab: ChatHubTab = ChatHubTab.CHATS,
    val peopleSearchQuery: String = "",
    val activeRoomId: String? = null,
    val activeRoomFallback: ChatRoom? = null,
    val replyingToMessage: ChatMessage? = null,
    val isSendingMedia: Boolean = false,
    val isRecordingVoice: Boolean = false,
    val recordingElapsedMs: Int = 0,
    val playingVoiceMessageId: String? = null,
    val playingVoiceProgress: Float = 0f,
    val activeOneTimePhoto: ChatMessage? = null,
    val statusMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val appContext: Context,
    private val repository: ChatRepository,
    val lockManager: ChatLockManager,
    val currentUserId: String,
    private val initialFirebaseUser: FirebaseUser,
    private val onActiveRoomChanged: (String?) -> Unit = {},
) : ViewModel() {

    private val voiceRecorder = VoiceNoteRecorder(appContext)
    private val voicePlayer = VoiceNotePlayer(appContext)
    private var recordTimerJob: Job? = null
    private var voiceProgressJob: Job? = null

    private val _currentChatUser = MutableStateFlow(
        ChatUser(
            id = currentUserId,
            userId = currentUserId,
            displayName = (initialFirebaseUser.displayName?.takeIf { it.isNotBlank() }
                ?: initialFirebaseUser.email?.substringBefore("@")
                ?: "JH Music User").take(100),
            emailLower = (initialFirebaseUser.email?.trim()?.lowercase()
                ?: "${currentUserId.take(8)}@jhmusic.app").take(254),
            photoUrl = initialFirebaseUser.photoUrl?.toString(),
            discoverable = true,
            memberTag = if (initialFirebaseUser.email.equals(DEVELOPER_EMAIL, ignoreCase = true)) "Developer" else "",
        ),
    )
    val currentChatUser: StateFlow<ChatUser> = _currentChatUser.asStateFlow()

    private val _uiState = MutableStateFlow(
        ChatVaultUiState(
            biometricAvailable = lockManager.isBiometricAvailable(appContext),
        ),
    )
    val uiState: StateFlow<ChatVaultUiState> = _uiState.asStateFlow()

    private val _activeRoomQuery = MutableStateFlow<Pair<String, Boolean>?>(null)

    val directoryUsers: StateFlow<List<ChatUser>> = repository.observeDirectoryUsers(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val friendRequests: StateFlow<List<FriendRequest>> = repository.observeFriendRequests(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val friendships: StateFlow<List<Friendship>> = repository.observeFriendships(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val chatRooms: StateFlow<List<ChatRoom>> = repository.observeChatRooms(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val publicCommunities: StateFlow<List<ChatRoom>> = repository.observePublicCommunities(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeMessages: StateFlow<List<ChatMessage>> = _activeRoomQuery
        .flatMapLatest { target ->
            if (target == null || target.first.isBlank()) {
                flowOf(emptyList())
            } else {
                repository.observeMessages(
                    roomId = target.first,
                    currentUserId = currentUserId,
                    isPublicCommunity = target.second,
                ).catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(emptyList())
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val incomingPendingCount: StateFlow<Int> = friendRequests
        .map { list -> list.count { it.toUid == currentUserId && it.status == "pending" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        viewModelScope.launch {
            lockManager.configFlow.collect { config ->
                _uiState.update {
                    it.copy(
                        lockConfig = config,
                        biometricAvailable = lockManager.isBiometricAvailable(appContext),
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.syncCurrentChatUser(initialFirebaseUser).onSuccess { synced ->
                _currentChatUser.value = synced
            }
        }
    }

    // --- Vault Lock & Privacy Actions ---

    fun createPasscode(passcode: String, confirmPasscode: String, enableBiometric: Boolean) {
        val trimmed = passcode.trim()
        if (trimmed.length < 4) {
            _uiState.update { it.copy(lockError = "Use at least 4 characters or digits.") }
            return
        }
        if (trimmed != confirmPasscode.trim()) {
            _uiState.update { it.copy(lockError = "Passwords do not match.") }
            return
        }
        viewModelScope.launch {
            lockManager.savePasscode(trimmed, enableBiometric)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isUnlocked = true,
                            lockError = null,
                            statusMessage = "Chat vault secured!",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lockError = err.localizedMessage ?: "Failed to save password.") }
                }
        }
    }

    fun unlockWithPasscode(candidate: String) {
        viewModelScope.launch {
            val valid = lockManager.verifyPasscode(candidate)
            if (valid) {
                _uiState.update { it.copy(isUnlocked = true, lockError = null) }
            } else {
                _uiState.update { it.copy(lockError = "Incorrect password / PIN. Try again.") }
            }
        }
    }

    fun onBiometricUnlocked() {
        _uiState.update { it.copy(isUnlocked = true, lockError = null) }
    }

    fun onBiometricError(message: String) {
        _uiState.update { it.copy(lockError = message) }
    }

    fun lockVaultNow() {
        stopVoicePlayback()
        cancelVoiceRecording()
        _activeRoomQuery.value = null
        onActiveRoomChanged(null)
        _uiState.update {
            it.copy(
                isUnlocked = false,
                activeRoomId = null,
                activeRoomFallback = null,
                replyingToMessage = null,
                activeOneTimePhoto = null,
                lockError = null,
            )
        }
    }

    fun toggleBiometricPreference(enabled: Boolean) {
        viewModelScope.launch {
            lockManager.setBiometricEnabled(enabled)
        }
    }

    fun toggleHideNotificationPreview(hide: Boolean) {
        viewModelScope.launch {
            lockManager.setHideNotificationPreview(hide)
            _uiState.update {
                it.copy(
                    statusMessage = if (hide) {
                        "Notification previews hidden for privacy"
                    } else {
                        "Notification previews shown"
                    },
                )
            }
        }
    }

    fun updateProfileAndPrivacy(
        nickname: String,
        memberTag: String,
        discoverable: Boolean,
        hideEmail: Boolean,
        allowGroupInvites: String,
    ) {
        viewModelScope.launch {
            repository.updateProfileAndPrivacy(
                currentUser = _currentChatUser.value,
                nickname = nickname,
                memberTag = memberTag,
                discoverable = discoverable,
                hideEmail = hideEmail,
                allowGroupInvites = allowGroupInvites,
            ).onSuccess { updated ->
                _currentChatUser.value = updated
                _uiState.update { it.copy(statusMessage = "Profile, nickname & privacy saved!") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Failed to save profile settings.")
                }
            }
        }
    }

    fun clearLockError() {
        _uiState.update { it.copy(lockError = null) }
    }

    // --- Navigation & Discovery ---

    fun selectTab(tab: ChatHubTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun updatePeopleSearch(query: String) {
        _uiState.update { it.copy(peopleSearchQuery = query) }
    }

    fun openRoom(room: ChatRoom) {
        stopVoicePlayback()
        cancelVoiceRecording()
        _activeRoomQuery.value = room.id to room.publicJoin
        onActiveRoomChanged(room.id)
        _uiState.update {
            it.copy(
                activeRoomId = room.id,
                activeRoomFallback = room,
                replyingToMessage = null,
            )
        }
    }

    fun openRoomByIdIfAvailable(roomId: String) {
        val existing = chatRooms.value.firstOrNull { it.id == roomId }
            ?: publicCommunities.value.firstOrNull { it.id == roomId }
        if (existing != null) {
            openRoom(existing)
        }
    }

    fun closeActiveRoom() {
        stopVoicePlayback()
        cancelVoiceRecording()
        _activeRoomQuery.value = null
        onActiveRoomChanged(null)
        _uiState.update {
            it.copy(
                activeRoomId = null,
                activeRoomFallback = null,
                replyingToMessage = null,
                activeOneTimePhoto = null,
            )
        }
    }

    fun setReplyingTo(message: ChatMessage?) {
        _uiState.update { it.copy(replyingToMessage = message) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    // --- Official Main Developer Community & User Communities ---

    fun openOfficialDeveloperCommunity() {
        viewModelScope.launch {
            repository.openOrJoinOfficialCommunity(_currentChatUser.value)
                .onSuccess { room ->
                    openRoom(room)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(statusMessage = err.localizedMessage ?: "Could not open Official Community.")
                    }
                }
        }
    }

    fun createCommunity(
        name: String,
        description: String,
        publicJoin: Boolean,
        onlyAdminsCanMessage: Boolean,
        selectedFriends: List<Friendship>,
    ) {
        viewModelScope.launch {
            repository.createCommunity(
                currentUser = _currentChatUser.value,
                name = name,
                description = description,
                publicJoin = publicJoin,
                onlyAdminsCanMessage = onlyAdminsCanMessage,
                selectedFriends = selectedFriends,
            ).onSuccess { room ->
                openRoom(room)
                _uiState.update {
                    it.copy(
                        selectedTab = ChatHubTab.COMMUNITIES,
                        statusMessage = "Community \"${room.name}\" created!",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not create community.")
                }
            }
        }
    }

    fun joinOrOpenCommunity(room: ChatRoom) {
        if (room.memberUids.contains(currentUserId)) {
            openRoom(room)
            return
        }
        viewModelScope.launch {
            repository.joinPublicCommunity(room, _currentChatUser.value)
                .onSuccess { joined ->
                    openRoom(joined)
                    _uiState.update { it.copy(statusMessage = "Joined ${joined.name}!") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(statusMessage = err.localizedMessage ?: "Could not join community.")
                    }
                }
        }
    }

    fun updateRoomSettings(
        room: ChatRoom,
        name: String,
        description: String,
        onlyAdminsCanMessage: Boolean,
        onlyAdminsCanEditInfo: Boolean,
        membersCanInvite: Boolean,
        publicJoin: Boolean,
    ) {
        viewModelScope.launch {
            repository.updateRoomPermissionsAndInfo(
                room = room,
                currentUser = _currentChatUser.value,
                name = name,
                description = description,
                onlyAdminsCanMessage = onlyAdminsCanMessage,
                onlyAdminsCanEditInfo = onlyAdminsCanEditInfo,
                membersCanInvite = membersCanInvite,
                publicJoin = publicJoin,
            ).onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        activeRoomFallback = updated,
                        statusMessage = "Permissions & info updated!",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not update room settings.")
                }
            }
        }
    }

    fun setMemberTagInRoom(room: ChatRoom, targetUid: String, tag: String) {
        val cleanTag = tag.trim().take(24)
        val updatedTags = room.memberTags.toMutableMap().apply {
            if (cleanTag.isBlank()) remove(targetUid) else put(targetUid, cleanTag)
        }
        viewModelScope.launch {
            repository.updateRoomPermissionsAndInfo(
                room = room,
                currentUser = _currentChatUser.value,
                memberTags = updatedTags,
            ).onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        activeRoomFallback = updated,
                        statusMessage = if (cleanTag.isBlank()) "Member tag removed" else "Member tag set to [$cleanTag]",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not update member tag.")
                }
            }
        }
    }

    fun toggleMemberAdmin(room: ChatRoom, targetUid: String) {
        val currentAdmins = room.adminUids.toMutableList()
        val nowAdmin = if (currentAdmins.contains(targetUid)) {
            currentAdmins.remove(targetUid)
            false
        } else {
            currentAdmins.add(targetUid)
            true
        }
        viewModelScope.launch {
            repository.updateRoomPermissionsAndInfo(
                room = room,
                currentUser = _currentChatUser.value,
                adminUids = currentAdmins,
            ).onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        activeRoomFallback = updated,
                        statusMessage = if (nowAdmin) "Promoted to Admin" else "Removed Admin role",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not update admin role.")
                }
            }
        }
    }

    fun removeMemberFromRoom(room: ChatRoom, targetUid: String) {
        if (targetUid == room.createdBy || targetUid == currentUserId) return
        val updatedMembers = room.memberUids.filter { it != targetUid }
        val updatedAdmins = room.adminUids.filter { it != targetUid }
        val updatedNames = room.memberNames.toMutableMap().apply { remove(targetUid) }
        val updatedTags = room.memberTags.toMutableMap().apply { remove(targetUid) }
        viewModelScope.launch {
            repository.updateRoomPermissionsAndInfo(
                room = room,
                currentUser = _currentChatUser.value,
                memberUids = updatedMembers,
                adminUids = updatedAdmins,
                memberNames = updatedNames,
                memberTags = updatedTags,
            ).onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        activeRoomFallback = updated,
                        statusMessage = "Member removed",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not remove member.")
                }
            }
        }
    }

    fun inviteFriendsToRoom(room: ChatRoom, friendsToAdd: List<Friendship>) {
        if (friendsToAdd.isEmpty()) return
        val updatedMembers = room.memberUids.toMutableSet()
        val updatedNames = room.memberNames.toMutableMap()
        friendsToAdd.forEach { f ->
            val fUid = f.friendUid(currentUserId)
            updatedMembers.add(fUid)
            updatedNames[fUid] = f.friendName(currentUserId).take(100)
        }
        viewModelScope.launch {
            repository.updateRoomPermissionsAndInfo(
                room = room,
                currentUser = _currentChatUser.value,
                memberUids = updatedMembers.toList().sorted(),
                memberNames = updatedNames,
            ).onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        activeRoomFallback = updated,
                        statusMessage = "Added ${friendsToAdd.size} member(s)!",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.localizedMessage ?: "Could not add members.")
                }
            }
        }
    }

    fun leaveRoom(room: ChatRoom) {
        viewModelScope.launch {
            repository.leaveRoom(room, currentUserId)
                .onSuccess {
                    closeActiveRoom()
                    _uiState.update { it.copy(statusMessage = "Left ${room.name}") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(statusMessage = err.localizedMessage ?: "Could not leave room.")
                    }
                }
        }
    }

    // --- Friend Requests & Groups ---

    fun sendFriendRequest(targetUser: ChatUser) {
        viewModelScope.launch {
            repository.sendFriendRequest(_currentChatUser.value, targetUser)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Friend request sent to ${targetUser.effectiveName}") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Failed to send request.") }
                }
        }
    }

    fun acceptFriendRequest(request: FriendRequest) {
        viewModelScope.launch {
            repository.acceptFriendRequest(request)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "You and ${request.fromName} are now friends!") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Failed to accept request.") }
                }
        }
    }

    fun declineFriendRequest(request: FriendRequest) {
        viewModelScope.launch {
            repository.declineFriendRequest(request.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Request declined") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Failed to decline request.") }
                }
        }
    }

    fun cancelFriendRequest(request: FriendRequest) {
        viewModelScope.launch {
            repository.cancelFriendRequest(request.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Request cancelled") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Failed to cancel request.") }
                }
        }
    }

    fun startDirectChatWithFriend(friendship: Friendship) {
        viewModelScope.launch {
            repository.openOrCreateDirectChat(_currentChatUser.value, friendship)
                .onSuccess { room ->
                    openRoom(room)
                    _uiState.update { it.copy(selectedTab = ChatHubTab.CHATS) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Could not open chat.") }
                }
        }
    }

    fun createGroupChat(
        groupName: String,
        selectedFriends: List<Friendship>,
        onlyAdminsCanMessage: Boolean = false,
        onlyAdminsCanEditInfo: Boolean = true,
        membersCanInvite: Boolean = true,
    ) {
        viewModelScope.launch {
            repository.createGroupChat(
                currentUser = _currentChatUser.value,
                groupName = groupName,
                selectedFriends = selectedFriends,
                onlyAdminsCanMessage = onlyAdminsCanMessage,
                onlyAdminsCanEditInfo = onlyAdminsCanEditInfo,
                membersCanInvite = membersCanInvite,
            )
                .onSuccess { room ->
                    openRoom(room)
                    _uiState.update {
                        it.copy(
                            selectedTab = ChatHubTab.CHATS,
                            statusMessage = "Group \"${room.name}\" created!",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Could not create group.") }
                }
        }
    }

    // --- Messaging: Text (with Quote Replies & @Mentions), Photos, View-Once, Voice Notes ---

    fun sendTextMessage(room: ChatRoom, text: String, mentionedUids: List<String> = emptyList()) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val replyTarget = _uiState.value.replyingToMessage
        val detectedMentions = extractMentionedUids(room, clean, mentionedUids)
        _uiState.update { it.copy(replyingToMessage = null) }

        viewModelScope.launch {
            repository.sendMessage(
                room = room,
                sender = _currentChatUser.value,
                type = ChatMessageType.TEXT,
                text = clean,
                replyTo = replyTarget,
                mentionedUids = detectedMentions,
            ).onFailure { err ->
                _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Message failed to send.") }
            }
        }
    }

    fun sendPhotoFromPicker(room: ChatRoom, uri: Uri, oneTime: Boolean, caption: String = "") {
        val replyTarget = _uiState.value.replyingToMessage
        _uiState.update { it.copy(replyingToMessage = null) }
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingMedia = true) }
            val compressed = ChatMediaHelper.compressPickedPhotoToBase64(appContext, uri)
            compressed.fold(
                onSuccess = { b64 ->
                    repository.sendMessage(
                        room = room,
                        sender = _currentChatUser.value,
                        type = if (oneTime) ChatMessageType.ONE_TIME_PHOTO else ChatMessageType.PHOTO,
                        text = caption,
                        mediaBase64 = b64,
                        oneTime = oneTime,
                        replyTo = replyTarget,
                    ).onSuccess {
                        _uiState.update {
                            it.copy(
                                isSendingMedia = false,
                                statusMessage = if (oneTime) "View-Once photo sent" else null,
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isSendingMedia = false,
                                statusMessage = err.localizedMessage ?: "Failed to send photo.",
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSendingMedia = false,
                            statusMessage = err.localizedMessage ?: "Failed to process photo.",
                        )
                    }
                },
            )
        }
    }

    fun openOneTimePhoto(message: ChatMessage) {
        if (!message.oneTime) return
        if (message.consumed || message.mediaBase64.isBlank()) {
            _uiState.update { it.copy(statusMessage = "This View-Once photo has already been opened and deleted.") }
            return
        }
        if (message.senderId == currentUserId) {
            _uiState.update { it.copy(statusMessage = "Sent View-Once photo — only the recipient can open it once.") }
            return
        }
        _uiState.update { it.copy(activeOneTimePhoto = message) }
    }

    fun dismissAndConsumeOneTimePhoto() {
        val photo = _uiState.value.activeOneTimePhoto ?: return
        val roomId = _activeRoomQuery.value?.first ?: photo.roomId
        _uiState.update { it.copy(activeOneTimePhoto = null) }
        viewModelScope.launch {
            repository.consumeOneTimePhoto(roomId, photo)
        }
    }

    fun startVoiceRecording(room: ChatRoom) {
        stopVoicePlayback()
        voiceRecorder.startRecording()
            .onSuccess {
                _uiState.update { it.copy(isRecordingVoice = true, recordingElapsedMs = 0) }
                recordTimerJob?.cancel()
                recordTimerJob = viewModelScope.launch {
                    val startMs = System.currentTimeMillis()
                    while (isActive && _uiState.value.isRecordingVoice) {
                        val elapsed = (System.currentTimeMillis() - startMs).toInt()
                        _uiState.update { it.copy(recordingElapsedMs = elapsed) }
                        if (elapsed >= ChatMediaHelper.MAX_VOICE_DURATION_MS) {
                            stopAndSendVoiceRecording(room)
                            break
                        }
                        delay(150L)
                    }
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRecordingVoice = false,
                        statusMessage = err.localizedMessage ?: "Could not start voice recording.",
                    )
                }
            }
    }

    fun stopAndSendVoiceRecording(room: ChatRoom) {
        if (!_uiState.value.isRecordingVoice) return
        recordTimerJob?.cancel()
        recordTimerJob = null
        val replyTarget = _uiState.value.replyingToMessage
        _uiState.update { it.copy(isRecordingVoice = false, isSendingMedia = true, replyingToMessage = null) }
        viewModelScope.launch {
            voiceRecorder.stopAndEncode().fold(
                onSuccess = { (b64, durationMs) ->
                    repository.sendMessage(
                        room = room,
                        sender = _currentChatUser.value,
                        type = ChatMessageType.VOICE,
                        mediaBase64 = b64,
                        mediaDurationMs = durationMs,
                        replyTo = replyTarget,
                    ).onFailure { err ->
                        _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Failed to send voice note.") }
                    }
                    _uiState.update { it.copy(isSendingMedia = false, recordingElapsedMs = 0) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSendingMedia = false,
                            recordingElapsedMs = 0,
                            statusMessage = err.localizedMessage ?: "Voice note cancelled.",
                        )
                    }
                },
            )
        }
    }

    fun cancelVoiceRecording() {
        recordTimerJob?.cancel()
        recordTimerJob = null
        voiceRecorder.cancelRecording()
        _uiState.update { it.copy(isRecordingVoice = false, recordingElapsedMs = 0) }
    }

    fun toggleVoicePlayback(message: ChatMessage) {
        if (_uiState.value.playingVoiceMessageId == message.id) {
            stopVoicePlayback()
            return
        }
        stopVoicePlayback()
        _uiState.update { it.copy(playingVoiceMessageId = message.id, playingVoiceProgress = 0f) }
        voicePlayer.playBase64(
            base64 = message.mediaBase64,
            onPreparedDuration = { totalMs ->
                voiceProgressJob?.cancel()
                voiceProgressJob = viewModelScope.launch {
                    val safeTotal = totalMs.coerceAtLeast(1)
                    while (isActive && _uiState.value.playingVoiceMessageId == message.id) {
                        val pos = voicePlayer.currentPositionMs()
                        _uiState.update {
                            it.copy(playingVoiceProgress = (pos.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f))
                        }
                        delay(100L)
                    }
                }
            },
            onComplete = {
                voiceProgressJob?.cancel()
                _uiState.update { it.copy(playingVoiceMessageId = null, playingVoiceProgress = 0f) }
            },
            onError = { err ->
                voiceProgressJob?.cancel()
                _uiState.update {
                    it.copy(
                        playingVoiceMessageId = null,
                        playingVoiceProgress = 0f,
                        statusMessage = err,
                    )
                }
            },
        )
    }

    fun stopVoicePlayback() {
        voiceProgressJob?.cancel()
        voiceProgressJob = null
        voicePlayer.stop()
        _uiState.update { it.copy(playingVoiceMessageId = null, playingVoiceProgress = 0f) }
    }

    private fun extractMentionedUids(
        room: ChatRoom,
        text: String,
        explicitUids: List<String>,
    ): List<String> {
        val result = explicitUids.toMutableSet()
        val lower = text.lowercase()
        room.memberNames.forEach { (uid, name) ->
            val token = "@${name.trim().lowercase()}"
            if (name.isNotBlank() && lower.contains(token)) {
                result.add(uid)
            }
        }
        return result.toList().take(30)
    }

    override fun onCleared() {
        super.onCleared()
        onActiveRoomChanged(null)
        cancelVoiceRecording()
        stopVoicePlayback()
    }
}
