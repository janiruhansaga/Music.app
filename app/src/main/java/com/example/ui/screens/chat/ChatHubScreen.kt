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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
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
import com.example.security.SecureScreenEffect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val HubAccentGreen = Color(0xFF00A884)
private val HubWaBgDark = Color(0xFF0B141A)
private val HubWaHeaderDark = Color(0xFF1F2C34)
private val HubWaChipDark = Color(0xFF202C33)
private val HubWaChipSelectedBg = Color(0xFF0A332C)
private val HubWaTextPrimary = Color(0xFFE9EDEF)
private val HubWaTextMuted = Color(0xFF8696A0)
private val HubWaDivider = Color(0xFF222E35)
private val HubWaReadBlue = Color(0xFF53BDEB)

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
    SecureScreenEffect(enabled = true)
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
            .background(HubWaBgDark),
    ) {
        // Authentic WhatsApp Dark Top App Bar
        Surface(
            color = HubWaHeaderDark,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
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
                            color = HubWaTextPrimary,
                        )
                        if (currentUser.effectiveTag.isNotBlank()) {
                            MemberTagBadge(tag = currentUser.effectiveTag)
                        }
                    }
                    Text(
                        text = "${currentUser.effectiveName} • Tap for profile & privacy",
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
                            contentDescription = "Chat Backup",
                            tint = if (isDriveBackupConnected) HubAccentGreen else HubWaTextPrimary,
                        )
                    }
                    IconButton(
                        onClick = { showCreateGroupDialog = true },
                        modifier = Modifier.testTag("chat_new_group_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GroupAdd,
                            contentDescription = "Create Group Chat",
                            tint = HubWaTextPrimary,
                        )
                    }
                    IconButton(
                        onClick = onOpenProfilePrivacy,
                        modifier = Modifier.testTag("chat_profile_privacy_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ManageAccounts,
                            contentDescription = "Nickname, Tag & Privacy Settings",
                            tint = HubWaTextPrimary,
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
        }

        // WhatsApp-style pill filter bar: Chats | Community | People | Requests
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    .weight(1.22f)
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
                    .weight(1.08f)
                    .testTag("chat_tab_requests"),
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {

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
    val bg = if (selected) HubWaChipSelectedBg else HubWaChipDark
    val fg = if (selected) Color(0xFF25D366) else HubWaTextMuted

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (selected) HubAccentGreen.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (badgeCount > 0) {
            BadgedBox(
                badge = {
                    Badge(containerColor = HubAccentGreen, contentColor = Color(0xFF0B141A)) {
                        Text(badgeCount.toString(), fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
        modifier = Modifier
            .fillMaxSize()
            .background(HubWaBgDark),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Authentic WhatsApp "New community" Top Row
        item(key = "create_community_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoSection)
                    .clickable(onClick = onCreateCommunityClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("create_community_button"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(50.dp)) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF364147)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = Color(0xFFD1D7DB),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(21.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(HubAccentGreen)
                            .border(2.dp, WaInfoSection, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = HubWaBgDark,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "New community",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = HubWaTextPrimary,
                    )
                    Text(
                        text = "Create a public or private space for music lovers",
                        style = MaterialTheme.typography.bodySmall,
                        color = HubWaTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 2. Pinned Official Developer Community Card (WhatsApp Community Card Structure)
        item(key = "official_developer_community") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoSection)
                    .clickable(onClick = onOpenOfficialCommunity)
                    .testTag("official_developer_community_card"),
            ) {
                // Community Header Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(HubWaChipSelectedBg)
                            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SupportAgent,
                            contentDescription = null,
                            tint = Color(0xFFFCD34D),
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = officialRoom?.name ?: OFFICIAL_COMMUNITY_NAME,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = HubWaTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "Official",
                                tint = Color(0xFFFCD34D),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Text(
                            text = if (officialRoom != null) {
                                "Official Community · ${officialRoom.memberUids.size} members"
                            } else {
                                "Official Community · Open to all"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = HubAccentGreen,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = HubWaTextMuted,
                    )
                }

                HorizontalDivider(
                    color = HubWaDivider,
                    thickness = 0.6.dp,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

                // WhatsApp-style Announcements / About Preview Sub-row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HubWaChipSelectedBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            tint = HubAccentGreen,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Announcements & Feedback",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = HubWaTextPrimary,
                        )
                        Text(
                            text = officialRoom?.description?.ifBlank { OFFICIAL_COMMUNITY_DESC }
                                ?: OFFICIAL_COMMUNITY_DESC,
                            style = MaterialTheme.typography.bodySmall,
                            color = HubWaTextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onOpenOfficialCommunity,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HubAccentGreen,
                            contentColor = HubWaBgDark,
                        ),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (officialRoom?.memberUids?.contains(currentUserId) == true) "Open" else "Join",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        if (communities.isEmpty()) {
            item(key = "empty_communities") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = HubAccentGreen,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Stay connected with a community",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = HubWaTextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Tap \"New community\" above to start a public or private space with admin permissions and member tags.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HubWaTextMuted,
                    )
                }
            }
        } else {
            items(communities, key = { it.id }) { comm ->
                val isJoined = comm.memberUids.contains(currentUserId)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .clickable { onJoinOrOpenCommunity(comm) }
                        .testTag("community_card_${comm.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = comm.name,
                            photoUrl = null,
                            isGroup = true,
                            isCommunity = true,
                            sizeDp = 50,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = comm.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = HubWaTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (comm.onlyAdminsCanMessage) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = "Announcement only",
                                        tint = HubAccentGreen,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = comm.description.ifBlank {
                                    comm.lastMessageText.ifBlank { "${comm.memberUids.size} members" }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = HubWaTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${comm.memberUids.size} members · ${if (comm.publicJoin) "Public" else "Private"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = HubAccentGreen,
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        if (isJoined) {
                            OutlinedButton(
                                onClick = { onJoinOrOpenCommunity(comm) },
                                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                                    brush = SolidColor(HubWaDivider),
                                ),
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("Open", color = HubWaTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = { onJoinOrOpenCommunity(comm) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = HubAccentGreen,
                                    contentColor = HubWaBgDark,
                                ),
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Text("Join", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // Quick banner to send developer feedback
        item(key = "quick_official_banner") {
            Surface(
                onClick = onOpenOfficialCommunity,
                shape = RoundedCornerShape(16.dp),
                color = HubWaChipSelectedBg.copy(alpha = 0.82f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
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
                            color = HubWaTextPrimary,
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Friends (${friendships.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = HubWaTextMuted,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = onCreateGroupClick) {
                            Icon(
                                Icons.Rounded.GroupAdd,
                                contentDescription = null,
                                tint = HubAccentGreen,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New Group", color = HubAccentGreen)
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
                                    .width(82.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onStartDirectChat(friendship) }
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                            ) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    UserAvatarCircle(
                                        name = friendName,
                                        photoUrl = friendship.friendPhotoUrl(currentUserId),
                                        isGroup = false,
                                        sizeDp = 50,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isListening) HubAccentGreen else Color(0xFF334155),
                                            )
                                            .border(2.dp, HubWaBgDark, CircleShape),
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
                                    color = HubWaTextPrimary,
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
                                    color = if (isListening) HubAccentGreen else HubWaTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = HubWaDivider, thickness = 0.6.dp)
                }
            }
        }

        if (chatRooms.isEmpty()) {
            item(key = "empty_chats") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = HubWaChipDark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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
                            color = HubWaTextPrimary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Find JH Music users in People to send a friend request, or jump into the Communities tab!",
                            style = MaterialTheme.typography.bodySmall,
                            color = HubWaTextMuted,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onExplorePeople,
                            colors = ButtonDefaults.buttonColors(containerColor = HubAccentGreen),
                            shape = RoundedCornerShape(22.dp),
                        ) {
                            Text("Find Friends", color = Color(0xFF0B141A), fontWeight = FontWeight.Bold)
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
                val isLastFromMe = room.lastSenderId == currentUserId && room.lastMessageText.isNotBlank()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRoom(room) }
                        .testTag("chat_room_item_${room.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = title,
                            photoUrl = null,
                            isGroup = room.groupChat,
                            isCommunity = room.community,
                            sizeDp = 52,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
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
                                    color = HubWaTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (timeLabel.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = HubWaTextMuted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (isLastFromMe) {
                                    Icon(
                                        imageVector = Icons.Rounded.DoneAll,
                                        contentDescription = null,
                                        tint = HubWaReadBlue,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                when (room.lastMessageType) {
                                    "gif" -> Icon(
                                        imageVector = Icons.Rounded.GifBox,
                                        contentDescription = null,
                                        tint = HubWaTextMuted,
                                        modifier = Modifier.size(15.dp),
                                    )

                                    "photo", "one_time_photo" -> Icon(
                                        imageVector = Icons.Rounded.PhotoCamera,
                                        contentDescription = null,
                                        tint = HubWaTextMuted,
                                        modifier = Modifier.size(14.dp),
                                    )

                                    "voice" -> Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = null,
                                        tint = HubAccentGreen,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = room.lastMessageText.ifBlank {
                                        if (room.groupChat) "${room.memberUids.size} members" else "Tap to chat"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HubWaTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (peerUid != null && peerListening && peerPresence != null) {
                                Spacer(modifier = Modifier.height(5.dp))
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(HubAccentGreen.copy(alpha = 0.14f))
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
                            }
                        }
                    }
                    HorizontalDivider(
                        color = HubWaDivider,
                        thickness = 0.6.dp,
                        modifier = Modifier.padding(start = 82.dp, end = 16.dp),
                    )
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubWaBgDark),
    ) {
        // WhatsApp Pill Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search name, tag, or email…", color = HubWaTextMuted) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = HubWaTextMuted) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = HubWaTextMuted)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            colors = waOutlinedFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .testTag("chat_people_email_search"),
        )

        Text(
            text = "Contacts on JH Chat (${filteredUsers.size})",
            style = MaterialTheme.typography.labelLarge,
            color = HubWaTextMuted,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp),
        ) {
            if (filteredUsers.isEmpty()) {
                item(key = "no_users") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = WaInfoSection,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Other JH Music users who sign in with Google will appear here automatically."
                            } else {
                                "No JH Music user found matching \"$searchQuery\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = HubWaTextMuted,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                items(filteredUsers, key = { it.userId }) { user ->
                    val friendship = friendByUid[user.userId]
                    val incomingReq = pendingIncomingBySender[user.userId]
                    val outgoingReq = pendingOutgoingByTarget[user.userId]

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatarCircle(
                                name = user.effectiveName,
                                photoUrl = user.photoUrl,
                                isGroup = false,
                                sizeDp = 48,
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = user.effectiveName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = HubWaTextPrimary,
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
                                    color = HubWaTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))

                            when {
                                friendship != null -> {
                                    Button(
                                        onClick = { onStartDirectChat(friendship) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = HubAccentGreen,
                                            contentColor = HubWaBgDark,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(20.dp),
                                    ) {
                                        Text("Chat", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }

                                incomingReq != null -> {
                                    Button(
                                        onClick = { onAcceptFriendRequest(incomingReq) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = HubAccentGreen,
                                            contentColor = HubWaBgDark,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(20.dp),
                                    ) {
                                        Text("Accept", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }

                                outgoingReq != null -> {
                                    OutlinedButton(
                                        onClick = { onCancelFriendRequest(outgoingReq) },
                                        border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                                            brush = SolidColor(HubWaDivider),
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(20.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HourglassTop,
                                            contentDescription = null,
                                            tint = HubWaTextMuted,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Pending", color = HubWaTextMuted, fontSize = 12.sp)
                                    }
                                }

                                else -> {
                                    FilledTonalButton(
                                        onClick = { onSendFriendRequest(user) },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = HubWaChipSelectedBg,
                                            contentColor = Color(0xFF25D366),
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier.testTag("add_friend_${user.userId}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Add", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(
                            color = HubWaDivider,
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 78.dp, end = 16.dp),
                        )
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
        modifier = Modifier
            .fillMaxSize()
            .background(HubWaBgDark),
        contentPadding = PaddingValues(bottom = 120.dp),
    ) {
        item(key = "incoming_header") {
            Text(
                text = "Incoming requests (${incoming.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = HubAccentGreen,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        if (incoming.isEmpty()) {
            item(key = "no_incoming") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                ) {
                    Text(
                        text = "No pending incoming friend requests.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HubWaTextMuted,
                    )
                }
            }
        } else {
            items(incoming, key = { it.id }) { req ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UserAvatarCircle(
                            name = req.fromName,
                            photoUrl = req.fromPhotoUrl,
                            isGroup = false,
                            sizeDp = 46,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = req.fromName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = HubWaTextPrimary,
                            )
                            Text(
                                text = req.fromEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = HubWaTextMuted,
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = HubAccentGreen,
                                contentColor = HubWaBgDark,
                            ),
                            shape = RoundedCornerShape(22.dp),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Accept", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onDecline(req) },
                            border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                                brush = SolidColor(HubWaDivider),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("decline_request_${req.id}"),
                            shape = RoundedCornerShape(22.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = HubWaTextMuted, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Decline", color = HubWaTextPrimary)
                        }
                    }
                }
                HorizontalDivider(color = HubWaDivider, thickness = 0.6.dp)
            }
        }

        if (outgoing.isNotEmpty()) {
            item(key = "outgoing_header") {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Sent requests (${outgoing.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = HubWaTextMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(outgoing, key = { it.id }) { req ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatarCircle(
                            name = req.toName,
                            photoUrl = req.toPhotoUrl,
                            isGroup = false,
                            sizeDp = 44,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.toName, fontWeight = FontWeight.SemiBold, color = HubWaTextPrimary)
                            Text(
                                req.toEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = HubWaTextMuted,
                            )
                        }
                        TextButton(onClick = { onCancel(req) }) {
                            Text("Cancel", color = WaInfoDanger)
                        }
                    }
                    HorizontalDivider(
                        color = HubWaDivider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 72.dp, end = 16.dp),
                    )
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
        containerColor = HubWaHeaderDark,
        titleContentColor = HubWaTextPrimary,
        textContentColor = HubWaTextPrimary,
        title = { Text("New group", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it.take(100) },
                    label = { Text("Group name") },
                    singleLine = true,
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_group_name_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Only admins can send messages", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = HubWaTextPrimary)
                        Text("Announcement-only group", style = MaterialTheme.typography.labelSmall, color = HubWaTextMuted)
                    }
                    Switch(
                        checked = onlyAdminsCanMessage,
                        onCheckedChange = { onlyAdminsCanMessage = it },
                        colors = waSwitchColors(),
                    )
                }

                Text(
                    text = "Select participants (${selectedIds.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = HubAccentGreen,
                    fontWeight = FontWeight.SemiBold,
                )

                if (friendships.isEmpty()) {
                    Text(
                        text = "Add and accept friends first in the People tab to invite them to a group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HubWaTextMuted,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp),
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
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = HubAccentGreen,
                                        uncheckedColor = HubWaTextMuted,
                                        checkmarkColor = HubWaBgDark,
                                    ),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = friendship.friendName(currentUserId),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = HubWaTextPrimary,
                                    )
                                    Text(
                                        text = friendship.friendEmail(currentUserId),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = HubWaTextMuted,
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
                Text("Create", color = HubWaBgDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = HubAccentGreen)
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
    val shape = if (isCommunity) RoundedCornerShape((sizeDp * 0.28f).dp) else CircleShape
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    when {
                        isCommunity -> listOf(Color(0xFF00A884), Color(0xFF075E54))
                        isGroup -> listOf(Color(0xFF128C7E), Color(0xFF2A3942))
                        else -> listOf(Color(0xFF00A884), Color(0xFF128C7E))
                    },
                ),
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.16f), shape),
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
                modifier = Modifier.size((sizeDp * 0.54f).dp),
            )
        } else if (isGroup) {
            Icon(
                imageVector = Icons.Rounded.Group,
                contentDescription = name,
                tint = Color.White,
                modifier = Modifier.size((sizeDp * 0.52f).dp),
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
