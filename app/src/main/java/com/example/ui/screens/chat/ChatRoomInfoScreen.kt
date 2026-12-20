package com.example.ui.screens.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.chat.ChatRoom
import com.example.chat.ChatUser
import com.example.chat.Friendship
import com.example.chat.OFFICIAL_COMMUNITY_DESC
import com.example.data.cloud.ListeningPresence
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val WaInfoBg = Color(0xFF0B141A)
internal val WaInfoSection = Color(0xFF111B21)
internal val WaInfoCard = Color(0xFF1F2C34)
internal val WaInfoInput = Color(0xFF202C33)
internal val WaInfoGreen = Color(0xFF00A884)
internal val WaInfoGreenBright = Color(0xFF25D366)
internal val WaInfoTextPrimary = Color(0xFFE9EDEF)
internal val WaInfoTextMuted = Color(0xFF8696A0)
internal val WaInfoDivider = Color(0xFF222E35)
internal val WaInfoDanger = Color(0xFFF15C6D)
internal val WaInfoAdminPillBg = Color(0xFF0A332C)

/**
 * Full-screen authentic WhatsApp Dark Mode Community / Group Info & About screen.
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

    var showEditAboutDialog by remember { mutableStateOf(false) }
    var showPermissionsExpanded by remember { mutableStateOf(isAdmin) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var showMemberSearch by remember { mutableStateOf(false) }
    var memberSearchQuery by remember { mutableStateOf("") }

    var selectedMemberUid by remember { mutableStateOf<String?>(null) }
    var editingTagUid by remember { mutableStateOf<String?>(null) }
    var editingTagText by remember { mutableStateOf("") }

    val invitableFriends = remember(friendships, room.memberUids, currentUser.userId) {
        friendships.filter { !room.memberUids.contains(it.friendUid(currentUser.userId)) }
    }

    val permissionsDirty = onlyAdminsCanMessage != room.onlyAdminsCanMessage ||
        onlyAdminsCanEditInfo != room.onlyAdminsCanEditInfo ||
        membersCanInvite != room.membersCanInvite ||
        publicJoin != room.publicJoin

    val createdDateLabel = remember(room.createdAt) {
        room.createdAt?.toDate()?.let { date ->
            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(date)
        }
    }
    val creatorName = remember(room.createdBy, room.memberNames, currentUser.userId) {
        if (room.createdBy == currentUser.userId) {
            "you"
        } else {
            room.memberNames[room.createdBy]?.ifBlank { null } ?: "Admin"
        }
    }

    val effectiveAbout = remember(description, room.officialCommunity) {
        description.trim().ifBlank {
            if (room.officialCommunity) OFFICIAL_COMMUNITY_DESC else ""
        }
    }

    val sortedMembers = remember(room.memberUids, room.adminUids, room.createdBy, room.memberNames, memberSearchQuery, currentUser.userId) {
        val q = memberSearchQuery.trim().lowercase()
        room.memberUids
            .filter { uid ->
                if (q.isEmpty()) {
                    true
                } else {
                    val mName = (room.memberNames[uid] ?: "Member").lowercase()
                    val mTag = room.resolvedMemberTag(uid).lowercase()
                    mName.contains(q) || mTag.contains(q)
                }
            }
            .sortedWith(
                compareByDescending<String> { it == currentUser.userId }
                    .thenByDescending { it == room.createdBy || room.adminUids.contains(it) }
                    .thenBy { (room.memberNames[it] ?: "Member").lowercase() },
            )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(onBack = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(WaInfoBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 1. Authentic WhatsApp Info Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoSection)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("room_info_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to conversation",
                        tint = WaInfoTextPrimary,
                    )
                }
                Text(
                    text = if (room.community) "Community info" else "Group info",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = WaInfoTextPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (canEditInfo) {
                    IconButton(
                        onClick = { showEditAboutDialog = true },
                        modifier = Modifier.testTag("room_info_edit_top_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit name and about",
                            tint = WaInfoTextPrimary,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                // 2. Centered WhatsApp Hero Card (Avatar + Name + Type/Member count + Action Pills)
                item(key = "wa_info_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        UserAvatarCircle(
                            name = name.ifBlank { room.name },
                            photoUrl = null,
                            isGroup = room.groupChat,
                            isCommunity = room.community,
                            sizeDp = 98,
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = name.ifBlank { room.name },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = WaInfoTextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (room.officialCommunity) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = "Official Community",
                                    tint = Color(0xFFFCD34D),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = buildString {
                                append(
                                    when {
                                        room.officialCommunity -> "Official Community"
                                        room.community -> "Community"
                                        else -> "Group"
                                    },
                                )
                                append(" · ")
                                append("${room.memberUids.size} ${if (room.memberUids.size == 1) "member" else "members"}")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaInfoTextMuted,
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // WhatsApp Quick Action Pills Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WaInfoQuickActionButton(
                                icon = Icons.AutoMirrored.Rounded.Chat,
                                label = "Message",
                                onClick = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("room_info_action_message"),
                            )
                            if (canInvite && invitableFriends.isNotEmpty()) {
                                WaInfoQuickActionButton(
                                    icon = Icons.Rounded.PersonAdd,
                                    label = "Add",
                                    onClick = { showInviteDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("room_info_action_add"),
                                )
                            }
                            if (canEditInfo) {
                                WaInfoQuickActionButton(
                                    icon = Icons.Rounded.Edit,
                                    label = "Edit About",
                                    onClick = { showEditAboutDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("room_info_action_edit"),
                                )
                            }
                            WaInfoQuickActionButton(
                                icon = Icons.Rounded.Search,
                                label = "Search",
                                onClick = { showMemberSearch = !showMemberSearch },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("room_info_action_search"),
                            )
                        }
                    }
                }

                item(key = "spacer_1") { Spacer(modifier = Modifier.height(10.dp)) }

                // 3. Dedicated WhatsApp "About / Description" Card
                item(key = "wa_info_about") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .clickable(enabled = canEditInfo) { showEditAboutDialog = true }
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .testTag("room_info_about_card"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (room.community) "About community" else "Description",
                                style = MaterialTheme.typography.labelLarge,
                                color = WaInfoGreen,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (canEditInfo) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit description",
                                    tint = WaInfoGreen,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        if (effectiveAbout.isNotBlank()) {
                            Text(
                                text = effectiveAbout,
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaInfoTextPrimary,
                                lineHeight = 21.sp,
                            )
                        } else {
                            Text(
                                text = if (canEditInfo) {
                                    if (room.community) "Add community description" else "Add group description"
                                } else {
                                    "No description added yet."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (canEditInfo) WaInfoGreen else WaInfoTextMuted,
                                fontWeight = if (canEditInfo) FontWeight.Medium else FontWeight.Normal,
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = buildString {
                                append("Created by $creatorName")
                                if (!createdDateLabel.isNullOrBlank()) {
                                    append(", $createdDateLabel")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = WaInfoTextMuted,
                        )
                    }
                }

                item(key = "spacer_2") { Spacer(modifier = Modifier.height(10.dp)) }

                // 4. WhatsApp Privacy, Visibility & Permissions Section Card
                item(key = "wa_info_permissions") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection),
                    ) {
                        // Encryption / Visibility Row
                        WaInfoStaticRow(
                            icon = if (room.publicJoin) Icons.Rounded.Public else Icons.Rounded.Lock,
                            title = if (room.publicJoin) "Public Community" else "Private Vault Chat",
                            subtitle = if (room.publicJoin) {
                                "Anyone in JH Music can discover and join this community."
                            } else {
                                "Messages are protected by your Chat Vault lock & optional encrypted backup."
                            },
                        )

                        HorizontalDivider(
                            color = WaInfoDivider,
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(start = 58.dp),
                        )

                        // Announcements / Mode Row
                        WaInfoStaticRow(
                            icon = Icons.Rounded.Campaign,
                            title = if (onlyAdminsCanMessage) "Announcements only" else "Open discussion",
                            subtitle = if (onlyAdminsCanMessage) {
                                "Only admins can send messages in this ${if (room.community) "community" else "group"}."
                            } else {
                                "All members can send messages, emojis, GIFs, photos, and voice notes."
                            },
                        )

                        HorizontalDivider(
                            color = WaInfoDivider,
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(start = 58.dp),
                        )

                        // Expandable WhatsApp Group / Community Permissions
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPermissionsExpanded = !showPermissionsExpanded }
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                                .testTag("room_info_permissions_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = WaInfoTextMuted,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (room.community) "Community permissions" else "Group permissions",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = WaInfoTextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = if (isAdmin) {
                                        "Manage who can message, edit info, or add friends"
                                    } else {
                                        "View current room permissions"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaInfoTextMuted,
                                )
                            }
                            Text(
                                text = if (showPermissionsExpanded) "Hide" else "Show",
                                style = MaterialTheme.typography.labelMedium,
                                color = WaInfoGreen,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        AnimatedVisibility(visible = showPermissionsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HorizontalDivider(color = WaInfoDivider, thickness = 0.6.dp)

                                WaPermissionSwitchRow(
                                    title = "Only admins can send messages",
                                    subtitle = "Announcement-only channel mode",
                                    checked = onlyAdminsCanMessage,
                                    enabled = isAdmin,
                                    onCheckedChange = { onlyAdminsCanMessage = it },
                                )

                                WaPermissionSwitchRow(
                                    title = "Only admins can edit info",
                                    subtitle = "Lock name and about description to admins",
                                    checked = onlyAdminsCanEditInfo,
                                    enabled = isAdmin,
                                    onCheckedChange = { onlyAdminsCanEditInfo = it },
                                )

                                WaPermissionSwitchRow(
                                    title = "Members can add friends",
                                    subtitle = "Allow members to invite friends here",
                                    checked = membersCanInvite,
                                    enabled = isAdmin,
                                    onCheckedChange = { membersCanInvite = it },
                                )

                                if (room.community && !room.officialCommunity) {
                                    WaPermissionSwitchRow(
                                        title = "Public join enabled",
                                        subtitle = "Visible in the Community tab for everyone",
                                        checked = publicJoin,
                                        enabled = isAdmin,
                                        onCheckedChange = { publicJoin = it },
                                    )
                                }

                                if (isAdmin && permissionsDirty) {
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
                                        colors = ButtonDefaults.buttonColors(containerColor = WaInfoGreen),
                                        shape = RoundedCornerShape(22.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("room_permissions_save_button"),
                                    ) {
                                        Text(
                                            text = "Save permissions",
                                            color = WaInfoBg,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "spacer_3") { Spacer(modifier = Modifier.height(10.dp)) }

                // 5. WhatsApp Members Section Header + Optional Search + Add Members Row
                item(key = "wa_info_members_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${room.memberUids.size} ${if (room.memberUids.size == 1) "member" else "members"}",
                                style = MaterialTheme.typography.labelLarge,
                                color = WaInfoTextMuted,
                                fontWeight = FontWeight.SemiBold,
                            )
                            IconButton(
                                onClick = {
                                    showMemberSearch = !showMemberSearch
                                    if (!showMemberSearch) memberSearchQuery = ""
                                },
                                modifier = Modifier.testTag("room_info_member_search_toggle"),
                            ) {
                                Icon(
                                    imageVector = if (showMemberSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = "Search members",
                                    tint = WaInfoTextMuted,
                                )
                            }
                        }

                        AnimatedVisibility(visible = showMemberSearch) {
                            OutlinedTextField(
                                value = memberSearchQuery,
                                onValueChange = { memberSearchQuery = it.take(60) },
                                placeholder = { Text("Search members or tags…", color = WaInfoTextMuted) },
                                singleLine = true,
                                shape = RoundedCornerShape(24.dp),
                                colors = waOutlinedFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }

                        if (canInvite && invitableFriends.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showInviteDialog = true }
                                    .padding(horizontal = 18.dp, vertical = 11.dp)
                                    .testTag("room_info_add_members_row"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(WaInfoGreen),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GroupAdd,
                                        contentDescription = null,
                                        tint = WaInfoBg,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = "Add members",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = WaInfoTextPrimary,
                                )
                            }
                        }
                    }
                }

                // 6. Flat WhatsApp Member Rows
                items(sortedMembers, key = { it }) { memberUid ->
                    val memberName = room.memberNames[memberUid]?.ifBlank { "Member" } ?: "Member"
                    val memberTag = room.resolvedMemberTag(memberUid)
                    val memberIsAdmin = room.adminUids.contains(memberUid) || room.createdBy == memberUid
                    val isMe = memberUid == currentUser.userId
                    val canManageMember = isAdmin || isMe

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .clickable(enabled = canManageMember) {
                                selectedMemberUid = memberUid
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatarCircle(
                                name = memberName,
                                photoUrl = null,
                                isGroup = false,
                                sizeDp = 42,
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = if (isMe) "You ($memberName)" else memberName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = WaInfoTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (memberTag.isNotBlank()) {
                                        MemberTagBadge(tag = memberTag)
                                    }
                                }
                                Text(
                                    text = if (canManageMember) {
                                        if (isMe) "Tap to edit your tag" else "Tap for admin & tag options"
                                    } else {
                                        "JH Chat member"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaInfoTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (memberIsAdmin) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(WaInfoAdminPillBg)
                                        .border(0.8.dp, WaInfoGreen.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = if (room.community) "Community Admin" else "Group Admin",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        color = WaInfoGreenBright,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(
                            color = WaInfoDivider,
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 74.dp),
                        )
                    }
                }

                item(key = "spacer_4") { Spacer(modifier = Modifier.height(10.dp)) }

                // 7. WhatsApp Exit Community / Group Action Card
                item(key = "wa_info_exit") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .clickable { showLeaveConfirm = true }
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                            .testTag("room_info_exit_button"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                            contentDescription = null,
                            tint = WaInfoDanger,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                        Text(
                            text = if (room.community) "Exit community" else "Exit group",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = WaInfoDanger,
                        )
                    }
                }
            }
        }
    }

    // Edit Name & About Description Dialog (WhatsApp Dark)
    if (showEditAboutDialog && canEditInfo) {
        var draftName by remember(name) { mutableStateOf(name) }
        var draftDesc by remember(description) { mutableStateOf(description) }

        AlertDialog(
            onDismissRequest = { showEditAboutDialog = false },
            containerColor = WaInfoCard,
            titleContentColor = WaInfoTextPrimary,
            textContentColor = WaInfoTextPrimary,
            title = {
                Text(
                    text = if (room.community) "Edit community info" else "Edit group info",
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it.take(100) },
                        label = { Text(if (room.community) "Community name" else "Group name") },
                        singleLine = true,
                        colors = waOutlinedFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_info_edit_name_input"),
                    )
                    OutlinedTextField(
                        value = draftDesc,
                        onValueChange = { draftDesc = it.take(400) },
                        label = { Text("About / Description") },
                        placeholder = { Text("Tell members what this space is about…", color = WaInfoTextMuted) },
                        minLines = 3,
                        maxLines = 6,
                        colors = waOutlinedFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_info_edit_desc_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        name = draftName.trim().ifBlank { room.name }
                        description = draftDesc.trim()
                        onSaveSettings(
                            name,
                            description,
                            onlyAdminsCanMessage,
                            onlyAdminsCanEditInfo,
                            membersCanInvite,
                            publicJoin,
                        )
                        showEditAboutDialog = false
                    },
                    enabled = draftName.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = WaInfoGreen),
                    modifier = Modifier.testTag("room_info_save_about_button"),
                ) {
                    Text("Save", color = WaInfoBg, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditAboutDialog = false }) {
                    Text("Cancel", color = WaInfoGreen)
                }
            },
        )
    }

    // Add Members Picker Dialog
    if (showInviteDialog && invitableFriends.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            containerColor = WaInfoCard,
            titleContentColor = WaInfoTextPrimary,
            textContentColor = WaInfoTextPrimary,
            title = { Text("Add members", fontWeight = FontWeight.SemiBold) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                ) {
                    items(invitableFriends, key = { it.id }) { friend ->
                        val fName = friend.friendName(currentUser.userId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onInviteFriends(listOf(friend))
                                    showInviteDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatarCircle(
                                name = fName,
                                photoUrl = friend.friendPhotoUrl(currentUser.userId),
                                isGroup = false,
                                sizeDp = 40,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = fName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaInfoTextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Add",
                                color = WaInfoGreen,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInviteDialog = false }) {
                    Text("Close", color = WaInfoGreen)
                }
            },
        )
    }

    // WhatsApp-style Member Action Menu Dialog (when tapping a member row)
    selectedMemberUid?.let { targetUid ->
        val memberName = room.memberNames[targetUid]?.ifBlank { "Member" } ?: "Member"
        val memberIsAdmin = room.adminUids.contains(targetUid) || room.createdBy == targetUid
        val isMe = targetUid == currentUser.userId

        AlertDialog(
            onDismissRequest = { selectedMemberUid = null },
            containerColor = WaInfoCard,
            titleContentColor = WaInfoTextPrimary,
            textContentColor = WaInfoTextPrimary,
            title = {
                Text(
                    text = if (isMe) "$memberName (You)" else memberName,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    WaMemberActionRow(
                        icon = Icons.Rounded.Badge,
                        label = "Edit member tag",
                        tint = WaInfoGreen,
                        onClick = {
                            selectedMemberUid = null
                            editingTagUid = targetUid
                            editingTagText = room.memberTags[targetUid].orEmpty()
                        },
                    )
                    if (isAdmin && !isMe && targetUid != room.createdBy) {
                        WaMemberActionRow(
                            icon = Icons.Rounded.AdminPanelSettings,
                            label = if (memberIsAdmin) "Dismiss as admin" else "Make admin",
                            tint = WaInfoTextPrimary,
                            onClick = {
                                onToggleAdmin(targetUid)
                                selectedMemberUid = null
                            },
                        )
                        WaMemberActionRow(
                            icon = Icons.Rounded.PersonRemove,
                            label = "Remove $memberName",
                            tint = WaInfoDanger,
                            onClick = {
                                onRemoveMember(targetUid)
                                selectedMemberUid = null
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMemberUid = null }) {
                    Text("Close", color = WaInfoGreen)
                }
            },
        )
    }

    // Edit Member Tag Dialog
    editingTagUid?.let { targetUid ->
        AlertDialog(
            onDismissRequest = { editingTagUid = null },
            containerColor = WaInfoCard,
            titleContentColor = WaInfoTextPrimary,
            textContentColor = WaInfoTextPrimary,
            title = {
                Text(
                    text = "Member tag for ${room.memberNames[targetUid] ?: "Member"}",
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                OutlinedTextField(
                    value = editingTagText,
                    onValueChange = { editingTagText = it.take(24) },
                    placeholder = { Text("e.g. VIP, Moderator, DJ", color = WaInfoTextMuted) },
                    singleLine = true,
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetMemberTag(targetUid, editingTagText)
                        editingTagUid = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaInfoGreen),
                ) {
                    Text("Save tag", color = WaInfoBg, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTagUid = null }) {
                    Text("Cancel", color = WaInfoGreen)
                }
            },
        )
    }

    // Confirm Exit Community / Group
    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            containerColor = WaInfoCard,
            titleContentColor = WaInfoTextPrimary,
            textContentColor = WaInfoTextMuted,
            title = { Text(if (room.community) "Exit community?" else "Exit group?") },
            text = {
                Text("You will leave \"${room.name}\" and stop receiving new messages from this room.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveRoom()
                        onDismiss()
                    },
                ) {
                    Text("Exit", color = WaInfoDanger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) {
                    Text("Cancel", color = WaInfoGreen)
                }
            },
        )
    }
}

/**
 * Full-screen authentic WhatsApp Dark Mode Contact Info & About screen for 1-on-1 Direct Chats.
 */
