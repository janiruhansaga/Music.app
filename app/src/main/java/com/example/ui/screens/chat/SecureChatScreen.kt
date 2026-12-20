package com.example.ui.screens.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chat.ChatViewModel
import com.example.data.cloud.ListeningPresence

/**
 * Top-level entry composable for the Secure Chat tab when the user is signed in with Google.
 * Renders the Password/Biometric Vault Lock screen until unlocked, then opens [ChatHubScreen]
 * along with Google Drive Private Backup, Profile/Nickname/Privacy, Create Community, and Vault Security dialogs.
 */
@Composable
fun SecureChatTabContent(
    chatViewModel: ChatViewModel,
    friendsListening: Map<String, ListeningPresence> = emptyMap(),
    shareListeningActivity: Boolean = true,
    onToggleShareListeningActivity: (Boolean) -> Unit = {},
    onPlayFriendSong: (ListeningPresence) -> Unit = {},
) {
    val currentUser by chatViewModel.currentChatUser.collectAsStateWithLifecycle()
    val uiState by chatViewModel.uiState.collectAsStateWithLifecycle()
    val driveState by chatViewModel.driveBackupState.collectAsStateWithLifecycle()
    val directoryUsers by chatViewModel.directoryUsers.collectAsStateWithLifecycle()
    val friendRequests by chatViewModel.friendRequests.collectAsStateWithLifecycle()
    val friendships by chatViewModel.friendships.collectAsStateWithLifecycle()
    val chatRooms by chatViewModel.chatRooms.collectAsStateWithLifecycle()
    val publicCommunities by chatViewModel.publicCommunities.collectAsStateWithLifecycle()
    val incomingPendingCount by chatViewModel.incomingPendingCount.collectAsStateWithLifecycle()

    var showSecurityDialog by remember { mutableStateOf(false) }
    var showProfilePrivacyDialog by remember { mutableStateOf(false) }
    var showCreateCommunityDialog by remember { mutableStateOf(false) }
    var showDriveBackupDialog by remember { mutableStateOf(false) }

    val driveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        chatViewModel.onDriveConsentResult(result.data)
    }

    LaunchedEffect(driveState.pendingConsentIntent) {
        val pending = driveState.pendingConsentIntent ?: return@LaunchedEffect
        chatViewModel.onDriveConsentLaunched()
        runCatching {
            driveConsentLauncher.launch(
                IntentSenderRequest.Builder(pending.intentSender).build(),
            )
        }.onFailure {
            chatViewModel.onDriveConsentResult(null)
        }
    }

    if (!uiState.isUnlocked) {
        ChatLockScreen(
            lockConfig = uiState.lockConfig,
            biometricAvailable = uiState.biometricAvailable,
            lockManager = chatViewModel.lockManager,
            lockError = uiState.lockError,
            onCreatePasscode = chatViewModel::createPasscode,
            onUnlockWithPasscode = chatViewModel::unlockWithPasscode,
            onBiometricUnlocked = chatViewModel::onBiometricUnlocked,
            onBiometricError = chatViewModel::onBiometricError,
            onClearError = chatViewModel::clearLockError,
        )
    } else {
        ChatHubScreen(
            currentUser = currentUser,
            selectedTab = uiState.selectedTab,
            peopleSearchQuery = uiState.peopleSearchQuery,
            directoryUsers = directoryUsers,
            friendRequests = friendRequests,
            friendships = friendships,
            friendsListening = friendsListening,
            chatRooms = chatRooms,
            publicCommunities = publicCommunities,
            incomingPendingCount = incomingPendingCount,
            isDriveBackupConnected = driveState.config.driveConnected,
            onSelectTab = chatViewModel::selectTab,
            onPeopleSearchChange = chatViewModel::updatePeopleSearch,
            onSendFriendRequest = chatViewModel::sendFriendRequest,
            onAcceptFriendRequest = chatViewModel::acceptFriendRequest,
            onDeclineFriendRequest = chatViewModel::declineFriendRequest,
            onCancelFriendRequest = chatViewModel::cancelFriendRequest,
            onStartDirectChat = chatViewModel::startDirectChatWithFriend,
            onPlayFriendSong = onPlayFriendSong,
            onOpenRoom = chatViewModel::openRoom,
            onOpenOfficialCommunity = chatViewModel::openOfficialDeveloperCommunity,
            onJoinOrOpenCommunity = chatViewModel::joinOrOpenCommunity,
            onCreateGroup = { groupName, selected, adminOnly ->
                chatViewModel.createGroupChat(
                    groupName = groupName,
                    selectedFriends = selected,
                    onlyAdminsCanMessage = adminOnly,
                )
            },
            onOpenCreateCommunity = { showCreateCommunityDialog = true },
            onOpenDriveBackup = {
                chatViewModel.clearDriveFeedback()
                showDriveBackupDialog = true
            },
            onOpenProfilePrivacy = { showProfilePrivacyDialog = true },
            onLockNow = chatViewModel::lockVaultNow,
        )

        if (showDriveBackupDialog) {
            ChatGoogleDriveBackupDialog(
                state = driveState,
                userEmail = currentUser.emailLower,
                onConnectDrive = chatViewModel::connectGoogleDrive,
                onBackupNow = chatViewModel::backupChatsToGoogleDrive,
                onRestoreNow = chatViewModel::restoreChatsFromGoogleDrive,
                onDeleteRemoteBackup = chatViewModel::deleteGoogleDriveBackup,
                onToggleAutoBackup = chatViewModel::toggleDriveAutoBackup,
                onToggleIncludePhotosAndGifs = chatViewModel::toggleBackupIncludePhotosAndGifs,
                onToggleIncludeVoiceNotes = chatViewModel::toggleBackupIncludeVoiceNotes,
                onToggleAutoCleanRelay = chatViewModel::toggleRelayAutoCleanup,
                onDismiss = { showDriveBackupDialog = false },
            )
        }

        if (showProfilePrivacyDialog) {
            ChatProfilePrivacyDialog(
                currentUser = currentUser,
                hideNotificationPreview = uiState.lockConfig.hideNotificationPreview,
                shareListeningActivity = shareListeningActivity,
                isDriveConnected = driveState.config.driveConnected,
                onSaveProfilePrivacy = chatViewModel::updateProfileAndPrivacy,
                onToggleHideNotificationPreview = chatViewModel::toggleHideNotificationPreview,
                onToggleShareListeningActivity = onToggleShareListeningActivity,
                onOpenDriveBackup = {
                    chatViewModel.clearDriveFeedback()
                    showDriveBackupDialog = true
                },
                onOpenVaultLockSettings = { showSecurityDialog = true },
                onDismiss = { showProfilePrivacyDialog = false },
            )
        }

        if (showCreateCommunityDialog) {
            CreateCommunityDialog(
                currentUserId = chatViewModel.currentUserId,
                friendships = friendships,
                onDismiss = { showCreateCommunityDialog = false },
                onCreateCommunity = chatViewModel::createCommunity,
            )
        }

        if (showSecurityDialog) {
            ChatSecuritySettingsDialog(
                biometricEnabled = uiState.lockConfig.biometricEnabled,
                biometricAvailable = uiState.biometricAvailable,
                onToggleBiometric = chatViewModel::toggleBiometricPreference,
                onChangePasscode = chatViewModel::createPasscode,
                onDismiss = { showSecurityDialog = false },
            )
        }
    }
}
