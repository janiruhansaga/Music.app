package com.example.ui.screens.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.chat.ChatMediaHelper
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.example.security.SafeUrlValidator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal val WaCanvasDark = Color(0xFF0B141A)
internal val WaHeaderDark = Color(0xFF1F2C34)
internal val WaComposerPillDark = Color(0xFF202C33)
internal val WaOutgoingBubble = Color(0xFF005C4B)
internal val WaIncomingBubble = Color(0xFF202C33)
internal val WaAccentGreen = Color(0xFF00A884)
internal val WaMentionColor = Color(0xFF53BDEB)
internal val WaMutedText = Color(0xFF8696A0)
internal val WaDatePillBg = Color(0xFF182229)

/**
 * Draws a subtle WhatsApp-inspired dark doodle pattern behind the message stream.
 */
fun Modifier.whatsappChatWallpaper(): Modifier = this
    .background(WaCanvasDark)
    .drawBehind {
        val patternColor = Color.White.copy(alpha = 0.032f)
        val stroke = Stroke(width = 1.4.dp.toPx())
        val step = 76.dp.toPx()
        var row = 0
        var y = step * 0.4f
        while (y < size.height + step) {
            var col = 0
            var x = if (row % 2 == 0) step * 0.35f else step * 0.85f
            while (x < size.width + step) {
                when ((row + col) % 4) {
                    0 -> {
                        // Subtle chat bubble motif
                        drawCircle(color = patternColor, radius = 9.dp.toPx(), center = Offset(x, y), style = stroke)
                    }
                    1 -> {
                        // Subtle music note stem + head
                        drawCircle(color = patternColor, radius = 4.5.dp.toPx(), center = Offset(x - 3.dp.toPx(), y + 5.dp.toPx()), style = stroke)
                        drawLine(
                            color = patternColor,
                            start = Offset(x + 1.5.dp.toPx(), y + 5.dp.toPx()),
                            end = Offset(x + 1.5.dp.toPx(), y - 9.dp.toPx()),
                            strokeWidth = 1.4.dp.toPx(),
                        )
                        drawLine(
                            color = patternColor,
                            start = Offset(x + 1.5.dp.toPx(), y - 9.dp.toPx()),
                            end = Offset(x + 8.dp.toPx(), y - 6.dp.toPx()),
                            strokeWidth = 1.4.dp.toPx(),
                        )
                    }
                    2 -> {
                        // Subtle sparkle cross
                        val r = 6.dp.toPx()
                        drawLine(patternColor, Offset(x - r, y), Offset(x + r, y), strokeWidth = 1.2.dp.toPx())
                        drawLine(patternColor, Offset(x, y - r), Offset(x, y + r), strokeWidth = 1.2.dp.toPx())
                    }
                    else -> {
                        // Subtle vinyl ring
                        drawCircle(color = patternColor, radius = 7.dp.toPx(), center = Offset(x, y), style = stroke)
                        drawCircle(color = patternColor, radius = 2.dp.toPx(), center = Offset(x, y))
                    }
                }
                x += step
                col++
            }
            y += step * 0.85f
            row++
        }
    }

@Composable
internal fun WhatsAppDateSeparatorPill(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = WaDatePillBg,
            tonalElevation = 1.dp,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFD1D7DB),
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

internal fun formatWhatsAppDaySeparator(date: Date): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { time = date }
    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Today"
        sameYear && dayDiff == 1 -> "Yesterday"
        sameYear -> SimpleDateFormat("MMMM d", Locale.getDefault()).format(date)
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(date)
    }
}

