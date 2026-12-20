package com.example.ui.screens.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
        else -> Color(0xFF25D366)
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
 * Full-screen authentic WhatsApp Dark Mode Profile, Tag & Privacy Settings page.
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
            // WhatsApp Dark Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoCard)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = WaInfoTextPrimary,
                    )
                }
                Text(
                    text = "Profile & Privacy",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = WaInfoTextPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        onSaveProfilePrivacy(nickname, memberTag, discoverable, hideEmail, allowGroupInvites)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("chat_profile_privacy_save"),
                ) {
                    Text(
                        text = "Save",
                        color = WaInfoGreen,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                // Profile Hero Preview
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    UserAvatarCircle(
                        name = nickname.ifBlank { currentUser.displayName },
                        photoUrl = currentUser.photoUrl,
                        isGroup = false,
                        sizeDp = 86,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = nickname.ifBlank { currentUser.displayName },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = WaInfoTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (memberTag.isNotBlank()) {
                            MemberTagBadge(tag = memberTag)
                        }
                    }
                    Text(
                        text = currentUser.emailLower,
                        style = MaterialTheme.typography.bodySmall,
                        color = WaInfoTextMuted,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Name & About Tag Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Profile & About Tag",
                        style = MaterialTheme.typography.labelLarge,
                        color = WaInfoGreen,
                        fontWeight = FontWeight.SemiBold,
                    )

                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it.take(40) },
                        label = { Text("Name (shown in chats & mentions)") },
                        placeholder = { Text(currentUser.displayName, color = WaInfoTextMuted) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = WaInfoTextMuted)
                        },
                        singleLine = true,
                        colors = waOutlinedFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_profile_nickname_input"),
                    )

                    OutlinedTextField(
                        value = memberTag,
                        onValueChange = { memberTag = it.take(24) },
                        label = { Text("About Tag / Badge") },
                        placeholder = { Text("e.g. Music Lover, VIP, DJ", color = WaInfoTextMuted) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Badge, contentDescription = null, tint = WaInfoTextMuted)
                        },
                        singleLine = true,
                        colors = waOutlinedFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_profile_tag_input"),
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presetTags.forEach { preset ->
                            val selected = memberTag.equals(preset, ignoreCase = true)
                            WaSelectablePill(
                                label = preset,
                                selected = selected,
                                onClick = { memberTag = preset },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // WhatsApp Privacy Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Privacy",
                        style = MaterialTheme.typography.labelLarge,
                        color = WaInfoGreen,
                        fontWeight = FontWeight.SemiBold,
                    )

                    WaPermissionSwitchRow(
                        title = "Discoverable in People",
                        subtitle = "Allow others to find you and send friend requests",
                        checked = discoverable,
                        onCheckedChange = { discoverable = it },
                    )

                    HorizontalDivider(color = WaInfoDivider, thickness = 0.5.dp)

                    WaPermissionSwitchRow(
                        title = "Hide email from strangers",
                        subtitle = "Mask your email in People directory until friends",
                        checked = hideEmail,
                        onCheckedChange = { hideEmail = it },
                    )

                    HorizontalDivider(color = WaInfoDivider, thickness = 0.5.dp)

                    WaPermissionSwitchRow(
                        title = "Hide notification preview",
                        subtitle = "Hide message content on lock screen & alerts",
                        checked = localHidePreview,
                        onCheckedChange = {
                            localHidePreview = it
                            onToggleHideNotificationPreview(it)
                        },
                    )

                    HorizontalDivider(color = WaInfoDivider, thickness = 0.5.dp)

                    WaPermissionSwitchRow(
                        title = "Share live listening activity",
                        subtitle = "Show accepted friends what song you're playing now",
                        checked = localShareListening,
                        onCheckedChange = {
                            localShareListening = it
                            onToggleShareListeningActivity(it)
                        },
                    )

                    HorizontalDivider(color = WaInfoDivider, thickness = 0.5.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Groups",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = WaInfoTextPrimary,
                            )
                            Text(
                                text = if (allowGroupInvites == "friends_only") {
                                    "Only accepted friends can add me"
                                } else {
                                    "Everyone can add me to groups"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = WaInfoTextMuted,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WaSelectablePill(
                                label = "Everyone",
                                selected = allowGroupInvites == "everyone",
                                onClick = { allowGroupInvites = "everyone" },
                            )
                            WaSelectablePill(
                                label = "Friends",
                                selected = allowGroupInvites == "friends_only",
                                onClick = { allowGroupInvites = "friends_only" },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // WhatsApp Chats & Security Links Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaInfoSection),
                ) {
                    WaSettingsNavRow(
                        icon = if (isDriveConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                        iconTint = WaInfoGreen,
                        title = "Chat backup",
                        subtitle = if (isDriveConnected) {
                            "Connected • Manage photos, GIFs & voice backup"
                        } else {
                            "Back up messages & media to cloud storage"
                        },
                        onClick = {
                            onDismiss()
                            onOpenDriveBackup()
                        },
                        modifier = Modifier.testTag("profile_open_drive_backup_button"),
                    )

                    HorizontalDivider(
                        color = WaInfoDivider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 58.dp),
                    )

                    WaSettingsNavRow(
                        icon = Icons.Rounded.Security,
                        iconTint = WaInfoGreen,
                        title = "Chat lock",
                        subtitle = "Vault PIN, password & fingerprint unlock",
                        onClick = {
                            onDismiss()
                            onOpenVaultLockSettings()
                        },
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Full-screen authentic WhatsApp Dark Mode "New community" page.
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
            // WhatsApp Dark Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoCard)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Cancel",
                        tint = WaInfoTextPrimary,
                    )
                }
                Text(
                    text = "New community",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = WaInfoTextPrimary,
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "community_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(WaInfoCard)
                                .border(1.5.dp, WaInfoGreen.copy(alpha = 0.55f), RoundedCornerShape(24.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = WaInfoGreen,
                                modifier = Modifier.size(42.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(100) },
                            label = { Text("Community name") },
                            placeholder = { Text("e.g. Sinhala Music Lovers", color = WaInfoTextMuted) },
                            singleLine = true,
                            colors = waOutlinedFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_community_name_input"),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it.take(400) },
                            label = { Text("Community description (About)") },
                            placeholder = { Text("Hi everyone! This community is for members to chat and share music.", color = WaInfoTextMuted) },
                            minLines = 3,
                            maxLines = 5,
                            colors = waOutlinedFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item(key = "comm_gap_1") { Spacer(modifier = Modifier.height(10.dp)) }

                item(key = "comm_settings") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WaInfoSection)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Community settings",
                            style = MaterialTheme.typography.labelLarge,
                            color = WaInfoGreen,
                            fontWeight = FontWeight.SemiBold,
                        )
                        WaPermissionSwitchRow(
                            title = "Public community",
                            subtitle = "Visible in the Community tab so anyone can join",
                            checked = publicJoin,
                            onCheckedChange = { publicJoin = it },
                        )
                        HorizontalDivider(color = WaInfoDivider, thickness = 0.5.dp)
                        WaPermissionSwitchRow(
                            title = "Only admins can send messages",
                            subtitle = "Announcement-only channel mode",
                            checked = onlyAdminsCanMessage,
                            onCheckedChange = { onlyAdminsCanMessage = it },
                        )
                    }
                }

                if (friendships.isNotEmpty()) {
                    item(key = "comm_gap_2") { Spacer(modifier = Modifier.height(10.dp)) }
                    item(key = "comm_friends_header") {
                        Text(
                            text = "Add friends (${selectedIds.size} selected)",
                            style = MaterialTheme.typography.labelLarge,
                            color = WaInfoGreen,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WaInfoSection)
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                        )
                    }
                    items(friendships.take(25), key = { it.id }) { friendship ->
                        val checked = selectedIds.contains(friendship.id)
                        val friendName = friendship.friendName(currentUserId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WaInfoSection)
                                .clickable {
                                    if (checked) selectedIds.remove(friendship.id) else selectedIds.add(friendship.id)
                                }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatarCircle(
                                name = friendName,
                                photoUrl = friendship.friendPhotoUrl(currentUserId),
                                isGroup = false,
                                sizeDp = 42,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = friendName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = WaInfoTextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { c ->
                                    if (c) {
                                        if (!selectedIds.contains(friendship.id)) selectedIds.add(friendship.id)
                                    } else {
                                        selectedIds.remove(friendship.id)
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = WaInfoGreen,
                                    uncheckedColor = WaInfoTextMuted,
                                    checkmarkColor = WaInfoBg,
                                ),
                            )
                        }
                    }
                }
            }

            // Bottom WhatsApp Green Create Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaInfoSection)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = {
                        val chosen = friendships.filter { selectedIds.contains(it.id) }
                        onCreateCommunity(name, description, publicJoin, onlyAdminsCanMessage, chosen)
                        onDismiss()
                    },
                    enabled = name.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WaInfoGreen,
                        disabledContainerColor = WaInfoCard,
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("create_community_confirm"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = if (name.trim().isNotEmpty()) WaInfoBg else WaInfoTextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Create community",
                        color = if (name.trim().isNotEmpty()) WaInfoBg else WaInfoTextMuted,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaSelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) WaInfoAdminPillBg else WaInfoCard)
            .border(
                width = 1.dp,
                color = if (selected) WaInfoGreen else WaInfoDivider,
                shape = RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) WaInfoGreenBright else WaInfoTextMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun WaSettingsNavRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = WaInfoTextPrimary,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = WaInfoTextMuted,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = WaInfoTextMuted,
        )
    }
}
