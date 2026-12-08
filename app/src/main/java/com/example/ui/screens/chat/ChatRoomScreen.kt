package com.example.ui.screens.chat

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import java.util.Locale

@Composable
fun ChatRoomScreen(
    room: ChatRoom,
    currentUserId: String,
    messages: List<ChatMessage>,
    isSendingMedia: Boolean,
    isRecordingVoice: Boolean,
    recordingElapsedMs: Int,
    playingVoiceMessageId: String?,
    playingVoiceProgress: Float,
    onBack: () -> Unit,
    onLockNow: () -> Unit,
    onPauseMusicForVoice: () -> Unit,
    onSendText: (String) -> Unit,
    onSendPhoto: (uri: Uri, oneTime: Boolean, caption: String) -> Unit,
    onStartVoiceRecording: () -> Unit,
    onStopAndSendVoiceRecording: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenOneTimePhoto: (ChatMessage) -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val listState = rememberLazyListState()
    var messageInput by remember { mutableStateOf("") }
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var micPermissionDeniedHint by remember { mutableStateOf(false) }

    // Play-Policy-compliant zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingPhotoUri = uri
        }
    }

    // Runtime RECORD_AUDIO permission request for Voice Messages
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
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Conversation Top Bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_room_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to chats",
                    )
                }

                UserAvatarCircle(
                    name = roomTitle,
                    photoUrl = null,
                    isGroup = room.groupChat,
                    sizeDp = 40,
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = roomTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (room.groupChat) {
                            "${room.memberUids.size} members • Group Chat"
                        } else {
                            "Friends-only private chat"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF10B981),
                    )
                }

                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("chat_room_lock_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock chat vault",
                        tint = Color(0xFF10B981),
                    )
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

        // Messages Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item(key = "chat_room_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(36.dp),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Vault Secured Conversation",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Send messages, voice notes, or screenshot-blocked View-Once photos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUserId
                    MessageBubbleRow(
                        message = msg,
                        isMine = isMine,
                        showSenderName = room.groupChat && !isMine,
                        isVoicePlaying = playingVoiceMessageId == msg.id,
                        voiceProgress = if (playingVoiceMessageId == msg.id) playingVoiceProgress else 0f,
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
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sending encrypted media…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Bottom Composer Bar (Normal Text/Photo/Mic OR Active Voice Recorder)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isRecordingVoice) {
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
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
                        .padding(horizontal = 8.dp, vertical = 8.dp),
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
                            tint = Color(0xFF10B981),
                        )
                    }

                    OutlinedTextField(
                        value = messageInput,
                        onValueChange = { messageInput = it.take(2000) },
                        placeholder = { Text("Message…", maxLines = 1) },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input"),
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    if (messageInput.trim().isNotEmpty()) {
                        IconButton(
                            onClick = {
                                val toSend = messageInput
                                messageInput = ""
                                onSendText(toSend)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981))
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
                                .background(Color(0xFF10B981))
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
}

@Composable
private fun MessageBubbleRow(
    message: ChatMessage,
    isMine: Boolean,
    showSenderName: Boolean,
    isVoicePlaying: Boolean,
    voiceProgress: Float,
    onToggleVoicePlay: () -> Unit,
    onOpenOneTimePhoto: () -> Unit,
) {
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isMine) 18.dp else 4.dp,
        bottomEnd = if (isMine) 4.dp else 18.dp,
    )
    val bubbleColor = if (isMine) Color(0xFF065F46) else MaterialTheme.colorScheme.surfaceContainerHigh
    val timeLabel = remember(message.createdAt) {
        message.createdAt?.toDate()?.let { formatChatTimestamp(it) } ?: "Sending…"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(bubbleShape)
                .background(bubbleColor)
                .border(
                    width = 0.75.dp,
                    color = Color.White.copy(alpha = if (isMine) 0.16f else 0.08f),
                    shape = bubbleShape,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (showSenderName) {
                Text(
                    text = message.senderName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF34D399),
                )
                Spacer(modifier = Modifier.height(2.dp))
            }

            when (message.parsedType) {
                ChatMessageType.TEXT -> {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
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

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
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
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (opened) {
                    Color.Black.copy(alpha = 0.25f)
                } else {
                    Color(0xFF10B981).copy(alpha = 0.24f)
                },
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
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }

    if (message.text.isNotBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
        )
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
                .background(Color(0xFF10B981))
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
                                    Color(0xFF10B981).copy(alpha = 0.16f),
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
                            tint = Color(0xFF10B981),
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
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
