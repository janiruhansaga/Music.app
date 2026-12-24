package com.example.chat

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.chat.archive.ChatArchiveStats
import com.example.chat.archive.ChatArchiveStore
import com.example.chat.archive.ChatDriveBackupConfig
import com.example.chat.archive.DriveAuthOutcome
import com.example.chat.archive.GoogleDriveChatBackupManager
import com.example.chat.archive.RemoteDriveBackupInfo
import com.example.security.SafeUrlValidator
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class DrivePendingAction { CONNECT_AND_CHECK, BACKUP, RESTORE, DELETE_REMOTE }

data class DriveBackupUiState(
    val config: ChatDriveBackupConfig = ChatDriveBackupConfig(),
    val localArchivedMessageCount: Int = 0,
    val archiveStats: ChatArchiveStats = ChatArchiveStats(),
    val isWorking: Boolean = false,
    val pendingConsentIntent: PendingIntent? = null,
    val pendingAction: DrivePendingAction? = null,
    val pendingPassphrase: String? = null,
    val lastError: String? = null,
    val lastSuccessNote: String? = null,
    val remoteBackupFoundBytes: Long? = null,
    val availableRestoreBackup: RemoteDriveBackupInfo? = null,
    val isRestoringFromPrompt: Boolean = false,
    val restorePromptError: String? = null,
)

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
    private val archiveStore = ChatArchiveStore(appContext, currentUserId)
    private val driveBackupManager = GoogleDriveChatBackupManager(appContext)
    private var recordTimerJob: Job? = null
    private var voiceProgressJob: Job? = null
    private var autoDriveBackupJob: Job? = null
    private val relayCleanupInFlight = HashSet<String>()
    private val oneTimeConsumptionInFlight = HashSet<String>()
    private var sessionDrivePassphrase: String? = null

    @Volatile
    private var multiDeviceSyncActive: Boolean = false

    fun setMultiDeviceSyncActive(active: Boolean) {
        multiDeviceSyncActive = active
    }

    private val _driveBackupState = MutableStateFlow(DriveBackupUiState())
    val driveBackupState: StateFlow<DriveBackupUiState> = _driveBackupState.asStateFlow()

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
                val roomId = target.first
                val isPublicCommunity = target.second
                val liveFlow = repository.observeMessages(
                    roomId = roomId,
                    currentUserId = currentUserId,
                    isPublicCommunity = isPublicCommunity,
                ).onEach { liveList ->
                    if (liveList.isNotEmpty()) {
                        viewModelScope.launch {
                            archiveAndCleanupLiveMessages(roomId, liveList)
                        }
                    }
                }.catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(emptyList())
                }
                val archivedFlow = archiveStore.observeRoomMessages(
                    ownerUid = currentUserId,
                    roomId = roomId,
                ).catch { emit(emptyList()) }

                combine(archivedFlow, liveFlow) { archived, live ->
                    val merged = LinkedHashMap<String, ChatMessage>(archived.size + live.size)
                    archived.forEach { msg ->
                        if (!msg.oneTime && msg.parsedType != ChatMessageType.ONE_TIME_PHOTO) {
                            merged[msg.id] = msg
                        }
                    }
                    // Live Firestore entries overlay archived copies (preserves live View-Once consumed state)
                    live.forEach { msg -> merged[msg.id] = msg }
                    merged.values.sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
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
            driveBackupManager.observeConfig(currentUserId).collect { driveCfg ->
                _driveBackupState.update { it.copy(config = driveCfg) }
            }
        }
        viewModelScope.launch {
            archiveStore.observeArchivedCount(currentUserId).collect { count ->
                _driveBackupState.update { it.copy(localArchivedMessageCount = count) }
            }
        }
        viewModelScope.launch {
            archiveStore.observeArchiveStats(currentUserId).collect { stats ->
                _driveBackupState.update { it.copy(archiveStats = stats) }
            }
        }
        viewModelScope.launch {
            repository.syncCurrentChatUser(initialFirebaseUser).onSuccess { synced ->
                _currentChatUser.value = synced
            }
        }
        viewModelScope.launch {
            archiveStore.ensureLegacyMigrated(currentUserId)
            checkForAvailableCloudRestoreOnSignIn()
        }
    }

    private suspend fun checkForAvailableCloudRestoreOnSignIn() {
        val outcome = driveBackupManager.requestDriveAuthorization()
        if (outcome !is DriveAuthOutcome.Authorized) return
        val remote = driveBackupManager.inspectRemoteBackup(outcome.accessToken, currentUserId).getOrNull()
            ?: return
        if (!remote.integrityVerified || remote.messageCount <= 0) return

        val localCount = archiveStore.getArchivedCount(currentUserId)
        val dismissed = driveBackupManager.wasRestorePromptDismissed(currentUserId, remote.updatedAtMs)
        // Automatically prompt when local device has no chat history (new phone / reinstall / cleared data)
        // or when a verified newer cloud backup exists and hasn't been dismissed for this timestamp.
        if (localCount == 0 && !dismissed) {
            _driveBackupState.update {
                it.copy(
                    remoteBackupFoundBytes = remote.sizeBytes,
                    availableRestoreBackup = remote,
                    restorePromptError = null,
                )
            }
        } else {
            _driveBackupState.update {
                it.copy(remoteBackupFoundBytes = remote.sizeBytes)
            }
        }
    }

    fun dismissRestoreAvailablePrompt() {
        val backup = _driveBackupState.value.availableRestoreBackup
        _driveBackupState.update {
            it.copy(
                availableRestoreBackup = null,
                isRestoringFromPrompt = false,
                restorePromptError = null,
            )
        }
        if (backup != null && backup.updatedAtMs > 0L) {
            viewModelScope.launch {
                driveBackupManager.markRestorePromptDismissed(currentUserId, backup.updatedAtMs)
            }
        }
    }

    fun restoreFromAvailablePrompt(passphrase: String?) {
        val backup = _driveBackupState.value.availableRestoreBackup ?: return
        if (_driveBackupState.value.isRestoringFromPrompt) return
        val cleanPass = passphrase?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPass != null) sessionDrivePassphrase = cleanPass

        _driveBackupState.update {
            it.copy(isRestoringFromPrompt = true, restorePromptError = null)
        }
        viewModelScope.launch {
            val authOutcome = driveBackupManager.requestDriveAuthorization()
            if (authOutcome !is DriveAuthOutcome.Authorized) {
                _driveBackupState.update {
                    it.copy(
                        isRestoringFromPrompt = false,
                        restorePromptError = "Please sign in with Google to restore your backup.",
                    )
                }
                return@launch
            }
            driveBackupManager.restoreBackup(
                accessToken = authOutcome.accessToken,
                ownerUid = currentUserId,
                passphrase = cleanPass,
            ).fold(
                onSuccess = { restored ->
                    val imported = archiveStore.importRestoredMessages(currentUserId, restored.messages)
                    if (backup.updatedAtMs > 0L) {
                        driveBackupManager.markRestorePromptDismissed(currentUserId, backup.updatedAtMs)
                    }
                    val msg = "Restored $imported chat messages from your cloud backup."
                    _driveBackupState.update {
                        it.copy(
                            availableRestoreBackup = null,
                            isRestoringFromPrompt = false,
                            restorePromptError = null,
                            remoteBackupFoundBytes = restored.fileSizeBytes,
                            lastSuccessNote = msg,
                        )
                    }
                    _uiState.update { it.copy(statusMessage = msg) }
                },
                onFailure = { err ->
                    _driveBackupState.update {
                        it.copy(
                            isRestoringFromPrompt = false,
                            restorePromptError = err.localizedMessage ?: "Failed to restore chat backup.",
                        )
                    }
                },
            )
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

    fun changePasscode(
        currentPasscode: String,
        newPasscode: String,
        confirmPasscode: String,
        enableBiometric: Boolean,
    ) {
        val trimmedNew = newPasscode.trim()
        if (trimmedNew.length < 4) {
            _uiState.update { it.copy(statusMessage = "New password / PIN must be at least 4 characters.") }
            return
        }
        if (trimmedNew != confirmPasscode.trim()) {
            _uiState.update { it.copy(statusMessage = "New passwords do not match.") }
            return
        }
        viewModelScope.launch {
            lockManager.changePasscode(
                currentPasscode = currentPasscode,
                newPasscode = trimmedNew,
                enableBiometric = enableBiometric,
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        lockError = null,
                        statusMessage = "Chat lock password updated!",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        statusMessage = err.localizedMessage ?: "Current password / PIN is incorrect.",
                    )
                }
            }
        }
    }

    fun unlockWithPasscode(candidate: String) {
        viewModelScope.launch {
            when (val result = lockManager.verifyPasscodeDetailed(candidate)) {
                is PasscodeVerifyResult.Success -> {
                    _uiState.update { it.copy(isUnlocked = true, lockError = null) }
                }
                is PasscodeVerifyResult.LockedOut -> {
                    _uiState.update {
                        it.copy(
                            lockError = "Too many failed attempts. Try again in ${result.remainingSeconds} seconds.",
                        )
                    }
                }
                is PasscodeVerifyResult.Invalid -> {
                    val hint = if (result.attemptsUntilLockout in 1..2) {
                        " (${result.attemptsUntilLockout} attempt${if (result.attemptsUntilLockout == 1) "" else "s"} left before cooldown)"
                    } else {
                        ""
                    }
                    _uiState.update {
                        it.copy(lockError = "Incorrect password / PIN. Try again.$hint")
                    }
                }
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
        sessionDrivePassphrase = null
        consumeActiveOneTimePhotoAtomically()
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

    /**
     * Invoked when the app moves to the background (ON_STOP) so unlocked chat sessions,
     * in-memory backup passphrases, and active View-Once photos are immediately secured.
     */
    fun onAppBackgrounded() {
        sessionDrivePassphrase = null
        consumeActiveOneTimePhotoAtomically()
        if (_uiState.value.isUnlocked) {
            lockVaultNow()
        }
    }

    /**
     * Complete in-memory teardown invoked before Google Sign-Out.
     * Cloud backups remain completely preserved.
     */
    fun onSignOutTeardown() {
        autoDriveBackupJob?.cancel()
        autoDriveBackupJob = null
        sessionDrivePassphrase = null
        relayCleanupInFlight.clear()
        oneTimeConsumptionInFlight.clear()
        lockVaultNow()
        _driveBackupState.update {
            it.copy(
                availableRestoreBackup = null,
                isRestoringFromPrompt = false,
                restorePromptError = null,
                pendingPassphrase = null,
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
            ).onSuccess { sentMsg ->
                persistOwnSentMessageAndScheduleBackup(sentMsg)
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "Message failed to send.") }
            }
        }
    }

    fun sendPhotoFromPicker(room: ChatRoom, uri: Uri, oneTime: Boolean, caption: String = "") {
        val replyTarget = _uiState.value.replyingToMessage
        _uiState.update { it.copy(replyingToMessage = null) }
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingMedia = true) }
            // Preserve animated GIFs when picked from gallery (unless View-Once is enabled)
            if (!oneTime && ChatMediaHelper.isGifUri(appContext, uri)) {
                val encodedGif = ChatMediaHelper.encodePickedGifToBase64(appContext, uri)
                if (encodedGif.isSuccess) {
                    repository.sendMessage(
                        room = room,
                        sender = _currentChatUser.value,
                        type = ChatMessageType.GIF,
                        text = caption,
                        mediaBase64 = encodedGif.getOrThrow(),
                        replyTo = replyTarget,
                    ).onSuccess { sentMsg ->
                        persistOwnSentMessageAndScheduleBackup(sentMsg)
                        _uiState.update { it.copy(isSendingMedia = false) }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isSendingMedia = false,
                                statusMessage = err.localizedMessage ?: "Failed to send GIF.",
                            )
                        }
                    }
                    return@launch
                }
            }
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
                    ).onSuccess { sentMsg ->
                        // View-Once photos are strictly excluded inside persistOwnSentMessageAndScheduleBackup
                        persistOwnSentMessageAndScheduleBackup(sentMsg)
                        _uiState.update {
                            it.copy(
                                isSendingMedia = false,
                                statusMessage = if (oneTime) "View-Once photo sent (never backed up)" else null,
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

    fun sendGifByUrl(room: ChatRoom, gifUrl: String, caption: String = "") {
        val cleanUrl = gifUrl.trim()
        if (!SafeUrlValidator.isAllowedChatGifUrl(cleanUrl)) {
            _uiState.update { it.copy(statusMessage = "Only verified built-in GIF sources are supported.") }
            return
        }
        val replyTarget = _uiState.value.replyingToMessage
        _uiState.update { it.copy(replyingToMessage = null, isSendingMedia = true) }
        viewModelScope.launch {
            repository.sendMessage(
                room = room,
                sender = _currentChatUser.value,
                type = ChatMessageType.GIF,
                text = caption,
                mediaUrl = cleanUrl,
                replyTo = replyTarget,
            ).onSuccess { sentMsg ->
                persistOwnSentMessageAndScheduleBackup(sentMsg)
                _uiState.update { it.copy(isSendingMedia = false) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSendingMedia = false,
                        statusMessage = err.localizedMessage ?: "Failed to send GIF.",
                    )
                }
            }
        }
    }

    fun sendGifFromPicker(room: ChatRoom, uri: Uri, caption: String = "") {
        val replyTarget = _uiState.value.replyingToMessage
        _uiState.update { it.copy(replyingToMessage = null, isSendingMedia = true) }
        viewModelScope.launch {
            ChatMediaHelper.encodePickedGifToBase64(appContext, uri).fold(
                onSuccess = { b64 ->
                    repository.sendMessage(
                        room = room,
                        sender = _currentChatUser.value,
                        type = ChatMessageType.GIF,
                        text = caption,
                        mediaBase64 = b64,
                        replyTo = replyTarget,
                    ).onSuccess { sentMsg ->
                        persistOwnSentMessageAndScheduleBackup(sentMsg)
                        _uiState.update { it.copy(isSendingMedia = false) }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isSendingMedia = false,
                                statusMessage = err.localizedMessage ?: "Failed to send GIF.",
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSendingMedia = false,
                            statusMessage = err.localizedMessage ?: "Could not load GIF.",
                        )
                    }
                },
            )
        }
    }

    fun toggleMessageReaction(room: ChatRoom, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            repository.toggleMessageReaction(room.id, message, emoji).onSuccess { updatedReactions ->
                archiveStore.updateMessageReactions(currentUserId, message.id, updatedReactions)
            }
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
        // Snapshot the photo in memory for this single view and atomically burn it on the server
        // immediately so force-closing, backgrounding, or re-opening cannot bypass View-Once.
        _uiState.update { it.copy(activeOneTimePhoto = message) }
        val roomId = _activeRoomQuery.value?.first ?: message.roomId
        triggerAtomicOneTimeConsume(roomId, message)
    }

    fun dismissAndConsumeOneTimePhoto() {
        consumeActiveOneTimePhotoAtomically()
    }

    private fun consumeActiveOneTimePhotoAtomically() {
        val photo = _uiState.value.activeOneTimePhoto ?: return
        val roomId = _activeRoomQuery.value?.first ?: photo.roomId
        _uiState.update { it.copy(activeOneTimePhoto = null) }
        triggerAtomicOneTimeConsume(roomId, photo)
    }

    private fun triggerAtomicOneTimeConsume(roomId: String, photo: ChatMessage) {
        if (photo.id.isBlank() || roomId.isBlank()) return
        if (!oneTimeConsumptionInFlight.add(photo.id)) return
        viewModelScope.launch {
            repository.consumeOneTimePhoto(roomId, photo).onFailure {
                // Allow retry on transient failure if still unconsumed
                oneTimeConsumptionInFlight.remove(photo.id)
            }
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
                    ).onSuccess { sentMsg ->
                        persistOwnSentMessageAndScheduleBackup(sentMsg)
                    }.onFailure { err ->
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

    // --- Personal Google Drive Storage (appDataFolder) & Private Relay Auto-Cleanup ---

    private suspend fun persistOwnSentMessageAndScheduleBackup(msg: ChatMessage) {
        if (msg.oneTime || msg.parsedType == ChatMessageType.ONE_TIME_PHOTO) return
        val persisted = archiveStore.archiveNonOneTimeMessages(currentUserId, listOf(msg))
        if (persisted.isNotEmpty()) {
            scheduleSilentDriveAutoBackupIfEnabled()
        }
    }

    private suspend fun archiveAndCleanupLiveMessages(
        roomId: String,
        liveMessages: List<ChatMessage>,
    ) {
        val persisted = archiveStore.archiveNonOneTimeMessages(currentUserId, liveMessages)
        if (persisted.isEmpty()) return

        val room = chatRooms.value.firstOrNull { it.id == roomId }
            ?: _uiState.value.activeRoomFallback?.takeIf { it.id == roomId }

        val cfg = _driveBackupState.value.config
        // When 2 devices are logged into the same account, preserve private relay messages in
        // Firestore so the second device can receive and archive them without losing messages.
        if (room != null && !room.community && !room.publicJoin && cfg.autoCleanRelayEnabled && !multiDeviceSyncActive) {
            persisted.forEach { msg ->
                if (!msg.oneTime && !msg.publicCommunity && msg.memberUids.contains(currentUserId)) {
                    val alreadyArchivedByMe = msg.archivedBy.contains(currentUserId)
                    val allAlreadyArchived = msg.memberUids.isNotEmpty() &&
                        msg.memberUids.all { msg.archivedBy.contains(it) }
                    if (!alreadyArchivedByMe || allAlreadyArchived) {
                        val dedupeKey = "${msg.id}_${msg.archivedBy.size}"
                        if (relayCleanupInFlight.add(dedupeKey)) {
                            repository.acknowledgeArchivedAndCleanupRelay(room, msg)
                        }
                    }
                }
            }
        }

        scheduleSilentDriveAutoBackupIfEnabled()
    }

    private fun scheduleSilentDriveAutoBackupIfEnabled() {
        val cfg = _driveBackupState.value.config
        if (!cfg.driveConnected || !cfg.autoBackupEnabled) return
        // If user previously encrypted their Drive backup with a passphrase and hasn't unlocked it
        // in this session, skip silent overwrite so we never downgrade their encryption.
        if (cfg.lastBackupEncrypted && sessionDrivePassphrase.isNullOrBlank()) return

        autoDriveBackupJob?.cancel()
        autoDriveBackupJob = viewModelScope.launch {
            delay(8_000L)
            val outcome = driveBackupManager.requestDriveAuthorization()
            if (outcome is DriveAuthOutcome.Authorized) {
                val exportable = archiveStore.getAllExportableMessages(currentUserId)
                if (exportable.isNotEmpty()) {
                    val latestCfg = _driveBackupState.value.config
                    driveBackupManager.uploadBackup(
                        accessToken = outcome.accessToken,
                        ownerUid = currentUserId,
                        messages = exportable,
                        passphrase = sessionDrivePassphrase,
                        includePhotosAndGifs = latestCfg.includePhotosAndGifs,
                        includeVoiceNotes = latestCfg.includeVoiceNotes,
                    )
                }
            }
        }
    }

    fun connectGoogleDrive() {
        triggerDriveAction(DrivePendingAction.CONNECT_AND_CHECK, passphrase = null)
    }

    fun backupChatsToGoogleDrive(passphrase: String? = null) {
        val cleanPass = passphrase?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPass != null) sessionDrivePassphrase = cleanPass
        triggerDriveAction(DrivePendingAction.BACKUP, passphrase = cleanPass)
    }

    fun restoreChatsFromGoogleDrive(passphrase: String? = null) {
        val cleanPass = passphrase?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPass != null) sessionDrivePassphrase = cleanPass
        triggerDriveAction(DrivePendingAction.RESTORE, passphrase = cleanPass)
    }

    fun deleteGoogleDriveBackup() {
        triggerDriveAction(DrivePendingAction.DELETE_REMOTE, passphrase = null)
    }

    fun toggleDriveAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            driveBackupManager.setAutoBackupEnabled(currentUserId, enabled)
            _uiState.update {
                it.copy(
                    statusMessage = if (enabled) {
                        "Auto-backup enabled"
                    } else {
                        "Auto-backup paused (manual backup still available)"
                    },
                )
            }
        }
    }

    fun toggleBackupIncludePhotosAndGifs(enabled: Boolean) {
        viewModelScope.launch {
            driveBackupManager.setIncludePhotosAndGifs(currentUserId, enabled)
        }
    }

    fun toggleBackupIncludeVoiceNotes(enabled: Boolean) {
        viewModelScope.launch {
            driveBackupManager.setIncludeVoiceNotes(currentUserId, enabled)
        }
    }

    fun toggleRelayAutoCleanup(enabled: Boolean) {
        viewModelScope.launch {
            driveBackupManager.setAutoCleanRelayEnabled(currentUserId, enabled)
            _uiState.update {
                it.copy(
                    statusMessage = if (enabled) {
                        "Private chats auto-clear from relay once saved to each member's device"
                    } else {
                        "Relay auto-cleanup paused"
                    },
                )
            }
        }
    }

    fun clearDriveFeedback() {
        _driveBackupState.update { it.copy(lastError = null, lastSuccessNote = null) }
    }

    fun onDriveConsentLaunched() {
        _driveBackupState.update { it.copy(pendingConsentIntent = null) }
    }

    fun onDriveConsentResult(data: Intent?) {
        val pendingAction = _driveBackupState.value.pendingAction ?: DrivePendingAction.CONNECT_AND_CHECK
        val pendingPass = _driveBackupState.value.pendingPassphrase
        _driveBackupState.update {
            it.copy(pendingConsentIntent = null, pendingAction = null, pendingPassphrase = null)
        }

        val tokenResult = driveBackupManager.extractAccessTokenFromConsentResult(data)
        tokenResult.fold(
            onSuccess = { token ->
                viewModelScope.launch {
                    executeDriveActionWithToken(token, pendingAction, pendingPass)
                }
            },
            onFailure = { err ->
                _driveBackupState.update {
                    it.copy(
                        isWorking = false,
                        lastError = err.localizedMessage ?: "Google Drive permission was not granted.",
                    )
                }
            },
        )
    }

    private fun triggerDriveAction(action: DrivePendingAction, passphrase: String?) {
        if (_driveBackupState.value.isWorking) return
        _driveBackupState.update {
            it.copy(
                isWorking = true,
                lastError = null,
                lastSuccessNote = null,
                pendingAction = action,
                pendingPassphrase = passphrase,
            )
        }
        viewModelScope.launch {
            when (val authOutcome = driveBackupManager.requestDriveAuthorization()) {
                is DriveAuthOutcome.Authorized -> {
                    _driveBackupState.update { it.copy(pendingAction = null, pendingPassphrase = null) }
                    executeDriveActionWithToken(authOutcome.accessToken, action, passphrase)
                }

                is DriveAuthOutcome.NeedsUserConsent -> {
                    _driveBackupState.update {
                        it.copy(
                            isWorking = false,
                            pendingConsentIntent = authOutcome.pendingIntent,
                        )
                    }
                }

                is DriveAuthOutcome.Failed -> {
                    _driveBackupState.update {
                        it.copy(
                            isWorking = false,
                            pendingAction = null,
                            pendingPassphrase = null,
                            lastError = authOutcome.message,
                        )
                    }
                }
            }
        }
    }

    private suspend fun executeDriveActionWithToken(
        accessToken: String,
        action: DrivePendingAction,
        passphrase: String?,
    ) {
        _driveBackupState.update { it.copy(isWorking = true, lastError = null, lastSuccessNote = null) }
        when (action) {
            DrivePendingAction.CONNECT_AND_CHECK -> {
                driveBackupManager.inspectRemoteBackup(accessToken, currentUserId).fold(
                    onSuccess = { remote ->
                        val note = if (remote != null) {
                            "Google Drive connected! Existing private backup found (${formatBytesShort(remote.sizeBytes)})."
                        } else {
                            "Google Drive connected! Your private chats will use your own hidden Drive folder."
                        }
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                remoteBackupFoundBytes = remote?.sizeBytes,
                                lastSuccessNote = note,
                            )
                        }
                        _uiState.update { it.copy(statusMessage = "Google Drive chat storage connected!") }
                    },
                    onFailure = { err ->
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                lastError = err.localizedMessage ?: "Could not inspect Google Drive.",
                            )
                        }
                    },
                )
            }

            DrivePendingAction.BACKUP -> {
                val exportable = archiveStore.getAllExportableMessages(currentUserId)
                if (exportable.isEmpty()) {
                    _driveBackupState.update {
                        it.copy(
                            isWorking = false,
                            lastSuccessNote = "Connected! No normal chat messages to back up yet (View-Once photos are never backed up).",
                        )
                    }
                    return
                }
                val cfg = _driveBackupState.value.config
                driveBackupManager.uploadBackup(
                    accessToken = accessToken,
                    ownerUid = currentUserId,
                    messages = exportable,
                    passphrase = passphrase,
                    includePhotosAndGifs = cfg.includePhotosAndGifs,
                    includeVoiceNotes = cfg.includeVoiceNotes,
                ).fold(
                    onSuccess = { info ->
                        val mediaSummary = when {
                            info.includedPhotoGifCount > 0 || info.includedVoiceCount > 0 ->
                                "incl. ${info.includedPhotoGifCount} photos/GIFs & ${info.includedVoiceCount} voice notes"
                            !cfg.includePhotosAndGifs && !cfg.includeVoiceNotes ->
                                "messages only (media excluded)"
                            else -> "text messages"
                        }
                        val encLabel = if (!passphrase.isNullOrBlank()) " • AES-256" else ""
                        val msg = "Backed up ${info.messageCount} msgs ($mediaSummary • ${formatBytesShort(info.sizeBytes)}$encLabel)."
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                remoteBackupFoundBytes = info.sizeBytes,
                                lastSuccessNote = msg,
                            )
                        }
                        _uiState.update { it.copy(statusMessage = msg) }
                    },
                    onFailure = { err ->
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                lastError = err.localizedMessage ?: "Cloud chat backup failed.",
                            )
                        }
                    },
                )
            }

            DrivePendingAction.RESTORE -> {
                driveBackupManager.restoreBackup(
                    accessToken = accessToken,
                    ownerUid = currentUserId,
                    passphrase = passphrase,
                ).fold(
                    onSuccess = { restored ->
                        val imported = archiveStore.importRestoredMessages(currentUserId, restored.messages)
                        val msg = "Restored $imported messages from your Google Drive (${formatBytesShort(restored.fileSizeBytes)})."
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                remoteBackupFoundBytes = restored.fileSizeBytes,
                                lastSuccessNote = msg,
                            )
                        }
                        _uiState.update { it.copy(statusMessage = msg) }
                    },
                    onFailure = { err ->
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                lastError = err.localizedMessage ?: "Restore from Google Drive failed.",
                            )
                        }
                    },
                )
            }

            DrivePendingAction.DELETE_REMOTE -> {
                driveBackupManager.deleteRemoteBackup(accessToken, currentUserId).fold(
                    onSuccess = { deleted ->
                        val msg = if (deleted) {
                            "Deleted your JH Music chat backup from Google Drive."
                        } else {
                            "No backup file was stored in your Google Drive."
                        }
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                remoteBackupFoundBytes = null,
                                lastSuccessNote = msg,
                            )
                        }
                        _uiState.update { it.copy(statusMessage = msg) }
                    },
                    onFailure = { err ->
                        _driveBackupState.update {
                            it.copy(
                                isWorking = false,
                                lastError = err.localizedMessage ?: "Could not delete Drive backup.",
                            )
                        }
                    },
                )
            }
        }
    }

    private fun formatBytesShort(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(java.util.Locale.US, "%.2f MB", mb)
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
        autoDriveBackupJob?.cancel()
        sessionDrivePassphrase = null
        onActiveRoomChanged(null)
        cancelVoiceRecording()
        stopVoicePlayback()
    }
}
