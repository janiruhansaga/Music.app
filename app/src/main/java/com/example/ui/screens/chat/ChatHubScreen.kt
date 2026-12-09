package com.example.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.chat.ChatHubTab
import com.example.chat.ChatRoom
import com.example.chat.ChatUser
import com.example.chat.FriendRequest
import com.example.chat.Friendship
import com.example.chat.OFFICIAL_COMMUNITY_DESC
import com.example.chat.OFFICIAL_COMMUNITY_ID
import com.example.chat.OFFICIAL_COMMUNITY_NAME
import com.example.data.cloud.ListeningPresence
import com.example.ui.components.AdaptiveGlassCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val HubAccentGreen = Color(0xFF00A884)

@Composable
fun ChatHubScreen(
    currentUser: ChatUser,
    selectedTab: ChatHubTab,
    peopleSearchQuery: String,
    directoryUsers: List<ChatUser>,
    friendRequests: List<FriendRequest>,
    friendships: List<Friendship>,
    friendsListening: Map<String, ListeningPresence> = emptyMap(),
    chatRooms: List<ChatRoom>,
    publicCommunities: List<ChatRoom>,
    incomingPendingCount: Int,
    isDriveBackupConnected: Boolean = false,
    onSelectTab: (ChatHubTab) -> Unit,
    onPeopleSearchChange: (String) -> Unit,
    onSendFriendRequest: (ChatUser) -> Unit,
    onAcceptFriendRequest: (FriendRequest) -> Unit,
    onDeclineFriendRequest: (FriendRequest) -> Unit,
    onCancelFriendRequest: (FriendRequest) -> Unit,
    onStartDirectChat: (Friendship) -> Unit,
    onPlayFriendSong: (ListeningPresence) -> Unit = {},
    onOpenRoom: (ChatRoom) -> Unit,
    onOpenOfficialCommunity: () -> Unit,
    onJoinOrOpenCommunity: (ChatRoom) -> Unit,
    onCreateGroup: (
        groupName: String,
        selectedFriends: List<Friendship>,
        onlyAdminsCanMessage: Boolean,
    ) -> Unit,
    onOpenCreateCommunity: () -> Unit,
    onOpenDriveBackup: () -> Unit,
    onOpenProfilePrivacy: () -> Unit,
    onLockNow: () -> Unit,
) {
    val currentUserId = currentUser.userId
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    val friendByUid = remember(friendships, currentUserId) {
        friendships.associateBy { it.friendUid(currentUserId) }
    }
    val pendingIncomingBySender = remember(friendRequests, currentUserId) {
        friendRequests
            .filter { it.toUid == currentUserId && it.status == "pending" }
            .associateBy { it.fromUid }
    }
    val pendingOutgoingByTarget = remember(friendRequests, currentUserId) {
        friendRequests
            .filter { it.fromUid == currentUserId && it.status == "pending" }
            .associateBy { it.toUid }
    }

    val directAndGroupChats = remember(chatRooms) {
        chatRooms.filter { !it.community }
    }
    val joinedCommunities = remember(chatRooms) {
        chatRooms.filter { it.community }
    }
    val allCommunities = remember(joinedCommunities, publicCommunities) {
        val byId = LinkedHashMap<String, ChatRoom>()
        joinedCommunities.forEach { byId[it.id] = it }
        publicCommunities.forEach { if (!byId.containsKey(it.id)) byId[it.id] = it }
        byId.values.filter { it.id != OFFICIAL_COMMUNITY_ID && !it.officialCommunity }
    }
    val officialRoom = remember(chatRooms, publicCommunities) {
        chatRooms.firstOrNull { it.id == OFFICIAL_COMMUNITY_ID || it.officialCommunity }
            ?: publicCommunities.firstOrNull { it.id == OFFICIAL_COMMUNITY_ID || it.officialCommunity }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top Header Bar with Nickname + Member Tag + Quick Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenProfilePrivacy)
                    .padding(vertical = 2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "JH Chat",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (currentUser.effectiveTag.isNotBlank()) {
                        MemberTagBadge(tag = currentUser.effectiveTag)
                    }
                }
                Text(
                    text = "${currentUser.effectiveName} • Tap for nickname & privacy",
                    style = MaterialTheme.typography.bodySmall,
                    color = HubAccentGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenDriveBackup,
                    modifier = Modifier.testTag("chat_drive_backup_button"),
                ) {
                    Icon(
                        imageVector = if (isDriveBackupConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                        contentDescription = "Google Drive Chat Backup",
                        tint = if (isDriveBackupConnected) HubAccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { showCreateGroupDialog = true },
                    modifier = Modifier.testTag("chat_new_group_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GroupAdd,
                        contentDescription = "Create Group Chat",
                    )
                }
                IconButton(
                    onClick = onOpenProfilePrivacy,
                    modifier = Modifier.testTag("chat_profile_privacy_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ManageAccounts,
                        contentDescription = "Nickname, Tag & Privacy Settings",
                    )
                }
                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("chat_lock_now_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock Chat Vault",
                        tint = HubAccentGreen,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 4 WhatsApp-Style Segmented Tabs: Chats | Communities | People | Requests
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            ChatTabChip(
                label = "Chats",
                selected = selectedTab == ChatHubTab.CHATS,
                badgeCount = 0,
                onClick = { onSelectTab(ChatHubTab.CHATS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_tab_chats"),
            )
            ChatTabChip(
                label = "Community",
                selected = selectedTab == ChatHubTab.COMMUNITIES,
                badgeCount = 0,
                onClick = { onSelectTab(ChatHubTab.COMMUNITIES) },
                modifier = Modifier
                    .weight(1.2f)
                    .testTag("chat_tab_communities"),
            )
            ChatTabChip(
                label = "People",
                selected = selectedTab == ChatHubTab.PEOPLE,
                badgeCount = 0,
                onClick = { onSelectTab(ChatHubTab.PEOPLE) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_tab_people"),
            )
            ChatTabChip(
                label = "Requests",
                selected = selectedTab == ChatHubTab.REQUESTS,
                badgeCount = incomingPendingCount,
                onClick = { onSelectTab(ChatHubTab.REQUESTS) },
                modifier = Modifier
                    .weight(1.05f)
                    .testTag("chat_tab_requests"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (selectedTab) {
            ChatHubTab.CHATS -> ChatsListSection(
                currentUserId = currentUserId,
                chatRooms = directAndGroupChats,
                friendships = friendships,
                friendsListening = friendsListening,
                onOpenRoom = onOpenRoom,
                onStartDirectChat = onStartDirectChat,
                onPlayFriendSong = onPlayFriendSong,
                onOpenOfficialCommunity = onOpenOfficialCommunity,
                onExplorePeople = { onSelectTab(ChatHubTab.PEOPLE) },
                onCreateGroupClick = { showCreateGroupDialog = true },
            )

            ChatHubTab.COMMUNITIES -> CommunitiesSection(
                currentUserId = currentUserId,
                officialRoom = officialRoom,
                communities = allCommunities,
                onOpenOfficialCommunity = onOpenOfficialCommunity,
                onJoinOrOpenCommunity = onJoinOrOpenCommunity,
                onCreateCommunityClick = onOpenCreateCommunity,
            )

            ChatHubTab.PEOPLE -> PeopleDirectorySection(
                searchQuery = peopleSearchQuery,
                directoryUsers = directoryUsers,
                friendByUid = friendByUid,
                pendingIncomingBySender = pendingIncomingBySender,
                pendingOutgoingByTarget = pendingOutgoingByTarget,
                onSearchChange = onPeopleSearchChange,
                onSendFriendRequest = onSendFriendRequest,
                onAcceptFriendRequest = onAcceptFriendRequest,
                onCancelFriendRequest = onCancelFriendRequest,
                onStartDirectChat = onStartDirectChat,
            )

            ChatHubTab.REQUESTS -> FriendRequestsSection(
                currentUserId = currentUserId,
                requests = friendRequests,
                onAccept = onAcceptFriendRequest,
                onDecline = onDeclineFriendRequest,
                onCancel = onCancelFriendRequest,
            )
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupChatDialog(
            currentUserId = currentUserId,
            friendships = friendships,
            onDismiss = { showCreateGroupDialog = false },
            onCreateGroup = { groupName, selected, adminOnly ->
                onCreateGroup(groupName, selected, adminOnly)
                showCreateGroupDialog = false
            },
        )
    }
}

@Composable
private fun ChatTabChip(
    label: String,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) HubAccentGreen else Color.Transparent
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (badgeCount > 0) {
            BadgedBox(
                badge = {
                    Badge(containerColor = Color(0xFFEF4444), contentColor = Color.White) {
                        Text(badgeCount.toString(), fontSize = 9.sp)
                    }
                },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CommunitiesSection(
    currentUserId: String,
    officialRoom: ChatRoom?,
    communities: List<ChatRoom>,
    onOpenOfficialCommunity: () -> Unit,
    onJoinOrOpenCommunity: (ChatRoom) -> Unit,
    onCreateCommunityClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Pinned Official Main Developer Feedback Community Hero Card
        item(key = "official_developer_community") {
            Surface(
                onClick = onOpenOfficialCommunity,
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF064E3B),
                                Color(0xFF0F2F3C),
                                Color(0xFF1E1B4B),
                            ),
                        ),
                    )
                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .testTag("official_developer_community_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFF00A884))),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SupportAgent,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = officialRoom?.name ?: OFFICIAL_COMMUNITY_NAME,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = "Official",
                                    tint = Color(0xFFFCD34D),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = "Main Community • Direct Developer Feedback",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFCD34D),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    Text(
                        text = officialRoom?.description?.ifBlank { OFFICIAL_COMMUNITY_DESC }
                            ?: OFFICIAL_COMMUNITY_DESC,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.86f),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (officialRoom != null) {
                                "${officialRoom.memberUids.size} members • Open to all users"
                            } else {
                                "Tap to open & message the developer"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF6EE7B7),
                        )
                        Button(
                            onClick = onOpenOfficialCommunity,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B),
                                contentColor = Color.Black,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (officialRoom?.memberUids?.contains(currentUserId) == true) "Open Hub" else "Join & Chat",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        // 2. Create Your Own Community Action Row
        item(key = "create_community_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Communities (${communities.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onCreateCommunityClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("create_community_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Community", fontSize = 12.sp)
                }
            }
        }

        if (communities.isEmpty()) {
            item(key = "empty_communities") {
                AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = HubAccentGreen,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Start a Music Community",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Create your own public or private community with admin permissions, custom member tags, and announcements.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(communities, key = { it.id }) { comm ->
                val isJoined = comm.memberUids.contains(currentUserId)
                AdaptiveGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("community_card_${comm.id}"),
                    cornerRadius = 18.dp,
                    onClick = { onJoinOrOpenCommunity(comm) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = comm.name,
                            photoUrl = null,
                            isGroup = true,
                            isCommunity = true,
                            sizeDp = 50,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = comm.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (comm.onlyAdminsCanMessage) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = "Announcement only",
                                        tint = Color(0xFF818CF8),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Text(
                                text = comm.description.ifBlank {
                                    comm.lastMessageText.ifBlank { "${comm.memberUids.size} members" }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${comm.memberUids.size} members • ${if (comm.publicJoin) "Public" else "Private"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = HubAccentGreen,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (isJoined) {
                            OutlinedButton(
                                onClick = { onJoinOrOpenCommunity(comm) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("Open", fontSize = 12.sp)
                            }
                        } else {
                            Button(
                                onClick = { onJoinOrOpenCommunity(comm) },
                                colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("Join", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatsListSection(
    currentUserId: String,
    chatRooms: List<ChatRoom>,
    friendships: List<Friendship>,
    friendsListening: Map<String, ListeningPresence>,
    onOpenRoom: (ChatRoom) -> Unit,
    onStartDirectChat: (Friendship) -> Unit,
    onPlayFriendSong: (ListeningPresence) -> Unit,
    onOpenOfficialCommunity: () -> Unit,
    onExplorePeople: () -> Unit,
    onCreateGroupClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Quick banner to send developer feedback
        item(key = "quick_official_banner") {
            Surface(
                onClick = onOpenOfficialCommunity,
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF064E3B).copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SupportAgent,
                        contentDescription = null,
                        tint = Color(0xFFFCD34D),
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "JH Music Official Feedback Community",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "Message the developer directly with ideas & feedback",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFA7F3D0),
                        )
                    }
                    MemberTagBadge(tag = "Official")
                }
            }
        }

        if (friendships.isNotEmpty()) {
            item(key = "friends_quick_strip") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Accepted Friends (${friendships.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = onCreateGroupClick) {
                            Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New Group")
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(friendships, key = { it.id }) { friendship ->
                            val friendUid = friendship.friendUid(currentUserId)
                            val friendName = friendship.friendName(currentUserId)
                            val presence = friendsListening[friendUid]
                            val isListening = presence?.isActivelyListeningNow() == true
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(86.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onStartDirectChat(friendship) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                            ) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    UserAvatarCircle(
                                        name = friendName,
                                        photoUrl = friendship.friendPhotoUrl(currentUserId),
                                        isGroup = false,
                                        sizeDp = 48,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isListening) HubAccentGreen else Color(0xFF334155),
                                            )
                                            .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (isListening) Icons.Rounded.GraphicEq else Icons.Rounded.HeadsetOff,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(11.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = friendName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isListening && presence != null) {
                                        "♪ ${presence.trackTitle}"
                                    } else {
                                        "Not listening"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = if (isListening) HubAccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (chatRooms.isEmpty()) {
            item(key = "empty_chats") {
                AdaptiveGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    cornerRadius = 22.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = HubAccentGreen,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Direct or Group Chats Yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Find JH Music users in People to send a friend request, or jump into the Communities tab!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onExplorePeople,
                            colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("Find Friends", color = Color.White)
                        }
                    }
                }
            }
        } else {
            items(chatRooms, key = { it.id }) { room ->
                val title = room.displayTitle(currentUserId)
                val timeLabel = remember(room.updatedAt) {
                    room.updatedAt?.toDate()?.let { formatChatTimestamp(it) } ?: ""
                }
                val peerUid = remember(room, currentUserId) {
                    if (!room.groupChat && !room.community) {
                        room.memberUids.firstOrNull { it != currentUserId }
                    } else {
                        null
                    }
                }
                val peerPresence = peerUid?.let { friendsListening[it] }
                val peerListening = peerPresence?.isActivelyListeningNow() == true

                AdaptiveGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_room_item_${room.id}"),
                    cornerRadius = 18.dp,
                    onClick = { onOpenRoom(room) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = title,
                            photoUrl = null,
                            isGroup = room.groupChat,
                            isCommunity = room.community,
                            sizeDp = 50,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (timeLabel.isNotBlank()) {
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = room.lastMessageText.ifBlank {
                                    if (room.groupChat) "${room.memberUids.size} members" else "Tap to chat"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (peerUid != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                if (peerListening && peerPresence != null) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(HubAccentGreen.copy(alpha = 0.16f))
                                            .clickable { onPlayFriendSong(peerPresence) }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = HubAccentGreen,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "Listening: ${peerPresence.trackTitle}" +
                                                if (peerPresence.trackArtist.isNotBlank()) " • ${peerPresence.trackArtist}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 11.sp,
                                            color = HubAccentGreen,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HeadsetOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "Not listening right now",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeopleDirectorySection(
    searchQuery: String,
    directoryUsers: List<ChatUser>,
    friendByUid: Map<String, Friendship>,
    pendingIncomingBySender: Map<String, FriendRequest>,
    pendingOutgoingByTarget: Map<String, FriendRequest>,
    onSearchChange: (String) -> Unit,
    onSendFriendRequest: (ChatUser) -> Unit,
    onAcceptFriendRequest: (FriendRequest) -> Unit,
    onCancelFriendRequest: (FriendRequest) -> Unit,
    onStartDirectChat: (Friendship) -> Unit,
) {
    val filteredUsers = remember(directoryUsers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            directoryUsers
        } else {
            directoryUsers.filter { user ->
                user.effectiveName.lowercase().contains(q) ||
                    user.displayName.lowercase().contains(q) ||
                    user.effectiveTag.lowercase().contains(q) ||
                    (!user.hideEmail && user.emailLower.contains(q))
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search by nickname, name, tag, or email…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_people_email_search"),
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Discoverable Users (${filteredUsers.size}) • Privacy-protected directory",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filteredUsers.isEmpty()) {
                item(key = "no_users") {
                    AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Other JH Music users who sign in with Google will appear here automatically."
                            } else {
                                "No JH Music user found matching \"$searchQuery\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                items(filteredUsers, key = { it.userId }) { user ->
                    val friendship = friendByUid[user.userId]
                    val incomingReq = pendingIncomingBySender[user.userId]
                    val outgoingReq = pendingOutgoingByTarget[user.userId]

                    AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatarCircle(
                                name = user.effectiveName,
                                photoUrl = user.photoUrl,
                                isGroup = false,
                                sizeDp = 46,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = user.effectiveName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (user.effectiveTag.isNotBlank()) {
                                        MemberTagBadge(tag = user.effectiveTag)
                                    }
                                }
                                Text(
                                    text = if (user.hideEmail && friendship == null) {
                                        "Private email"
                                    } else {
                                        user.emailLower
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))

                            when {
                                friendship != null -> {
                                    Button(
                                        onClick = { onStartDirectChat(friendship) },
                                        colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text("Chat", color = Color.White, fontSize = 13.sp)
                                    }
                                }

                                incomingReq != null -> {
                                    Button(
                                        onClick = { onAcceptFriendRequest(incomingReq) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9)),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text("Accept", color = Color.White, fontSize = 13.sp)
                                    }
                                }

                                outgoingReq != null -> {
                                    OutlinedButton(
                                        onClick = { onCancelFriendRequest(outgoingReq) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HourglassTop,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Pending", fontSize = 12.sp)
                                    }
                                }

                                else -> {
                                    FilledTonalButton(
                                        onClick = { onSendFriendRequest(user) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("add_friend_${user.userId}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Add", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRequestsSection(
    currentUserId: String,
    requests: List<FriendRequest>,
    onAccept: (FriendRequest) -> Unit,
    onDecline: (FriendRequest) -> Unit,
    onCancel: (FriendRequest) -> Unit,
) {
    val incoming = remember(requests, currentUserId) {
        requests.filter { it.toUid == currentUserId && it.status == "pending" }
    }
    val outgoing = remember(requests, currentUserId) {
        requests.filter { it.fromUid == currentUserId && it.status == "pending" }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "incoming_header") {
            Text(
                text = "Incoming Friend Requests (${incoming.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (incoming.isEmpty()) {
            item(key = "no_incoming") {
                AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Text(
                        text = "No pending incoming requests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(incoming, key = { it.id }) { req ->
                AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            UserAvatarCircle(
                                name = req.fromName,
                                photoUrl = req.fromPhotoUrl,
                                isGroup = false,
                                sizeDp = 44,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = req.fromName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = req.fromEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onAccept(req) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("accept_request_${req.id}"),
                                colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Accept", color = Color.White)
                            }
                            OutlinedButton(
                                onClick = { onDecline(req) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("decline_request_${req.id}"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Decline")
                            }
                        }
                    }
                }
            }
        }

        if (outgoing.isNotEmpty()) {
            item(key = "outgoing_header") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Sent Requests (${outgoing.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(outgoing, key = { it.id }) { req ->
                AdaptiveGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = req.toName,
                            photoUrl = req.toPhotoUrl,
                            isGroup = false,
                            sizeDp = 42,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.toName, fontWeight = FontWeight.SemiBold)
                            Text(
                                req.toEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onCancel(req) }) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateGroupChatDialog(
    currentUserId: String,
    friendships: List<Friendship>,
    onDismiss: () -> Unit,
    onCreateGroup: (
        groupName: String,
        selectedFriends: List<Friendship>,
        onlyAdminsCanMessage: Boolean,
    ) -> Unit,
) {
    var groupName by remember { mutableStateOf("") }
    var onlyAdminsCanMessage by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Group Chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it.take(100) },
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_group_name_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Only Admins Can Message", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text("Announcement-only group", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = onlyAdminsCanMessage, onCheckedChange = { onlyAdminsCanMessage = it })
                }

                Text(
                    text = "Select Accepted Friends",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (friendships.isEmpty()) {
                    Text(
                        text = "Add and accept friends first in the People tab to invite them to a group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                    ) {
                        items(friendships, key = { it.id }) { friendship ->
                            val isChecked = selectedIds.contains(friendship.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isChecked) selectedIds.remove(friendship.id) else selectedIds.add(friendship.id)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            if (!selectedIds.contains(friendship.id)) selectedIds.add(friendship.id)
                                        } else {
                                            selectedIds.remove(friendship.id)
                                        }
                                    },
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = friendship.friendName(currentUserId),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = friendship.friendEmail(currentUserId),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = friendships.filter { selectedIds.contains(it.id) }
                    onCreateGroup(groupName, chosen, onlyAdminsCanMessage)
                },
                enabled = groupName.trim().isNotEmpty() && selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                modifier = Modifier.testTag("chat_create_group_confirm"),
            ) {
                Text("Create", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun UserAvatarCircle(
    name: String,
    photoUrl: String?,
    isGroup: Boolean,
    isCommunity: Boolean = false,
    sizeDp: Int,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    when {
                        isCommunity -> listOf(Color(0xFF00A884), Color(0xFF6366F1))
                        isGroup -> listOf(Color(0xFF6366F1), Color(0xFFEC4899))
                        else -> listOf(Color(0xFF00A884), Color(0xFF0EA5E9))
                    },
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!photoUrl.isNullOrBlank() && !isGroup && !isCommunity) {
            AsyncImage(
                model = photoUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (isCommunity) {
            Icon(
                imageVector = Icons.Rounded.Groups,
                contentDescription = name,
                tint = Color.White,
                modifier = Modifier.size((sizeDp * 0.52f).dp),
            )
        } else if (isGroup) {
            Icon(
                imageVector = Icons.Rounded.Group,
                contentDescription = name,
                tint = Color.White,
                modifier = Modifier.size((sizeDp * 0.5f).dp),
            )
        } else {
            Text(
                text = initial,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (sizeDp * 0.4f).sp,
            )
        }
    }
}

internal fun formatChatTimestamp(date: Date): String {
    return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(date)
}
