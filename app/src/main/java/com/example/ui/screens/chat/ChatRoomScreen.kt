package com.example.ui.screens.chat

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
import java.util.Locale

private val WaCanvasDark = Color(0xFF0B141A)
private val WaHeaderDark = Color(0xFF1F2C34)
private val WaOutgoingBubble = Color(0xFF005C4B)
private val WaIncomingBubble = Color(0xFF1F2C34)
private val WaAccentGreen = Color(0xFF00A884)
private val WaMentionColor = Color(0xFF53BDEB)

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
    BackHandler(onBack = onBack)
    SecureScreenEffect(enabled = true)

    val currentUserId = currentUser.userId
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var messageInput by remember { mutableStateOf("") }
    val explicitMentionedUids = remember { mutableStateListOf<String>() }
    var showMentionMenuForced by remember { mutableStateOf(false) }
    var showRoomPermissionsDialog by remember { mutableStateOf(false) }
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var micPermissionDeniedHint by remember { mutableStateOf(false) }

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

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingPhotoUri = uri
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            micPermissionDeniedHint = false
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
            .background(WaCanvasDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // 1. WhatsApp-Style Top Conversation Bar
        Surface(
            color = WaHeaderDark,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_room_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to chats",
                        tint = Color.White,
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = room.groupChat || room.community) {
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
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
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
                                room.officialCommunity -> "${room.memberUids.size} members • Tap for info & tags"
                                room.community -> "${room.memberUids.size} members • Community • Tap for permissions"
                                room.groupChat -> "${room.memberUids.size} members • Tap for permissions & tags"
                                isPeerListening && peerListeningPresence != null ->
                                    "♪ Listening: ${peerListeningPresence.trackTitle}" +
                                        if (peerListeningPresence.trackArtist.isNotBlank()) " — ${peerListeningPresence.trackArtist}" else ""
                                else -> "Not listening right now"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPeerListening) WaAccentGreen else Color(0xFF8696A0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (room.groupChat || room.community) {
                    IconButton(
                        onClick = { showRoomPermissionsDialog = true },
                        modifier = Modifier.testTag("chat_room_permissions_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Group or Community Permissions",
                            tint = WaAccentGreen,
                        )
                    }
                }

                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("chat_room_lock_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock chat vault",
                        tint = Color.White.copy(alpha = 0.85f),
                    )
                }
            }
        }

        // Live 1-on-1 Friend Now Listening Bar (tap Play to listen along)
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
                        shape = RoundedCornerShape(10.dp),
                        color = WaAccentGreen,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play friend's song",
                                tint = Color.Black,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Listen",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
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

        // 2. WhatsApp-Style Messages Stream (Long-press or tap Reply icon to quote reply!)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (!room.community) {
                item(key = "private_drive_storage_pill") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF182229),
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
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Saved to your device & personal Google Drive • View-Once photos are never saved",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFCD34D).copy(alpha = 0.92f),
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
                            shape = RoundedCornerShape(12.dp),
                            color = WaHeaderDark.copy(alpha = 0.9f),
                        ) {
                            Text(
                                text = room.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD1D7DB),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = WaAccentGreen,
                                modifier = Modifier.size(38.dp),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (room.officialCommunity) {
                                    "Welcome to JH Music Official Community"
                                } else {
                                    "Vault Secured Conversation"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (room.officialCommunity) {
                                    "Send your feedback, feature ideas, or bug reports directly to the developer!"
                                } else {
                                    "Tap any message's reply arrow to quote-reply, type @ to mention members, or send voice & View-Once photos."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF8696A0),
                            )
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUserId
                    val resolvedTag = msg.senderTag.ifBlank { room.resolvedMemberTag(msg.senderId) }
                    MessageBubbleRow(
                        message = msg,
                        senderTag = resolvedTag,
                        isMine = isMine,
                        showSenderHeader = (room.groupChat || room.community) && !isMine,
                        isVoicePlaying = playingVoiceMessageId == msg.id,
                        voiceProgress = if (playingVoiceMessageId == msg.id) playingVoiceProgress else 0f,
                        onReplyClick = { onSetReplyingTo(msg) },
                        onToggleVoicePlay = {
                            if (playingVoiceMessageId != msg.id) {
                                onPauseMusicForVoice()
                            }
                            onToggleVoicePlayback(msg)
                        },
                        onOpenOneTimePhoto = { onOpenOneTimePhoto(msg) },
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
                    text = "Sending encrypted media…",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8696A0),
                )
            }
        }

        // 3. WhatsApp-Style @Mention Autocomplete Picker (when typing @ or tapping @ button)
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
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaHeaderDark)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(WaAccentGreen),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Replying to ${quoted.senderName}",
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
                            tint = Color(0xFF8696A0),
                        )
                    }
                }
            }
        }

        // 5. Bottom Composer Bar (OR Admin-Only Announcement Lock Banner)
        Surface(
            color = WaHeaderDark,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (!canSend) {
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
                        tint = Color(0xFF8696A0),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Only admins can send messages in this ${if (room.community) "community" else "group"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF8696A0),
                    )
                }
            } else if (isRecordingVoice) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                            text = "Recording ${formatDurationSeconds(recordingElapsedMs)} / 0:45",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFEF4444),
                        )
                    }

                    Button(
                        onClick = onStopAndSendVoiceRecording,
                        colors = ButtonDefaults.buttonColors(containerColor = WaAccentGreen),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("chat_voice_send_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send voice message",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send", color = Color.White)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !isSendingMedia,
                        modifier = Modifier.testTag("chat_attach_photo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "Send photo or View-Once photo",
                            tint = WaAccentGreen,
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
                                tint = if (showMentionMenuForced) WaMentionColor else Color(0xFF8696A0),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = messageInput,
                        onValueChange = {
                            messageInput = it.take(2000)
                            if (showMentionMenuForced && !it.contains("@")) {
                                showMentionMenuForced = false
                            }
                        },
                        placeholder = {
                            Text(
                                text = if (room.groupChat || room.community) "Message or @mention…" else "Message…",
                                color = Color(0xFF8696A0),
                                maxLines = 1,
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF2A3942),
                            unfocusedContainerColor = Color(0xFF2A3942),
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input"),
                    )

                    Spacer(modifier = Modifier.width(6.dp))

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
                                tint = Color.White,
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
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }

    // Photo Preview + View-Once (1x) Toggle Dialog
    pendingPhotoUri?.let { uri ->
        PhotoSendOptionsDialog(
            photoUri = uri,
            onDismiss = { pendingPhotoUri = null },
            onConfirmSend = { oneTime, caption ->
                onSendPhoto(uri, oneTime, caption)
                pendingPhotoUri = null
            },
        )
    }

    // Group / Community Info, Permissions & Member Tags Dialog
    if (showRoomPermissionsDialog && (room.groupChat || room.community)) {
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
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleRow(
    message: ChatMessage,
    senderTag: String,
    isMine: Boolean,
    showSenderHeader: Boolean,
    isVoicePlaying: Boolean,
    voiceProgress: Float,
    onReplyClick: () -> Unit,
    onToggleVoicePlay: () -> Unit,
    onOpenOneTimePhoto: () -> Unit,
) {
    val bubbleShape = RoundedCornerShape(
        topStart = if (isMine) 14.dp else 4.dp,
        topEnd = if (isMine) 4.dp else 14.dp,
        bottomStart = 14.dp,
        bottomEnd = 14.dp,
    )
    val bubbleColor = if (isMine) WaOutgoingBubble else WaIncomingBubble
    val timeLabel = remember(message.createdAt) {
        message.createdAt?.toDate()?.let { formatChatTimestamp(it) } ?: "Sending…"
    }

    // Deterministic WhatsApp-style sender name color
    val senderNameColor = remember(message.senderId) {
        val palette = listOf(
            Color(0xFF34D399),
            Color(0xFF38BDF8),
            Color(0xFFFBBF24),
            Color(0xFFF472B6),
            Color(0xFFA78BFA),
            Color(0xFFFB923C),
        )
        palette[(message.senderId.hashCode() and 0x7FFFFFFF) % palette.size]
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (isMine) {
            IconButton(
                onClick = onReplyClick,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = "Reply to message",
                    tint = Color(0xFF8696A0),
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .widthIn(min = 90.dp, max = 295.dp)
                .clip(bubbleShape)
                .background(bubbleColor)
                .combinedClickable(
                    onClick = {},
                    onLongClick = onReplyClick,
                )
                .padding(horizontal = 11.dp, vertical = 7.dp),
        ) {
            // Sender Name + Member Tag Badge (in groups & communities)
            if (showSenderHeader) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 3.dp),
                ) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = senderNameColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (senderTag.isNotBlank()) {
                        MemberTagBadge(tag = senderTag)
                    }
                }
            }

            // WhatsApp-Style Quoted Reply Card inside the bubble
            if (message.hasReplyQuote) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.24f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(WaAccentGreen),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = message.replyToSenderName.ifBlank { "Message" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = WaAccentGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = message.replyToText.ifBlank { "Quoted message" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            when (message.parsedType) {
                ChatMessageType.TEXT -> {
                    MentionHighlightedText(
                        text = message.text,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                ChatMessageType.ONE_TIME_PHOTO -> {
                    OneTimePhotoBubbleContent(
                        message = message,
                        isMine = isMine,
                        onOpen = onOpenOneTimePhoto,
                    )
                }

                ChatMessageType.PHOTO -> {
                    StandardPhotoBubbleContent(message = message)
                }

                ChatMessageType.VOICE -> {
                    VoiceMessageBubbleContent(
                        message = message,
                        isPlaying = isVoicePlaying,
                        progress = voiceProgress,
                        onTogglePlay = onToggleVoicePlay,
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))
            Row(
                modifier = Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.65f),
                )
                if (isMine) {
                    Icon(
                        imageVector = Icons.Rounded.DoneAll,
                        contentDescription = "Delivered",
                        tint = WaMentionColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (!isMine) {
            IconButton(
                onClick = onReplyClick,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = "Reply to message",
                    tint = Color(0xFF8696A0),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MentionHighlightedText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val annotated = remember(text) {
        buildAnnotatedString {
            val regex = Regex("@[A-Za-z0-9_.-]+(?:\\s[A-Za-z0-9_.-]+)?")
            var cursor = 0
            regex.findAll(text).forEach { match ->
                if (match.range.first > cursor) {
                    append(text.substring(cursor, match.range.first))
                }
                withStyle(SpanStyle(color = WaMentionColor, fontWeight = FontWeight.Bold)) {
                    append(match.value)
                }
                cursor = match.range.last + 1
            }
            if (cursor < text.length) {
                append(text.substring(cursor))
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White,
        modifier = modifier,
    )
}

@Composable
private fun OneTimePhotoBubbleContent(
    message: ChatMessage,
    isMine: Boolean,
    onOpen: () -> Unit,
) {
    val opened = message.consumed || message.mediaBase64.isBlank()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (opened) Color.Black.copy(alpha = 0.25f) else WaAccentGreen.copy(alpha = 0.24f),
            )
            .clickable(enabled = !opened, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("one_time_photo_bubble_${message.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (opened) Icons.Rounded.CheckCircleOutline else Icons.Rounded.LooksOne,
            contentDescription = "View-Once Photo",
            tint = if (opened) Color.White.copy(alpha = 0.5f) else Color(0xFF34D399),
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = when {
                    opened -> "Opened"
                    isMine -> "View-Once Photo Sent"
                    else -> "View-Once Photo"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (opened) Color.White.copy(alpha = 0.6f) else Color.White,
            )
            Text(
                text = when {
                    opened -> "Deleted after viewing"
                    isMine -> "Recipient can view once • No screenshots"
                    else -> "Tap to view once • Screenshots blocked"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun StandardPhotoBubbleContent(message: ChatMessage) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.mediaBase64) {
        value = ChatMediaHelper.decodeBase64Bitmap(message.mediaBase64)
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = message.text.ifBlank { "Shared photo" },
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = WaAccentGreen)
        }
    }

    if (message.text.isNotBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        MentionHighlightedText(text = message.text)
    }
}

@Composable
private fun VoiceMessageBubbleContent(
    message: ChatMessage,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .widthIn(min = 190.dp, max = 250.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onTogglePlay,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(WaAccentGreen)
                .testTag("voice_play_button_${message.id}"),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause voice message" else "Play voice message",
                tint = Color.White,
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color(0xFF34D399),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Voice Note",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = formatDurationSeconds(message.mediaDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (isPlaying) progress else 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = Color(0xFF34D399),
                trackColor = Color.White.copy(alpha = 0.22f),
            )
        }
    }
}

@Composable
private fun PhotoSendOptionsDialog(
    photoUri: Uri,
    onDismiss: () -> Unit,
    onConfirmSend: (oneTime: Boolean, caption: String) -> Unit,
) {
    var oneTimeEnabled by remember { mutableStateOf(true) }
    var caption by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = "Selected photo preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )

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
                                text = "Blocks screenshots & auto-deletes after opening",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = oneTimeEnabled,
                        onCheckedChange = { oneTimeEnabled = it },
                        modifier = Modifier.testTag("chat_photo_onetime_switch"),
                    )
                }

                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(300) },
                    label = { Text("Optional caption") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmSend(oneTimeEnabled, caption) },
                colors = ButtonDefaults.buttonColors(containerColor = WaAccentGreen),
                modifier = Modifier.testTag("chat_send_photo_confirm"),
            ) {
                Text(if (oneTimeEnabled) "Send View-Once" else "Send Photo", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel")
            }
        },
    )
}

private fun formatDurationSeconds(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
