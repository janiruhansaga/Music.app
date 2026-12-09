package com.example.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chat.ChatRoom
import com.example.chat.ChatUser
import com.example.chat.Friendship

private val WhatsAppGreen = Color(0xFF00A884)
private val DeveloperGold = Color(0xFFF59E0B)
private val AdminIndigo = Color(0xFF818CF8)

/**
 * Reusable WhatsApp-style Member Tag pill badge (gold for Developer, indigo for Admin, emerald for custom tags).
 */
@Composable
fun MemberTagBadge(
    tag: String,
    modifier: Modifier = Modifier,
) {
    val clean = tag.trim()
    if (clean.isEmpty()) return

    val isDev = clean.equals("Developer", ignoreCase = true)
    val isAdmin = clean.equals("Admin", ignoreCase = true) || clean.equals("Creator", ignoreCase = true)
    val bgColor = when {
        isDev -> DeveloperGold.copy(alpha = 0.22f)
        isAdmin -> AdminIndigo.copy(alpha = 0.22f)
        else -> WhatsAppGreen.copy(alpha = 0.20f)
    }
    val fgColor = when {
        isDev -> Color(0xFFFCD34D)
        isAdmin -> Color(0xFFA5B4FC)
        else -> Color(0xFF34D399)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (isDev) {
            Icon(
                imageVector = Icons.Rounded.Verified,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = clean,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = fgColor,
            maxLines = 1,
        )
    }
}

/**
 * Profile Nickname, Custom Member Tag & Privacy Settings dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatProfilePrivacyDialog(
    currentUser: ChatUser,
    hideNotificationPreview: Boolean,
    shareListeningActivity: Boolean = true,
    isDriveConnected: Boolean = false,
    onSaveProfilePrivacy: (
        nickname: String,
        memberTag: String,
        discoverable: Boolean,
        hideEmail: Boolean,
        allowGroupInvites: String,
    ) -> Unit,
    onToggleHideNotificationPreview: (Boolean) -> Unit,
    onToggleShareListeningActivity: (Boolean) -> Unit = {},
    onOpenDriveBackup: () -> Unit = {},
    onOpenVaultLockSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    var nickname by remember(currentUser.nickname) { mutableStateOf(currentUser.nickname) }
    var memberTag by remember(currentUser.memberTag) { mutableStateOf(currentUser.effectiveTag) }
    var discoverable by remember(currentUser.discoverable) { mutableStateOf(currentUser.discoverable) }
    var hideEmail by remember(currentUser.hideEmail) { mutableStateOf(currentUser.hideEmail) }
    var allowGroupInvites by remember(currentUser.allowGroupInvites) { mutableStateOf(currentUser.allowGroupInvites) }
    var localHidePreview by remember(hideNotificationPreview) { mutableStateOf(hideNotificationPreview) }
    var localShareListening by remember(shareListeningActivity) { mutableStateOf(shareListeningActivity) }

    val presetTags = remember(currentUser.isDeveloper) {
        buildList {
            if (currentUser.isDeveloper) add("Developer")
            addAll(listOf("Music Lover", "VIP", "DJ", "Producer", "Listener"))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.PrivacyTip,
                contentDescription = null,
                tint = WhatsAppGreen,
            )
        },
        title = { Text("Profile, Tag & Privacy") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.take(40) },
                    label = { Text("Nickname (shown in chats & mentions)") },
                    placeholder = { Text(currentUser.displayName) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_profile_nickname_input"),
                )

                OutlinedTextField(
                    value = memberTag,
                    onValueChange = { memberTag = it.take(24) },
                    label = { Text("Member Tag / Badge") },
                    placeholder = { Text("e.g. Music Lover, VIP, DJ") },
                    leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_profile_tag_input"),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    presetTags.forEach { preset ->
                        FilterChip(
                            selected = memberTag.equals(preset, ignoreCase = true),
                            onClick = { memberTag = preset },
                            label = { Text(preset, fontSize = 11.sp) },
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Privacy Controls",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = WhatsAppGreen,
                )

                PermissionToggleRow(
                    title = "Discoverable in People",
                    subtitle = "Allow others to find you and send friend requests",
                    checked = discoverable,
                    onCheckedChange = { discoverable = it },
                )

                PermissionToggleRow(
                    title = "Hide Email from Strangers",
                    subtitle = "Mask your email in People directory until friends",
                    checked = hideEmail,
                    onCheckedChange = { hideEmail = it },
                )

                PermissionToggleRow(
                    title = "Hide Notification Preview",
                    subtitle = "Hide message content on lock screen & alerts",
                    checked = localHidePreview,
                    onCheckedChange = {
                        localHidePreview = it
                        onToggleHideNotificationPreview(it)
                    },
                )

                PermissionToggleRow(
                    title = "Share Live Listening with Friends",
                    subtitle = "Show accepted friends what song you're playing now (or 'Not listening')",
                    checked = localShareListening,
                    onCheckedChange = {
                        localShareListening = it
                        onToggleShareListeningActivity(it)
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Who can add me to groups", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (allowGroupInvites == "friends_only") "Accepted friends only" else "Everyone",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = allowGroupInvites == "everyone",
                            onClick = { allowGroupInvites = "everyone" },
                            label = { Text("All", fontSize = 11.sp) },
                        )
                        FilterChip(
                            selected = allowGroupInvites == "friends_only",
                            onClick = { allowGroupInvites = "friends_only" },
                            label = { Text("Friends", fontSize = 11.sp) },
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenDriveBackup()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_open_drive_backup_button"),
                ) {
                    Icon(
                        imageVector = if (isDriveConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        tint = WhatsAppGreen,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isDriveConnected) {
                            "Google Drive Chat Storage (Connected)"
                        } else {
                            "Set Up Google Drive Chat Storage"
                        },
                    )
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenVaultLockSettings()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Vault PIN & Fingerprint Lock")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveProfilePrivacy(nickname, memberTag, discoverable, hideEmail, allowGroupInvites)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                modifier = Modifier.testTag("chat_profile_privacy_save"),
            ) {
                Text("Save", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Dialog to create a new JH Music Community (Public or Private, with WhatsApp-style permissions).
 */
@Composable
fun CreateCommunityDialog(
    currentUserId: String,
    friendships: List<Friendship>,
    onDismiss: () -> Unit,
    onCreateCommunity: (
        name: String,
        description: String,
        publicJoin: Boolean,
        onlyAdminsCanMessage: Boolean,
        selectedFriends: List<Friendship>,
    ) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var publicJoin by remember { mutableStateOf(true) }
    var onlyAdminsCanMessage by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Groups, contentDescription = null, tint = WhatsAppGreen) },
        title = { Text("Create Community") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(100) },
                    label = { Text("Community Name") },
                    placeholder = { Text("e.g. Sinhala Slowed & Reverb Lovers") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_community_name_input"),
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(400) },
                    label = { Text("Description & Rules") },
                    placeholder = { Text("What is this community about?") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                PermissionToggleRow(
                    title = "Public Community",
                    subtitle = "Visible in Communities tab so anyone can join",
                    checked = publicJoin,
                    onCheckedChange = { publicJoin = it },
                )

                PermissionToggleRow(
                    title = "Only Admins Can Post",
                    subtitle = "Announcement-only channel mode",
                    checked = onlyAdminsCanMessage,
                    onCheckedChange = { onlyAdminsCanMessage = it },
                )

                if (friendships.isNotEmpty()) {
                    Text(
                        text = "Invite Friends (Optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    friendships.take(15).forEach { friendship ->
                        val checked = selectedIds.contains(friendship.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIds.remove(friendship.id) else selectedIds.add(friendship.id)
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { c ->
                                    if (c) {
                                        if (!selectedIds.contains(friendship.id)) selectedIds.add(friendship.id)
                                    } else {
                                        selectedIds.remove(friendship.id)
                                    }
                                },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(friendship.friendName(currentUserId), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = friendships.filter { selectedIds.contains(it.id) }
                    onCreateCommunity(name, description, publicJoin, onlyAdminsCanMessage, chosen)
                    onDismiss()
                },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                modifier = Modifier.testTag("create_community_confirm"),
            ) {
                Text("Create", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * WhatsApp-style Group & Community Info, Permissions, Admin Management & Member Tag Editor.
 */
@Composable
fun RoomInfoAndPermissionsDialog(
    room: ChatRoom,
    currentUser: ChatUser,
    friendships: List<Friendship>,
    onSaveSettings: (
        name: String,
        description: String,
        onlyAdminsCanMessage: Boolean,
        onlyAdminsCanEditInfo: Boolean,
        membersCanInvite: Boolean,
        publicJoin: Boolean,
    ) -> Unit,
    onSetMemberTag: (targetUid: String, tag: String) -> Unit,
    onToggleAdmin: (targetUid: String) -> Unit,
    onRemoveMember: (targetUid: String) -> Unit,
    onInviteFriends: (List<Friendship>) -> Unit,
    onLeaveRoom: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isAdmin = room.isAdmin(currentUser.userId, currentUser.emailLower)
    val canEditInfo = room.canEditRoomInfo(currentUser.userId, currentUser.emailLower)
    val canInvite = room.canInviteMembers(currentUser.userId, currentUser.emailLower)

    var name by remember(room.name) { mutableStateOf(room.name) }
    var description by remember(room.description) { mutableStateOf(room.description) }
    var onlyAdminsCanMessage by remember(room.onlyAdminsCanMessage) { mutableStateOf(room.onlyAdminsCanMessage) }
    var onlyAdminsCanEditInfo by remember(room.onlyAdminsCanEditInfo) { mutableStateOf(room.onlyAdminsCanEditInfo) }
    var membersCanInvite by remember(room.membersCanInvite) { mutableStateOf(room.membersCanInvite) }
    var publicJoin by remember(room.publicJoin) { mutableStateOf(room.publicJoin) }

    var editingTagUid by remember { mutableStateOf<String?>(null) }
    var editingTagText by remember { mutableStateOf("") }
    var showInvitePicker by remember { mutableStateOf(false) }

    val invitableFriends = remember(friendships, room.memberUids, currentUser.userId) {
        friendships.filter { !room.memberUids.contains(it.friendUid(currentUser.userId)) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (room.community) "Community Permissions" else "Group Permissions",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (room.officialCommunity) {
                    MemberTagBadge(tag = "Official")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (canEditInfo) name = it.take(100) },
                    enabled = canEditInfo,
                    label = { Text(if (room.community) "Community Name" else "Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { if (canEditInfo) description = it.take(400) },
                    enabled = canEditInfo,
                    label = { Text("Description") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = WhatsAppGreen, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (isAdmin) "WhatsApp-Style Permissions (Admin)" else "Room Permissions (View Only)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = WhatsAppGreen,
                    )
                }

                PermissionToggleRow(
                    title = "Only Admins Can Send Messages",
                    subtitle = "Turn on for announcements & broadcast mode",
                    checked = onlyAdminsCanMessage,
                    enabled = isAdmin,
                    onCheckedChange = { onlyAdminsCanMessage = it },
                )

                PermissionToggleRow(
                    title = "Only Admins Can Edit Info",
                    subtitle = "Lock name & description to admins",
                    checked = onlyAdminsCanEditInfo,
                    enabled = isAdmin,
                    onCheckedChange = { onlyAdminsCanEditInfo = it },
                )

                PermissionToggleRow(
                    title = "Members Can Add Friends",
                    subtitle = "Allow members to invite friends into this room",
                    checked = membersCanInvite,
                    enabled = isAdmin,
                    onCheckedChange = { membersCanInvite = it },
                )

                if (room.community && !room.officialCommunity) {
                    PermissionToggleRow(
                        title = "Public Join Enabled",
                        subtitle = "Anyone in JH Music can discover and join",
                        checked = publicJoin,
                        enabled = isAdmin,
                        onCheckedChange = { publicJoin = it },
                    )
                }

                if (isAdmin || canEditInfo) {
                    Button(
                        onClick = {
                            onSaveSettings(
                                name,
                                description,
                                onlyAdminsCanMessage,
                                onlyAdminsCanEditInfo,
                                membersCanInvite,
                                publicJoin,
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_permissions_save_button"),
                    ) {
                        Text("Save Info & Permissions", color = Color.White)
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Members & Tags (${room.memberUids.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (canInvite && invitableFriends.isNotEmpty()) {
                        TextButton(onClick = { showInvitePicker = !showInvitePicker }) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                }

                if (showInvitePicker && invitableFriends.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Tap a friend to add:", style = MaterialTheme.typography.labelSmall)
                            invitableFriends.forEach { friend ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onInviteFriends(listOf(friend))
                                            showInvitePicker = false
                                        }
                                        .padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(friend.friendName(currentUser.userId), style = MaterialTheme.typography.bodySmall)
                                    Text("Invite +", color = WhatsAppGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Inline tag editor when editing a member's tag
                editingTagUid?.let { targetUid ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WhatsAppGreen.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Set Member Tag for ${room.memberNames[targetUid] ?: "Member"}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            OutlinedTextField(
                                value = editingTagText,
                                onValueChange = { editingTagText = it.take(24) },
                                placeholder = { Text("e.g. VIP, Moderator, DJ, Supporter") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { editingTagUid = null }) { Text("Cancel") }
                                Button(
                                    onClick = {
                                        onSetMemberTag(targetUid, editingTagText)
                                        editingTagUid = null
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                                ) {
                                    Text("Apply Tag", color = Color.White)
                                }
                            }
                        }
                    }
                }

                // Member rows
                room.memberUids.forEach { memberUid ->
                    val memberName = room.memberNames[memberUid]?.ifBlank { "Member" } ?: "Member"
                    val memberTag = room.resolvedMemberTag(memberUid)
                    val memberIsAdmin = room.adminUids.contains(memberUid) || room.createdBy == memberUid
                    val isMe = memberUid == currentUser.userId

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (isMe) "$memberName (You)" else memberName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (memberTag.isNotBlank()) {
                                    MemberTagBadge(tag = memberTag)
                                }
                            }
                            if (memberIsAdmin && !memberTag.equals("Admin", ignoreCase = true) && !memberTag.equals("Developer", ignoreCase = true)) {
                                Text("Admin", style = MaterialTheme.typography.labelSmall, color = AdminIndigo)
                            }
                        }

                        // Tag edit button (admin can tag anyone; user can tag themselves)
                        if (isAdmin || isMe) {
                            IconButton(
                                onClick = {
                                    editingTagUid = memberUid
                                    editingTagText = room.memberTags[memberUid].orEmpty()
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Badge,
                                    contentDescription = "Set member tag",
                                    tint = WhatsAppGreen,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        // Promote / Demote Admin & Remove buttons (admin only, not on creator/self)
                        if (isAdmin && !isMe && memberUid != room.createdBy) {
                            IconButton(
                                onClick = { onToggleAdmin(memberUid) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AdminPanelSettings,
                                    contentDescription = if (memberIsAdmin) "Remove admin" else "Make admin",
                                    tint = if (memberIsAdmin) AdminIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { onRemoveMember(memberUid) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PersonRemove,
                                    contentDescription = "Remove member",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                OutlinedButton(
                    onClick = {
                        onLeaveRoom()
                        onDismiss()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (room.community) "Leave Community" else "Leave Group")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun PermissionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
