package com.example.ui.screens.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chat.ChatViewModel

/**
 * Top-level entry composable for the Secure Chat tab when the user is signed in with Google.
 * Renders the Password/Biometric Vault Lock screen until unlocked, then opens [ChatHubScreen]
 * along with Profile/Nickname/Privacy, Create Community, and Vault Security dialogs.
 */
@Composable
fun SecureChatTabContent(
    chatViewModel: ChatViewModel,
) {
    val currentUser by chatViewModel.currentChatUser.collectAsStateWithLifecycle()
    val uiState by chatViewModel.uiState.collectAsStateWithLifecycle()
    val directoryUsers by chatViewModel.directoryUsers.collectAsStateWithLifecycle()
    val friendRequests by chatViewModel.friendRequests.collectAsStateWithLifecycle()
    val friendships by chatViewModel.friendships.collectAsStateWithLifecycle()
    val chatRooms by chatViewModel.chatRooms.collectAsStateWithLifecycle()
    val publicCommunities by chatViewModel.publicCommunities.collectAsStateWithLifecycle()
    val incomingPendingCount by chatViewModel.incomingPendingCount.collectAsStateWithLifecycle()

    var showSecurityDialog by remember { mutableStateOf(false) }
    var showProfilePrivacyDialog by remember { mutableStateOf(false) }
    var showCreateCommunityDialog by remember { mutableStateOf(false) }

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
            chatRooms = chatRooms,
            publicCommunities = publicCommunities,
            incomingPendingCount = incomingPendingCount,
            onSelectTab = chatViewModel::selectTab,
            onPeopleSearchChange = chatViewModel::updatePeopleSearch,
            onSendFriendRequest = chatViewModel::sendFriendRequest,
            onAcceptFriendRequest = chatViewModel::acceptFriendRequest,
            onDeclineFriendRequest = chatViewModel::declineFriendRequest,
            onCancelFriendRequest = chatViewModel::cancelFriendRequest,
            onStartDirectChat = chatViewModel::startDirectChatWithFriend,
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
            onOpenProfilePrivacy = { showProfilePrivacyDialog = true },
            onLockNow = chatViewModel::lockVaultNow,
        )

        if (showProfilePrivacyDialog) {
            ChatProfilePrivacyDialog(
                currentUser = currentUser,
                hideNotificationPreview = uiState.lockConfig.hideNotificationPreview,
                onSaveProfilePrivacy = chatViewModel::updateProfileAndPrivacy,
                onToggleHideNotificationPreview = chatViewModel::toggleHideNotificationPreview,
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
