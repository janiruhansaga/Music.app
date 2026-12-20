package com.example.chat

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val DEVELOPER_EMAIL = "janiruhansaga2025@gmail.com"
const val OFFICIAL_COMMUNITY_ID = "jh_music_official_community"
const val OFFICIAL_COMMUNITY_NAME = "JH Music Official Community"
const val OFFICIAL_COMMUNITY_DESC =
    "Official JH Music hub — send feedback, feature ideas, and bug reports directly to the developer!"

enum class ChatMessageType(val wireValue: String) {
    TEXT("text"),
    PHOTO("photo"),
    ONE_TIME_PHOTO("one_time_photo"),
    VOICE("voice"),
    GIF("gif");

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
    val nickname: String = "",
    val memberTag: String = "",
    val emailLower: String = "",
    val photoUrl: String? = null,
    val discoverable: Boolean = true,
    val hideEmail: Boolean = false,
    val allowGroupInvites: String = "everyone",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val effectiveName: String
        get() = nickname.trim().ifBlank { displayName.trim().ifBlank { "JH User" } }

    val isDeveloper: Boolean
        get() = emailLower.equals(DEVELOPER_EMAIL, ignoreCase = true)

    val effectiveTag: String
        get() = memberTag.trim().ifBlank { if (isDeveloper) "Developer" else "" }
}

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
    val community: Boolean = false,
    val officialCommunity: Boolean = false,
    val publicJoin: Boolean = false,
    val name: String = "",
    val description: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberTags: Map<String, String> = emptyMap(),
    val adminUids: List<String> = emptyList(),
    val onlyAdminsCanMessage: Boolean = false,
    val onlyAdminsCanEditInfo: Boolean = true,
    val membersCanInvite: Boolean = true,
    val lastMessageText: String = "",
    val lastMessageType: String = "system",
    val lastSenderId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun displayTitle(myUid: String): String {
        if (community || groupChat) {
            return name.ifBlank { if (community) "Community" else "Group Chat" }
        }
        val peerUid = memberUids.firstOrNull { it != myUid }
        return peerUid?.let { memberNames[it] }?.takeIf { it.isNotBlank() }
            ?: name.ifBlank { "Direct Chat" }
    }

    fun peerUid(myUid: String): String? =
        if (groupChat || community) null else memberUids.firstOrNull { it != myUid }

    fun isAdmin(uid: String, email: String? = null): Boolean {
        if (uid.isBlank()) return false
        if (createdBy == uid) return true
        if (adminUids.contains(uid)) return true
        if (officialCommunity && email.equals(DEVELOPER_EMAIL, ignoreCase = true)) return true
        return false
    }

    fun canSendMessages(uid: String, email: String? = null): Boolean {
        if (!memberUids.contains(uid)) return false
        return !onlyAdminsCanMessage || isAdmin(uid, email)
    }

    fun canEditRoomInfo(uid: String, email: String? = null): Boolean {
        if (!memberUids.contains(uid)) return false
        return !onlyAdminsCanEditInfo || isAdmin(uid, email)
    }

    fun canInviteMembers(uid: String, email: String? = null): Boolean {
        if (!memberUids.contains(uid)) return false
        return membersCanInvite || isAdmin(uid, email)
    }

    fun resolvedMemberTag(uid: String): String {
        val custom = memberTags[uid]?.trim().orEmpty()
        if (custom.isNotBlank()) return custom
        if (adminUids.contains(uid) || createdBy == uid) return "Admin"
        return ""
    }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderTag: String = "",
    val memberUids: List<String> = emptyList(),
    val publicCommunity: Boolean = false,
    val type: String = "text",
    val text: String = "",
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToText: String = "",
    val mentionedUids: List<String> = emptyList(),
    val mediaBase64: String = "",
    val mediaUrl: String = "",
    val mediaDurationMs: Int = 0,
    val oneTime: Boolean = false,
    val consumed: Boolean = false,
    val viewedBy: List<String> = emptyList(),
    val archivedBy: List<String> = emptyList(),
    val reactions: Map<String, String> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedType: ChatMessageType
        get() = ChatMessageType.fromWire(type)

    val hasReplyQuote: Boolean
        get() = replyToMessageId.isNotBlank() || replyToText.isNotBlank()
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