@Composable
fun DirectContactInfoDialog(
    peerName: String,
    peerTag: String,
    peerPresence: ListeningPresence?,
    onPlayFriendSong: (ListeningPresence) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeListening = peerPresence?.takeIf { it.isActivelyListeningNow() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(onBack = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(WaInfoBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoSection)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("contact_info_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to chat",
                        tint = WaInfoTextPrimary,
                    )
                }
                Text(
                    text = "Contact info",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = WaInfoTextPrimary,
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                item(key = "contact_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        UserAvatarCircle(
                            name = peerName,
                            photoUrl = null,
                            isGroup = false,
                            sizeDp = 104,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = WaInfoTextPrimary,
                            )
                            if (peerTag.isNotBlank()) {
                                MemberTagBadge(tag = peerTag)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (activeListening != null) {
                                "Listening on JH Music now"
                            } else {
                                "JH Chat Friend"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (activeListening != null) WaInfoGreen else WaInfoTextMuted,
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WaInfoQuickActionButton(
                                icon = Icons.AutoMirrored.Rounded.Chat,
                                label = "Message",
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f),
                            )
                            if (activeListening != null) {
                                WaInfoQuickActionButton(
                                    icon = Icons.Rounded.PlayArrow,
                                    label = "Play Song",
                                    onClick = {
                                        onPlayFriendSong(activeListening)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                item(key = "contact_gap_1") { Spacer(modifier = Modifier.height(10.dp)) }

                item(key = "contact_about") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "About & Activity",
                            style = MaterialTheme.typography.labelLarge,
                            color = WaInfoGreen,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (activeListening != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(WaInfoAdminPillBg)
                                    .clickable {
                                        onPlayFriendSong(activeListening)
                                        onDismiss()
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = WaInfoGreenBright,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeListening.trackTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = WaInfoTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (activeListening.trackArtist.isNotBlank()) {
                                        Text(
                                            text = activeListening.trackArtist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = WaInfoTextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = "Listen along",
                                    tint = WaInfoGreenBright,
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HeadsetOff,
                                    contentDescription = null,
                                    tint = WaInfoTextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Not listening to music right now",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WaInfoTextMuted,
                                )
                            }
                        }
                    }
                }

                item(key = "contact_gap_2") { Spacer(modifier = Modifier.height(10.dp)) }

                item(key = "contact_encryption") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection),
                    ) {
                        WaInfoStaticRow(
                            icon = Icons.Rounded.Lock,
                            title = "Vault Protected Chat",
                            subtitle = "Messages and View-Once photos in this chat are protected by your Chat Vault lock.",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaInfoQuickActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = WaInfoCard,
        modifier = modifier.heightIn(min = 66.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = WaInfoGreen,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = WaInfoTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WaInfoStaticRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = WaInfoTextMuted,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(22.dp),
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = WaInfoTextPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = WaInfoTextMuted,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun WaMemberActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun WaPermissionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) WaInfoTextPrimary else WaInfoTextMuted,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = WaInfoTextMuted,
                lineHeight = 17.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = waSwitchColors(),
        )
    }
}

@Composable
internal fun waSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = WaInfoBg,
    checkedTrackColor = WaInfoGreen,
    uncheckedThumbColor = WaInfoTextMuted,
    uncheckedTrackColor = WaInfoCard,
    uncheckedBorderColor = WaInfoTextMuted.copy(alpha = 0.5f),
)

@Composable
internal fun waOutlinedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = WaInfoTextPrimary,
    unfocusedTextColor = WaInfoTextPrimary,
    focusedContainerColor = WaInfoInput,
    unfocusedContainerColor = WaInfoInput,
    focusedBorderColor = WaInfoGreen,
    unfocusedBorderColor = WaInfoDivider,
    focusedLabelColor = WaInfoGreen,
    unfocusedLabelColor = WaInfoTextMuted,
    cursorColor = WaInfoGreen,
)
