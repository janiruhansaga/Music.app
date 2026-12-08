package com.example.chat

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ChatMessageType(val wireValue: String) {
    TEXT("text"),
    PHOTO("photo"),
    ONE_TIME_PHOTO("one_time_photo"),
    VOICE("voice");

    companion object {
        fun fromWire(raw: String?): ChatMessageType =
            entries.firstOrNull { it.wireValue == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class ChatUser(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val emailLower: String = "",
    val photoUrl: String? = null,
    val discoverable: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class FriendRequest(
    @DocumentId val id: String = "",
    val fromUid: String = "",
    val toUid: String = "",
    val fromName: String = "",
    val fromEmail: String = "",
    val fromPhotoUrl: String? = null,
    val toName: String = "",
    val toEmail: String = "",
    val toPhotoUrl: String? = null,
    val participantUids: List<String> = emptyList(),
    val status: String = "pending",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class Friendship(
    @DocumentId val id: String = "",
    val userAId: String = "",
    val userAName: String = "",
    val userAEmail: String = "",
    val userAPhotoUrl: String? = null,
    val userBId: String = "",
    val userBName: String = "",
    val userBEmail: String = "",
    val userBPhotoUrl: String? = null,
    val memberUids: List<String> = emptyList(),
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun friendUid(myUid: String): String = if (userAId == myUid) userBId else userAId
    fun friendName(myUid: String): String = if (userAId == myUid) userBName else userAName
    fun friendEmail(myUid: String): String = if (userAId == myUid) userBEmail else userAEmail
    fun friendPhotoUrl(myUid: String): String? = if (userAId == myUid) userBPhotoUrl else userAPhotoUrl
}

@Keep
@IgnoreExtraProperties
data class ChatRoom(
    @DocumentId val id: String = "",
    val groupChat: Boolean = false,
    val name: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val lastMessageText: String = "",
    val lastMessageType: String = "system",
    val lastSenderId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun displayTitle(myUid: String): String {
        if (groupChat) return name.ifBlank { "Group Chat" }
        val peerUid = memberUids.firstOrNull { it != myUid }
        return peerUid?.let { memberNames[it] }?.takeIf { it.isNotBlank() }
            ?: name.ifBlank { "Direct Chat" }
    }

    fun peerUid(myUid: String): String? =
        if (groupChat) null else memberUids.firstOrNull { it != myUid }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val memberUids: List<String> = emptyList(),
    val type: String = "text",
    val text: String = "",
    val mediaBase64: String = "",
    val mediaDurationMs: Int = 0,
    val oneTime: Boolean = false,
    val consumed: Boolean = false,
    val viewedBy: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedType: ChatMessageType
        get() = ChatMessageType.fromWire(type)
}

fun sortedPair(uid1: String, uid2: String): Pair<String, String> =
    if (uid1 < uid2) uid1 to uid2 else uid2 to uid1

fun buildFriendshipId(uid1: String, uid2: String): String {
    val (a, b) = sortedPair(uid1, uid2)
    return "${a}_${b}"
}

fun buildDirectRoomId(uid1: String, uid2: String): String {
    val (a, b) = sortedPair(uid1, uid2)
    return "dm_${a}_${b}"
}
