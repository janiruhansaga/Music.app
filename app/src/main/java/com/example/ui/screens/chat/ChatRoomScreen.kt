package com.example.ui.screens.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.chat.ChatMediaHelper
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.example.chat.ChatRoom
import com.example.chat.ChatUser
import com.example.chat.Friendship
import com.example.data.cloud.ListeningPresence
import com.example.security.SecureScreenEffect
import com.example.security.SensitiveClipboardHelper

@Composable
fun ChatRoomScreen(
    room: ChatRoom,
    currentUser: ChatUser,
    friendships: List<Friendship>,
    peerListeningPresence: ListeningPresence? = null,
    messages: List<ChatMessage>,
    replyingToMessage: ChatMessage?,
    isSendingMedia: Boolean,
    isRecordingVoice: Boolean,
    recordingElapsedMs: Int,
    playingVoiceMessageId: String?,
    playingVoiceProgress: Float,
    onBack: () -> Unit,
    onLockNow: () -> Unit,
    onPauseMusicForVoice: () -> Unit,
    onPlayFriendSong: (ListeningPresence) -> Unit = {},
    onSetReplyingTo: (ChatMessage?) -> Unit,
    onSendText: (text: String, mentionedUids: List<String>) -> Unit,
    onSendPhoto: (uri: Uri, oneTime: Boolean, caption: String) -> Unit,
    onSendGifUrl: (gifUrl: String, caption: String) -> Unit = { _, _ -> },
    onSendGifUri: (uri: Uri, caption: String) -> Unit = { _, _ -> },
    onToggleReaction: (ChatMessage, String) -> Unit = { _, _ -> },
    onStartVoiceRecording: () -> Unit,
    onStopAndSendVoiceRecording: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenOneTimePhoto: (ChatMessage) -> Unit,
    onSaveRoomSettings: (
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
) {
    SecureScreenEffect(enabled = true)

    val currentUserId = currentUser.userId
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val listState = rememberLazyListState()

    var messageInput by remember { mutableStateOf("") }
    val explicitMentionedUids = remember { mutableStateListOf<String>() }
    var showMentionMenuForced by remember { mutableStateOf(false) }
    var showRoomPermissionsDialog by remember { mutableStateOf(false) }
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var micPermissionDeniedHint by remember { mutableStateOf(false) }

    // WhatsApp-style Emoji/GIF tray + long-press reaction popup + full-screen media lightbox
    var showEmojiGifTray by remember { mutableStateOf(false) }
    var activePickerTab by remember { mutableStateOf(ChatPickerTab.EMOJI) }
    var reactionTargetMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var previewMediaMessage by remember { mutableStateOf<ChatMessage?>(null) }

    // Close Emoji/GIF tray first on Back press, just like WhatsApp!
    BackHandler {
        if (showEmojiGifTray) {
            showEmojiGifTray = false
        } else {
            onBack()
        }
    }

    val canSend = remember(room, currentUser) {
        room.canSendMessages(currentUserId, currentUser.emailLower)
    }

    // Detect active @mention query at the end of input (WhatsApp-style)
    val activeMentionQuery: String? = remember(messageInput, showMentionMenuForced, room.groupChat, room.community) {
        if (!room.groupChat && !room.community) return@remember null
        val match = Regex("(?:^|\\s)@([\\w\\s]{0,20})$").find(messageInput)
        when {
            match != null -> match.groupValues[1].trim()
            showMentionMenuForced -> ""
            else -> null
        }
    }

    val mentionCandidates = remember(room.memberUids, room.memberNames, room.memberTags, activeMentionQuery, currentUserId) {
        if (activeMentionQuery == null) {
            emptyList()
        } else {
            val q = activeMentionQuery.lowercase()
            room.memberUids
                .filter { it != currentUserId }
                .map { uid ->
                    Triple(
                        uid,
                        room.memberNames[uid]?.ifBlank { "Member" } ?: "Member",
                        room.resolvedMemberTag(uid),
                    )
                }
                .filter { (_, name, tag) ->
                    q.isEmpty() || name.lowercase().contains(q) || tag.lowercase().contains(q)
                }
                .take(8)
        }
    }

    fun insertMention(uid: String, displayName: String) {
        val replacement = "@$displayName "
        val updated = if (Regex("(?:^|\\s)@[\\w\\s]{0,20}$").containsMatchIn(messageInput)) {
            messageInput.replace(Regex("(@[\\w\\s]{0,20})$"), replacement)
        } else {
            val sep = if (messageInput.isEmpty() || messageInput.endsWith(" ")) "" else " "
            "$messageInput$sep$replacement"
        }
        messageInput = updated.take(2000)
        if (!explicitMentionedUids.contains(uid)) {
            explicitMentionedUids.add(uid)
        }
        showMentionMenuForced = false
    }

    fun removeLastCodePoint(input: String): String {
        if (input.isEmpty()) return ""
        val lastIdx = input.offsetByCodePoints(input.length, -1)
        return input.substring(0, lastIdx)
    }

    // Zero-permission Android Photo Picker for Photos, View-Once, & Gallery GIFs
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingPhotoUri = uri
        }
    }

    // Zero-permission Android Photo Picker filtered to animated GIFs from device
    val gifPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            showEmojiGifTray = false
            onSendGifUri(uri, "")
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            micPermissionDeniedHint = false
            showEmojiGifTray = false
            onPauseMusicForVoice()
            onStartVoiceRecording()
        } else {
            micPermissionDeniedHint = true
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val roomTitle = remember(room, currentUserId) { room.displayTitle(currentUserId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .whatsappChatWallpaper()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // 1. WhatsApp-Style Top Conversation Bar
        Surface(
            color = WaHeaderDark,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_room_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to chats",
                        tint = Color(0xFFE9EDEF),
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            showRoomPermissionsDialog = true
                        }
                        .padding(vertical = 2.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UserAvatarCircle(
                        name = roomTitle,
                        photoUrl = null,
                        isGroup = room.groupChat,
                        isCommunity = room.community,
                        sizeDp = 40,
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = roomTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFE9EDEF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (room.officialCommunity) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = "Official",
                                    tint = Color(0xFFFCD34D),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        val isPeerListening = !room.groupChat && !room.community &&
                            peerListeningPresence?.isActivelyListeningNow() == true
                        Text(
                            text = when {
                                room.officialCommunity -> "${room.memberUids.size} members · Tap for community info"
                                room.community -> "${room.memberUids.size} members · Tap for community info"
                                room.groupChat -> "${room.memberUids.size} members · Tap for group info"
                                isPeerListening && peerListeningPresence != null ->
                                    "♪ Listening: ${peerListeningPresence.trackTitle}"
                                else -> "Tap here for contact info"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPeerListening) WaAccentGreen else WaMutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                IconButton(
                    onClick = { showRoomPermissionsDialog = true },
                    modifier = Modifier.testTag("chat_room_permissions_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = if (room.community) "Community info" else if (room.groupChat) "Group info" else "Contact info",
                        tint = Color(0xFFE9EDEF).copy(alpha = 0.88f),
                    )
                }

                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("chat_room_lock_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock chat vault",
                        tint = Color(0xFFE9EDEF).copy(alpha = 0.85f),
                    )
                }
            }
        }

        // Live 1-on-1 Friend Now Listening Bar
        if (!room.groupChat && !room.community) {
            val activePeer = peerListeningPresence?.takeIf { it.isActivelyListeningNow() }
            if (activePeer != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F2F28))
                        .clickable { onPlayFriendSong(activePeer) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("chat_room_friend_listening_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = WaAccentGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Listening now: ${activePeer.trackTitle}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (activePeer.trackArtist.isNotBlank()) {
                            Text(
                                text = activePeer.trackArtist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFA7F3D0),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WaAccentGreen,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play friend's song",
                                tint = Color(0xFF0B141A),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Listen",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0B141A),
                            )
                        }
                    }
                }
            }
        }

        if (micPermissionDeniedHint) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Microphone permission is needed to record voice messages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("Allow")
                }
            }
        }

        // 2. WhatsApp-Style Messages Stream (Date Pills + Grouped Tail Bubbles + Emoji Reactions)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!room.community) {
                item(key = "private_vault_notice_pill") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = WaDatePillBg,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = Color(0xFFFCD34D),
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Long-press any message to react or reply • View-Once photos are never backed up",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFCD34D).copy(alpha = 0.9f),
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }

            if (room.description.isNotBlank()) {
                item(key = "room_description_pill") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = WaDatePillBg,
                        ) {
                            Text(
                                text = room.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD1D7DB),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            if (messages.isEmpty()) {
                item(key = "chat_room_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = WaDatePillBg.copy(alpha = 0.92f),
                            modifier = Modifier.padding(horizontal = 24.dp),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(20.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = WaAccentGreen,
                                    modifier = Modifier.size(34.dp),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (room.officialCommunity) {
                                        "Welcome to JH Music Official Community"
                                    } else {
                                        "Start chatting with emojis, GIFs & voice"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFE9EDEF),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (room.officialCommunity) {
                                        "Share your feedback, feature ideas, or bug reports directly with the developer!"
                                    } else {
                                        "Tap the emoji icon for Emojis & GIFs, long-press any message to react or reply, or send voice notes & photos."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaMutedText,
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                    val prevMsg = messages.getOrNull(index - 1)
                    val curDay = messageDayKey(msg)
                    val prevDay = prevMsg?.let { messageDayKey(it) }
                    if (index == 0 || curDay != prevDay) {
                        val dateLabel = msg.createdAt?.toDate()?.let { formatWhatsAppDaySeparator(it) } ?: "Today"
                        WhatsAppDateSeparatorPill(label = dateLabel)
                    }

                    val isMine = msg.senderId == currentUserId
                    val isFirstInGroup = prevMsg == null || prevMsg.senderId != msg.senderId || curDay != prevDay
                    val resolvedTag = msg.senderTag.ifBlank { room.resolvedMemberTag(msg.senderId) }

                    WhatsAppMessageBubbleRow(
                        message = msg,
                        currentUserId = currentUserId,
                        senderTag = resolvedTag,
                        isMine = isMine,
                        isFirstInGroup = isFirstInGroup,
                        showSenderHeader = (room.groupChat || room.community) && !isMine && isFirstInGroup,
                        isVoicePlaying = playingVoiceMessageId == msg.id,
                        voiceProgress = if (playingVoiceMessageId == msg.id) playingVoiceProgress else 0f,
                        onLongPressActions = { reactionTargetMessage = msg },
                        onReplyClick = { onSetReplyingTo(msg) },
                        onToggleReaction = { emoji -> onToggleReaction(msg, emoji) },
                        onToggleVoicePlay = {
                            if (playingVoiceMessageId != msg.id) {
                                onPauseMusicForVoice()
                            }
                            onToggleVoicePlayback(msg)
                        },
                        onOpenOneTimePhoto = { onOpenOneTimePhoto(msg) },
                        onOpenMediaPreview = { previewMediaMessage = it },
                    )
                }
            }
        }

        if (isSendingMedia) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WaAccentGreen)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sending media…",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaMutedText,
                )
            }
        }

        // 3. @Mention Autocomplete Picker
        AnimatedVisibility(visible = mentionCandidates.isNotEmpty() && canSend) {
            Surface(
                color = WaHeaderDark,
                tonalElevation = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                    ) {
                        items(mentionCandidates, key = { it.first }) { (uid, name, tag) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { insertMention(uid, name) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                UserAvatarCircle(name = name, photoUrl = null, isGroup = false, sizeDp = 32)
                                Text(
                                    text = "@$name",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = WaMentionColor,
                                )
                                if (tag.isNotBlank()) {
                                    MemberTagBadge(tag = tag)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. WhatsApp-Style Quote Reply Preview Bar above Composer
        AnimatedVisibility(visible = replyingToMessage != null && canSend) {
            replyingToMessage?.let { quoted ->
                val quotedPreview = when (quoted.parsedType) {
                    ChatMessageType.TEXT -> quoted.text
                    ChatMessageType.PHOTO -> quoted.text.ifBlank { "📷 Photo" }
                    ChatMessageType.ONE_TIME_PHOTO -> "🔒 View-Once Photo"
                    ChatMessageType.VOICE -> "🎤 Voice Note"
                    ChatMessageType.GIF -> quoted.text.ifBlank { "🎬 GIF" }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(WaComposerPillDark)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(WaAccentGreen),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = quoted.senderName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = WaAccentGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = quotedPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD1D7DB),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { onSetReplyingTo(null) },
                        modifier = Modifier.testTag("chat_cancel_reply_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel reply",
                            tint = WaMutedText,
                        )
                    }
                }
            }
        }

        // 5. Authentic WhatsApp Floating Pill Composer Bar + Circular Mic/Send Button
        if (!canSend) {
            Surface(
                color = WaHeaderDark,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Campaign,
                        contentDescription = null,
                        tint = WaMutedText,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Only admins can send messages in this ${if (room.community) "community" else "group"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WaMutedText,
                    )
                }
            }
        } else if (isRecordingVoice) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaHeaderDark)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onCancelVoiceRecording,
                    modifier = Modifier.testTag("chat_voice_cancel_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Cancel voice recording",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444)),
                    )
                    Text(
                        text = "${formatDurationSeconds(recordingElapsedMs)} / 0:45",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFE9EDEF),
                    )
                }

                IconButton(
                    onClick = onStopAndSendVoiceRecording,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(WaAccentGreen)
                        .testTag("chat_voice_send_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send voice message",
                        tint = Color.White,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // WhatsApp rounded pill composer
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(WaComposerPillDark)
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Emoji / Keyboard toggle (left side of pill)
                    IconButton(
                        onClick = {
                            if (showEmojiGifTray) {
                                showEmojiGifTray = false
                                keyboardController?.show()
                            } else {
                                keyboardController?.hide()
                                activePickerTab = ChatPickerTab.EMOJI
                                showEmojiGifTray = true
                            }
                        },
                        modifier = Modifier.testTag("chat_emoji_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (showEmojiGifTray) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                            contentDescription = if (showEmojiGifTray) "Show keyboard" else "Open emoji and GIF picker",
                            tint = if (showEmojiGifTray) WaAccentGreen else WaMutedText,
                        )
                    }

                    // Borderless WhatsApp text input
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (messageInput.isEmpty()) {
                            Text(
                                text = if (room.groupChat || room.community) "Message" else "Message",
                                color = WaMutedText,
                                fontSize = 15.sp,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = messageInput,
                            onValueChange = {
                                messageInput = it.take(2000)
                                if (showMentionMenuForced && !it.contains("@")) {
                                    showMentionMenuForced = false
                                }
                            },
                            textStyle = TextStyle(
                                color = Color(0xFFE9EDEF),
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                            ),
                            maxLines = 4,
                            cursorBrush = SolidColor(WaAccentGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused && showEmojiGifTray) {
                                        showEmojiGifTray = false
                                    }
                                }
                                .testTag("chat_message_input"),
                        )
                    }

                    if (room.groupChat || room.community) {
                        IconButton(
                            onClick = { showMentionMenuForced = !showMentionMenuForced },
                            modifier = Modifier.testTag("chat_mention_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = "Mention a member",
                                tint = if (showMentionMenuForced) WaMentionColor else WaMutedText,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }

                    // Quick GIF tray button inside pill
                    if (messageInput.isEmpty()) {
                        IconButton(
                            onClick = {
                                val wasGifOpen = showEmojiGifTray && activePickerTab == ChatPickerTab.GIF
                                keyboardController?.hide()
                                activePickerTab = ChatPickerTab.GIF
                                showEmojiGifTray = !wasGifOpen
                            },
                            enabled = !isSendingMedia,
                            modifier = Modifier.testTag("chat_gif_shortcut_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GifBox,
                                contentDescription = "Send GIF",
                                tint = if (showEmojiGifTray && activePickerTab == ChatPickerTab.GIF) WaAccentGreen else WaMutedText,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    // Attach Photo / View-Once / GIF button inside pill
                    IconButton(
                        onClick = {
                            showEmojiGifTray = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !isSendingMedia,
                        modifier = Modifier.testTag("chat_attach_photo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = "Attach photo, GIF, or View-Once photo",
                            tint = WaMutedText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                // WhatsApp circular green Send or Voice Mic button
                if (messageInput.trim().isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val toSend = messageInput
                            val mentions = explicitMentionedUids.toList()
                            messageInput = ""
                            explicitMentionedUids.clear()
                            showMentionMenuForced = false
                            onSendText(toSend, mentions)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(WaAccentGreen)
                            .testTag("chat_send_text_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send message",
                            tint = Color(0xFF0B141A),
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                showEmojiGifTray = false
                                onPauseMusicForVoice()
                                onStartVoiceRecording()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = !isSendingMedia,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(WaAccentGreen)
                            .testTag("chat_record_voice_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Record voice message",
                            tint = Color(0xFF0B141A),
                        )
                    }
                }
            }
        }

        // 6. WhatsApp-style Slide-Up Emoji & GIF Picker Tray
        AnimatedVisibility(visible = showEmojiGifTray && canSend && !isRecordingVoice) {
            ChatEmojiGifPickerTray(
                activeTab = activePickerTab,
                onSelectTab = { activePickerTab = it },
                onInsertEmoji = { emoji ->
                    if (messageInput.length + emoji.length <= 2000) {
                        messageInput += emoji
                    }
                },
                onBackspace = {
                    messageInput = removeLastCodePoint(messageInput)
                },
                onSelectGifUrl = { gifUrl, label ->
                    showEmojiGifTray = false
                    onSendGifUrl(gifUrl, label)
                },
                onPickGifFromDevice = {
                    gifPickerLauncher.launch(
                        PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.SingleMimeType("image/gif"),
                        ),
                    )
                },
            )
        }
    }

    // Long-press WhatsApp Quick Emoji Reaction & Action Dialog
    reactionTargetMessage?.let { target ->
        MessageActionAndReactionDialog(
            message = target,
            currentUserReaction = target.reactions[currentUserId],
            onSelectReaction = { emoji -> onToggleReaction(target, emoji) },
            onReply = { onSetReplyingTo(target) },
            onCopyText = if (target.text.isNotBlank()) {
                { SensitiveClipboardHelper.copySensitive(context, "JH Chat Message", target.text) }
            } else {
                null
            },
            onDismiss = { reactionTargetMessage = null },
        )
    }

    // Full-screen Photo / Animated GIF Lightbox
    previewMediaMessage?.let { mediaMsg ->
        FullscreenMediaPreviewDialog(
            message = mediaMsg,
            onDismiss = { previewMediaMessage = null },
        )
    }

    // Photo / GIF Preview + View-Once (1x) Toggle Dialog
    pendingPhotoUri?.let { uri ->
        val isGif = remember(uri) { ChatMediaHelper.isGifUri(context, uri) }
        PhotoSendOptionsDialog(
            photoUri = uri,
            isAnimatedGif = isGif,
            onDismiss = { pendingPhotoUri = null },
            onConfirmSend = { oneTime, caption ->
                onSendPhoto(uri, oneTime, caption)
                pendingPhotoUri = null
            },
        )
    }

    // Full-screen WhatsApp Community / Group Info or Direct Contact Info screen
    if (showRoomPermissionsDialog) {
        if (room.groupChat || room.community) {
            RoomInfoAndPermissionsDialog(
                room = room,
                currentUser = currentUser,
                friendships = friendships,
                onSaveSettings = onSaveRoomSettings,
                onSetMemberTag = onSetMemberTag,
                onToggleAdmin = onToggleAdmin,
                onRemoveMember = onRemoveMember,
                onInviteFriends = onInviteFriends,
                onLeaveRoom = onLeaveRoom,
                onDismiss = { showRoomPermissionsDialog = false },
            )
        } else {
            val peerUid = remember(room.memberUids, currentUserId) {
                room.memberUids.firstOrNull { it != currentUserId }.orEmpty()
            }
            DirectContactInfoDialog(
                peerName = roomTitle,
                peerTag = if (peerUid.isNotBlank()) room.resolvedMemberTag(peerUid) else "",
                peerPresence = peerListeningPresence,
                onPlayFriendSong = onPlayFriendSong,
                onDismiss = { showRoomPermissionsDialog = false },
            )
        }
    }
}

@Composable
private fun PhotoSendOptionsDialog(
    photoUri: Uri,
    isAnimatedGif: Boolean,
    onDismiss: () -> Unit,
    onConfirmSend: (oneTime: Boolean, caption: String) -> Unit,
) {
    var oneTimeEnabled by remember(isAnimatedGif) { mutableStateOf(!isAnimatedGif) }
    var caption by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WaHeaderDark,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text(if (isAnimatedGif) "Send Animated GIF" else "Send Photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = "Selected media preview",
                    contentScale = if (isAnimatedGif) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.25f)),
                )

                if (!isAnimatedGif) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        WaAccentGreen.copy(alpha = 0.16f),
                                        Color(0xFF0EA5E9).copy(alpha = 0.12f),
                                    ),
                                ),
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = WaAccentGreen,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "View Once (1x)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Blocks screenshots & never included in backups",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WaMutedText,
                                )
                            }
                        }
                        Switch(
                            checked = oneTimeEnabled,
                            onCheckedChange = { oneTimeEnabled = it },
                            colors = waSwitchColors(),
                            modifier = Modifier.testTag("chat_photo_onetime_switch"),
                        )
                    }
                }

                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(300) },
                    label = { Text("Add a caption…") },
                    singleLine = true,
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmSend(if (isAnimatedGif) false else oneTimeEnabled, caption) },
                colors = ButtonDefaults.buttonColors(containerColor = WaAccentGreen),
                modifier = Modifier.testTag("chat_send_photo_confirm"),
            ) {
                Text(
                    text = when {
                        isAnimatedGif -> "Send GIF"
                        oneTimeEnabled -> "Send View-Once"
                        else -> "Send Photo"
                    },
                    color = Color(0xFF0B141A),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = WaAccentGreen, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel", color = WaAccentGreen)
            }
        },
    )
}
