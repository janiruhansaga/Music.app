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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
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
import com.example.ui.components.AdaptiveGlassCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatHubScreen(
    currentUserId: String,
    selectedTab: ChatHubTab,
    peopleSearchQuery: String,
    directoryUsers: List<ChatUser>,
    friendRequests: List<FriendRequest>,
    friendships: List<Friendship>,
    chatRooms: List<ChatRoom>,
    incomingPendingCount: Int,
    onSelectTab: (ChatHubTab) -> Unit,
    onPeopleSearchChange: (String) -> Unit,
    onSendFriendRequest: (ChatUser) -> Unit,
    onAcceptFriendRequest: (FriendRequest) -> Unit,
    onDeclineFriendRequest: (FriendRequest) -> Unit,
    onCancelFriendRequest: (FriendRequest) -> Unit,
    onStartDirectChat: (Friendship) -> Unit,
    onOpenRoom: (ChatRoom) -> Unit,
    onCreateGroup: (groupName: String, selectedFriends: List<Friendship>) -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onLockNow: () -> Unit,
) {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Secure Chat",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Private • Friends-only • View-Once protected",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF10B981),
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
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
                    onClick = onOpenSecuritySettings,
                    modifier = Modifier.testTag("chat_security_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = "Chat Security Settings",
                    )
                }
                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("chat_lock_now_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock Chat Vault",
                        tint = Color(0xFF10B981),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 3 Segmented Tabs: Chats | People | Requests
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChatTabChip(
                label = "Chats (${chatRooms.size})",
                selected = selectedTab == ChatHubTab.CHATS,
                badgeCount = 0,
                onClick = { onSelectTab(ChatHubTab.CHATS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_tab_chats"),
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
                    .weight(1f)
                    .testTag("chat_tab_requests"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (selectedTab) {
            ChatHubTab.CHATS -> ChatsListSection(
                currentUserId = currentUserId,
                chatRooms = chatRooms,
                friendships = friendships,
                onOpenRoom = onOpenRoom,
                onStartDirectChat = onStartDirectChat,
                onExplorePeople = { onSelectTab(ChatHubTab.PEOPLE) },
                onCreateGroupClick = { showCreateGroupDialog = true },
            )

            ChatHubTab.PEOPLE -> PeopleDirectorySection(
                currentUserId = currentUserId,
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
            onCreateGroup = { groupName, selected ->
                onCreateGroup(groupName, selected)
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
    val bg = if (selected) Color(0xFF10B981) else Color.Transparent
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (badgeCount > 0) {
            BadgedBox(
                badge = {
                    Badge(containerColor = Color(0xFFEF4444), contentColor = Color.White) {
                        Text(badgeCount.toString(), fontSize = 10.sp)
                    }
                },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatsListSection(
    currentUserId: String,
    chatRooms: List<ChatRoom>,
    friendships: List<Friendship>,
    onOpenRoom: (ChatRoom) -> Unit,
    onStartDirectChat: (Friendship) -> Unit,
    onExplorePeople: () -> Unit,
    onCreateGroupClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(friendships, key = { it.id }) { friendship ->
                            val friendName = friendship.friendName(currentUserId)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onStartDirectChat(friendship) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                            ) {
                                UserAvatarCircle(
                                    name = friendName,
                                    photoUrl = friendship.friendPhotoUrl(currentUserId),
                                    isGroup = false,
                                    sizeDp = 48,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = friendName,
                                    style = MaterialTheme.typography.labelSmall,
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
                        .padding(top = 16.dp),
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
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Conversations Yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Find JH Music users by email in the People tab and send a friend request. Once accepted, you can chat privately or start a group!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onExplorePeople,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("Find Friends by Email", color = Color.White)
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
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeopleDirectorySection(
    currentUserId: String,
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
                user.emailLower.contains(q) || user.displayName.lowercase().contains(q)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search JH Music users by email or name…") },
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
            text = "All JH Music Users (${filteredUsers.size}) • Friend request required to chat",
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
                                name = user.displayName,
                                photoUrl = user.photoUrl,
                                isGroup = false,
                                sizeDp = 46,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.displayName.ifBlank { "JH User" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = user.emailLower,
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
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
    onCreateGroup: (groupName: String, selectedFriends: List<Friendship>) -> Unit,
) {
    var groupName by remember { mutableStateOf("") }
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
                            .height(200.dp),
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
                    onCreateGroup(groupName, chosen)
                },
                enabled = groupName.trim().isNotEmpty() && selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
    sizeDp: Int,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    if (isGroup) {
                        listOf(Color(0xFF6366F1), Color(0xFFEC4899))
                    } else {
                        listOf(Color(0xFF10B981), Color(0xFF0EA5E9))
                    },
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!photoUrl.isNullOrBlank() && !isGroup) {
            AsyncImage(
                model = photoUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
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