internal fun messageDayKey(msg: ChatMessage): String {
    val d = msg.createdAt?.toDate() ?: return "today"
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WhatsAppMessageBubbleRow(
    message: ChatMessage,
    currentUserId: String,
    senderTag: String,
    isMine: Boolean,
    isFirstInGroup: Boolean,
    showSenderHeader: Boolean,
    isVoicePlaying: Boolean,
    voiceProgress: Float,
    onLongPressActions: () -> Unit,
    onReplyClick: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onToggleVoicePlay: () -> Unit,
    onOpenOneTimePhoto: () -> Unit,
    onOpenMediaPreview: (ChatMessage) -> Unit,
) {
    val bubbleShape = RoundedCornerShape(
        topStart = if (!isMine && isFirstInGroup) 3.dp else 14.dp,
        topEnd = if (isMine && isFirstInGroup) 3.dp else 14.dp,
        bottomStart = 14.dp,
        bottomEnd = 14.dp,
    )
    val bubbleColor = if (isMine) WaOutgoingBubble else WaIncomingBubble
    val timeLabel = remember(message.createdAt) {
        message.createdAt?.toDate()?.let { formatChatTimestamp(it) } ?: "Sending…"
    }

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

    val isMediaEdgeToEdge = (message.parsedType == ChatMessageType.PHOTO || message.parsedType == ChatMessageType.GIF) &&
        (message.mediaBase64.isNotBlank() || message.mediaUrl.isNotBlank())

    // Group reactions into emoji -> count sorted by frequency
    val groupedReactions = remember(message.reactions) {
        message.reactions.values
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
    }
    val myReaction = message.reactions[currentUserId]

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = if (isFirstInGroup) 6.dp else 1.dp,
                bottom = if (groupedReactions.isNotEmpty()) 10.dp else 1.dp,
            ),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .widthIn(min = 92.dp, max = 304.dp)
                    .clip(bubbleShape)
                    .background(bubbleColor)
                    .combinedClickable(
                        onClick = {
                            if (isMediaEdgeToEdge) {
                                onOpenMediaPreview(message)
                            }
                        },
                        onLongClick = onLongPressActions,
                    )
                    .padding(
                        horizontal = if (isMediaEdgeToEdge) 4.dp else 10.dp,
                        vertical = if (isMediaEdgeToEdge) 4.dp else 6.dp,
                    )
                    .testTag("chat_message_bubble_${message.id}"),
            ) {
                if (showSenderHeader) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(
                            start = if (isMediaEdgeToEdge) 6.dp else 0.dp,
                            end = if (isMediaEdgeToEdge) 6.dp else 0.dp,
                            top = if (isMediaEdgeToEdge) 2.dp else 0.dp,
                            bottom = 3.dp,
                        ),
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

                if (message.hasReplyQuote) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (isMediaEdgeToEdge) 2.dp else 0.dp,
                                end = if (isMediaEdgeToEdge) 2.dp else 0.dp,
                                bottom = 5.dp,
                            )
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.24f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.5.dp)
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
                        val bigEmoji = remember(message.text) { isEmojiOnlyShortMessage(message.text) }
                        if (bigEmoji) {
                            Text(
                                text = message.text.trim(),
                                fontSize = 36.sp,
                                lineHeight = 42.sp,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        } else {
                            MentionHighlightedText(
                                text = message.text,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                    }

                    ChatMessageType.ONE_TIME_PHOTO -> {
                        OneTimePhotoBubbleContent(
                            message = message,
                            isMine = isMine,
                            onOpen = onOpenOneTimePhoto,
                        )
                    }

                    ChatMessageType.PHOTO -> {
                        StandardPhotoBubbleContent(
                            message = message,
                            isMine = isMine,
                            timeLabel = timeLabel,
                        )
                    }

                    ChatMessageType.GIF -> {
                        GifMessageBubbleContent(
                            message = message,
                            isMine = isMine,
                            timeLabel = timeLabel,
                        )
                    }

                    ChatMessageType.VOICE -> {
                        VoiceMessageBubbleContent(
                            message = message,
                            isMine = isMine,
                            isPlaying = isVoicePlaying,
                            progress = voiceProgress,
                            onTogglePlay = onToggleVoicePlay,
                        )
                    }
                }

                val showInlineFooter = !(isMediaEdgeToEdge && message.text.isBlank())
                if (showInlineFooter) {
                    Spacer(modifier = Modifier.height(2.dp))
                    BubbleTimestampAndTicks(
                        timeLabel = timeLabel,
                        isMine = isMine,
                        delivered = message.createdAt != null,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(
                                end = if (isMediaEdgeToEdge) 6.dp else 0.dp,
                                bottom = if (isMediaEdgeToEdge) 2.dp else 0.dp,
                            ),
                    )
                }
            }

            // WhatsApp-style floating emoji reaction pills tucked at the bottom corner
            if (groupedReactions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .align(if (isMine) Alignment.BottomEnd else Alignment.BottomStart)
                        .offset(x = if (isMine) (-8).dp else 8.dp, y = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(WaDatePillBg)
                        .border(1.dp, WaCanvasDark, RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    groupedReactions.take(4).forEach { (emoji, count) ->
                        val isMineReact = myReaction == emoji
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isMineReact) WaAccentGreen.copy(alpha = 0.28f) else Color.Transparent)
                                .clickable { onToggleReaction(emoji) }
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(text = emoji, fontSize = 13.sp)
                            if (count > 1) {
                                Text(
                                    text = count.toString(),
                                    fontSize = 10.sp,
                                    color = Color(0xFFD1D7DB),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BubbleTimestampAndTicks(
    timeLabel: String,
    isMine: Boolean,
    delivered: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.68f),
        )
        if (isMine) {
            Icon(
                imageVector = if (delivered) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                contentDescription = if (delivered) "Delivered" else "Sending",
                tint = if (delivered) WaMentionColor else Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
internal fun MessageActionAndReactionDialog(
    message: ChatMessage,
    currentUserReaction: String?,
    onSelectReaction: (String) -> Unit,
    onReply: () -> Unit,
    onCopyText: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // WhatsApp floating quick-reaction bar
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = WaHeaderDark,
                tonalElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QUICK_REACTION_EMOJIS.forEach { emoji ->
                        val selected = currentUserReaction == emoji
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (selected) WaAccentGreen.copy(alpha = 0.28f) else Color.Transparent)
                                .clickable {
                                    onSelectReaction(emoji)
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 23.sp)
                        }
                    }
                }
            }

            // Reply & Copy action card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = WaHeaderDark,
                tonalElevation = 6.dp,
                modifier = Modifier.widthIn(min = 210.dp, max = 270.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onReply()
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Reply,
                            contentDescription = null,
                            tint = WaAccentGreen,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Reply",
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                        )
                    }
                    if (onCopyText != null && message.text.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onCopyText()
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = WaMutedText,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Copy text",
                                color = Color.White,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FullscreenMediaPreviewDialog(
    message: ChatMessage,
    onDismiss: () -> Unit,
) {
    val decodedBytes by produceState<ByteArray?>(initialValue = null, key1 = message.mediaBase64) {
        value = if (message.mediaBase64.isNotBlank()) ChatMediaHelper.decodeBase64Bytes(message.mediaBase64) else null
    }
    val safeMediaUrl = remember(message.mediaUrl) {
        message.mediaUrl.takeIf { it.isNotBlank() && SafeUrlValidator.isAllowedChatGifUrl(it) }
    }
    val model: Any? = when {
        safeMediaUrl != null -> safeMediaUrl
        decodedBytes != null -> decodedBytes
        else -> null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            if (model != null) {
                AsyncImage(
                    model = model,
                    contentDescription = message.text.ifBlank { "Shared media" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close preview",
                    tint = Color.White,
                )
            }
            if (message.text.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(20.dp),
                ) {
                    Text(
                        text = message.text,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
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
        color = Color(0xFFE9EDEF),
        lineHeight = 20.sp,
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
                    isMine -> "View-Once Photo"
                    else -> "Photo"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (opened) Color.White.copy(alpha = 0.6f) else Color.White,
            )
            Text(
                text = when {
                    opened -> "Deleted after viewing"
                    isMine -> "View once • Never backed up"
                    else -> "Tap to view once • No screenshots"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun StandardPhotoBubbleContent(
    message: ChatMessage,
    isMine: Boolean,
    timeLabel: String,
) {
    if (message.mediaBase64.isBlank()) {
        ExcludedMediaPlaceholder(
            icon = Icons.Rounded.PhotoLibrary,
            title = "Photo",
            subtitle = "Not included in backup",
        )
        if (message.text.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            MentionHighlightedText(text = message.text)
        }
        return
    }

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.mediaBase64) {
        value = ChatMediaHelper.decodeBase64Bitmap(message.mediaBase64)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color.Black.copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = message.text.ifBlank { "Shared photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = WaAccentGreen)
        }

        if (message.text.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                BubbleTimestampAndTicks(
                    timeLabel = timeLabel,
                    isMine = isMine,
                    delivered = message.createdAt != null,
                )
            }
        }
    }

    if (message.text.isNotBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        MentionHighlightedText(
            text = message.text,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun GifMessageBubbleContent(
    message: ChatMessage,
    isMine: Boolean,
    timeLabel: String,
) {
    val safeMediaUrl = remember(message.mediaUrl) {
        message.mediaUrl.takeIf { it.isNotBlank() && SafeUrlValidator.isAllowedChatGifUrl(it) }
    }
    if (safeMediaUrl == null && message.mediaBase64.isBlank()) {
        ExcludedMediaPlaceholder(
            icon = Icons.Rounded.GifBox,
            title = "GIF",
            subtitle = if (message.mediaUrl.isNotBlank()) "Blocked untrusted GIF host" else "Not included in backup",
        )
        return
    }

    val gifBytes by produceState<ByteArray?>(initialValue = null, key1 = message.mediaBase64, key2 = safeMediaUrl) {
        value = if (safeMediaUrl == null && message.mediaBase64.isNotBlank()) {
            ChatMediaHelper.decodeBase64Bytes(message.mediaBase64)
        } else {
            null
        }
    }
    val model: Any? = safeMediaUrl ?: gifBytes

    Box(
        modifier = Modifier
            .widthIn(min = 180.dp, max = 250.dp)
            .height(185.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color.Black.copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = message.text.ifBlank { "Animated GIF" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = WaAccentGreen)
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                text = "GIF",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        if (message.text.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                BubbleTimestampAndTicks(
                    timeLabel = timeLabel,
                    isMine = isMine,
                    delivered = message.createdAt != null,
                )
            }
        }
    }

    if (message.text.isNotBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        MentionHighlightedText(
            text = message.text,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun VoiceMessageBubbleContent(
    message: ChatMessage,
    isMine: Boolean,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
) {
    if (message.mediaBase64.isBlank()) {
        ExcludedMediaPlaceholder(
            icon = Icons.Rounded.Mic,
            title = "Voice Note (${formatDurationSeconds(message.mediaDurationMs)})",
            subtitle = "Not included in backup",
        )
        return
    }

    // Deterministic WhatsApp-like waveform bars derived from message ID
    val waveformHeights = remember(message.id) {
        val seed = message.id.hashCode()
        List(22) { idx ->
            val v = ((seed * (idx + 7) * 31) ushr (idx % 5)) and 0xFF
            0.26f + (v / 255f) * 0.74f
        }
    }

    Row(
        modifier = Modifier
            .widthIn(min = 210.dp, max = 264.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onTogglePlay,
            modifier = Modifier
                .size(48.dp)
                .testTag("voice_play_button_${message.id}"),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isMine) Color(0xFF00A884) else WaAccentGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause voice message" else "Play voice message",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Column(modifier = Modifier.weight(1f)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
            ) {
                val barCount = waveformHeights.size
                val gap = 3.dp.toPx()
                val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
                val activeCount = if (isPlaying) (progress * barCount).toInt() else 0
                waveformHeights.forEachIndexed { idx, frac ->
                    val barH = (size.height * frac).coerceAtLeast(4.dp.toPx())
                    val x = idx * (barWidth + gap)
                    val topY = (size.height - barH) / 2f
                    val color = if (idx <= activeCount && isPlaying) {
                        WaMentionColor
                    } else {
                        Color.White.copy(alpha = 0.48f)
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, topY),
                        size = androidx.compose.ui.geometry.Size(barWidth, barH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color(0xFF34D399),
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = formatDurationSeconds(message.mediaDurationMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExcludedMediaPlaceholder(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.24f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = WaMutedText,
            modifier = Modifier.size(20.dp),
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.85f),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = WaMutedText,
            )
        }
    }
}

internal fun formatDurationSeconds(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
