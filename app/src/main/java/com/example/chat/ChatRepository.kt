package com.example.chat

import android.content.Context
import com.example.R
import com.example.data.cloud.OperationType
import com.example.data.cloud.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Firestore repository for JH Music Secure Chat:
 * - Discoverable directory (/chat_users)
 * - Friend requests (/friend_requests)
 * - Accepted friendships (/friendships)
 * - 1-on-1 & Group chat rooms (/chat_rooms)
 * - Real-time messages including View-Once auto-wiping photos & voice notes (/chat_rooms/{roomId}/messages)
 *
 * All queries strictly match firestore.rules filters and sort in-memory so zero composite indexes are needed.
 */
class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google to use Secure Chat.")
        }
        return uid
    }

    suspend fun syncCurrentChatUser(user: FirebaseUser): Result<ChatUser> {
        val uid = user.uid
        val docRef = db.collection("chat_users").document(uid)
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Active Google session changed." }

            val safeName = (user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "JH Music User").take(100)
            val safeEmail = (user.email?.trim()?.lowercase()?.takeIf { it.length >= 3 }
                ?: "${uid.take(8)}@jhmusic.app").take(254)
            val safePhoto = user.photoUrl?.toString()?.trim()?.takeIf { it.isNotBlank() }?.take(500)

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updateMap = buildMap<String, Any> {
                    put("displayName", safeName)
                    put("emailLower", safeEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("discoverable", true)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updateMap).await()
            } else {
                val createMap = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    put("emailLower", safeEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("discoverable", true)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createMap).await()
            }

            Result.success(
                ChatUser(
                    id = uid,
                    userId = uid,
                    displayName = safeName,
                    emailLower = safeEmail,
                    photoUrl = safePhoto,
                    discoverable = true,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    fun observeDirectoryUsers(currentUserId: String): Flow<List<ChatUser>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chat_users"
        emitAll(
            db.collection(path)
                .whereEqualTo("discoverable", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatUser::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                        .filter { it.userId.isNotBlank() && it.userId != currentUserId }
                        .sortedBy { it.displayName.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeFriendRequests(currentUserId: String): Flow<List<FriendRequest>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "friend_requests"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FriendRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeFriendships(currentUserId: String): Flow<List<Friendship>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "friendships"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Friendship::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedBy { it.friendName(currentUserId).lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeChatRooms(currentUserId: String): Flow<List<ChatRoom>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chat_rooms"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatRoom::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeMessages(roomId: String, currentUserId: String): Flow<List<ChatMessage>> = flow {
        if (roomId.isBlank() || currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chat_rooms/$roomId/messages"
        emitAll(
            db.collection("chat_rooms")
                .document(roomId)
                .collection("messages")
                .whereArrayContains("memberUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun sendFriendRequest(currentUser: ChatUser, targetUser: ChatUser): Result<Unit> {
        val requestId = "${currentUser.userId}_${targetUser.userId}"
        val docRef = db.collection("friend_requests").document(requestId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }
            check(uid != targetUser.userId) { "Cannot send a friend request to yourself." }

            // If a previously declined request doc exists, remove it first so a fresh pending request can be sent
            val existing = runCatching { docRef.get().await() }.getOrNull()
            if (existing != null && existing.exists()) {
                val status = existing.getString("status")
                if (status == "pending") return Result.success(Unit)
                if (status == "declined") docRef.delete().await()
            }

            val payload = buildMap<String, Any> {
                put("fromUid", currentUser.userId)
                put("toUid", targetUser.userId)
                put("fromName", currentUser.displayName.take(100))
                put("fromEmail", currentUser.emailLower.take(254))
                currentUser.photoUrl?.takeIf { it.isNotBlank() }?.let { put("fromPhotoUrl", it.take(500)) }
                put("toName", targetUser.displayName.take(100))
                put("toEmail", targetUser.emailLower.take(254))
                targetUser.photoUrl?.takeIf { it.isNotBlank() }?.let { put("toPhotoUrl", it.take(500)) }
                put("participantUids", listOf(currentUser.userId, targetUser.userId))
                put("status", "pending")
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Atomically accepts an incoming friend request AND creates the mutual friendship document
     * in a single Firestore WriteBatch (enforced server-side via existsAfter/getAfter rules).
     */
    suspend fun acceptFriendRequest(request: FriendRequest): Result<Unit> {
        val reqId = request.id.ifBlank { "${request.fromUid}_${request.toUid}" }
        val pairId = buildFriendshipId(request.fromUid, request.toUid)
        val reqRef = db.collection("friend_requests").document(reqId)
        val friendshipRef = db.collection("friendships").document(pairId)
        return try {
            val uid = requireUserId()
            check(uid == request.toUid) { "Only the recipient can accept a friend request." }

            val (userAId, userBId) = sortedPair(request.fromUid, request.toUid)
            val fromIsA = request.fromUid == userAId

            val friendshipPayload = buildMap<String, Any> {
                put("userAId", userAId)
                put("userAName", (if (fromIsA) request.fromName else request.toName).take(100))
                put("userAEmail", (if (fromIsA) request.fromEmail else request.toEmail).take(254))
                val photoA = if (fromIsA) request.fromPhotoUrl else request.toPhotoUrl
                photoA?.takeIf { it.isNotBlank() }?.let { put("userAPhotoUrl", it.take(500)) }

                put("userBId", userBId)
                put("userBName", (if (fromIsA) request.toName else request.fromName).take(100))
                put("userBEmail", (if (fromIsA) request.toEmail else request.fromEmail).take(254))
                val photoB = if (fromIsA) request.toPhotoUrl else request.fromPhotoUrl
                photoB?.takeIf { it.isNotBlank() }?.let { put("userBPhotoUrl", it.take(500)) }

                put("memberUids", listOf(userAId, userBId))
                put("createdBy", uid)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            val batch = db.batch()
            batch.update(
                reqRef,
                mapOf(
                    "status" to "accepted",
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.set(friendshipRef, friendshipPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, friendshipRef.path)
            Result.failure(e)
        }
    }

    suspend fun declineFriendRequest(requestId: String): Result<Unit> {
        val reqRef = db.collection("friend_requests").document(requestId)
        return try {
            requireUserId()
            reqRef.update(
                mapOf(
                    "status" to "declined",
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqRef.path)
            Result.failure(e)
        }
    }

    suspend fun cancelFriendRequest(requestId: String): Result<Unit> {
        val reqRef = db.collection("friend_requests").document(requestId)
        return try {
            requireUserId()
            reqRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, reqRef.path)
            Result.failure(e)
        }
    }

    suspend fun openOrCreateDirectChat(currentUser: ChatUser, friendship: Friendship): Result<ChatRoom> {
        val friendUid = friendship.friendUid(currentUser.userId)
        val friendName = friendship.friendName(currentUser.userId)
        val roomId = buildDirectRoomId(currentUser.userId, friendUid)
        val docRef = db.collection("chat_rooms").document(roomId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }

            val existing = runCatching { docRef.get().await() }.getOrNull()
            if (existing != null && existing.exists()) {
                val room = existing.toObject(
                    ChatRoom::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (room != null) return Result.success(room)
            }

            val (uidA, uidB) = sortedPair(currentUser.userId, friendUid)
            val memberUids = listOf(uidA, uidB)
            val memberNames = mapOf(
                currentUser.userId to currentUser.displayName.take(100),
                friendUid to friendName.take(100),
            )

            val payload = mapOf(
                "groupChat" to false,
                "name" to friendName.ifBlank { "Direct Chat" }.take(100),
                "createdBy" to uid,
                "memberUids" to memberUids,
                "memberNames" to memberNames,
                "lastMessageText" to "Say hi!",
                "lastMessageType" to "system",
                "lastSenderId" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()

            Result.success(
                ChatRoom(
                    id = roomId,
                    groupChat = false,
                    name = friendName.ifBlank { "Direct Chat" },
                    createdBy = uid,
                    memberUids = memberUids,
                    memberNames = memberNames,
                    lastMessageText = "Say hi!",
                    lastMessageType = "system",
                    lastSenderId = uid,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createGroupChat(
        currentUser: ChatUser,
        groupName: String,
        selectedFriends: List<Friendship>,
    ): Result<ChatRoom> {
        val safeGroupName = groupName.trim().take(100)
        if (safeGroupName.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a group name."))
        }
        if (selectedFriends.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one friend to create a group."))
        }
        val roomId = "grp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val docRef = db.collection("chat_rooms").document(roomId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }

            val memberNames = mutableMapOf(uid to currentUser.displayName.take(100))
            val memberUids = mutableSetOf(uid)
            selectedFriends.take(29).forEach { friendship ->
                val fUid = friendship.friendUid(uid)
                memberUids.add(fUid)
                memberNames[fUid] = friendship.friendName(uid).take(100)
            }
            val sortedMembers = memberUids.sorted()

            val payload = mapOf(
                "groupChat" to true,
                "name" to safeGroupName,
                "createdBy" to uid,
                "memberUids" to sortedMembers,
                "memberNames" to memberNames,
                "lastMessageText" to "${currentUser.displayName} created the group",
                "lastMessageType" to "system",
                "lastSenderId" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()

            Result.success(
                ChatRoom(
                    id = roomId,
                    groupChat = true,
                    name = safeGroupName,
                    createdBy = uid,
                    memberUids = sortedMembers,
                    memberNames = memberNames,
                    lastMessageText = "${currentUser.displayName} created the group",
                    lastMessageType = "system",
                    lastSenderId = uid,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        room: ChatRoom,
        sender: ChatUser,
        type: ChatMessageType,
        text: String = "",
        mediaBase64: String = "",
        mediaDurationMs: Int = 0,
        oneTime: Boolean = false,
    ): Result<Unit> {
        val roomRef = db.collection("chat_rooms").document(room.id)
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val msgRef = roomRef.collection("messages").document(msgId)
        return try {
            val uid = requireUserId()
            check(uid == sender.userId) { "Authenticated user mismatch." }

            val safeText = text.trim().take(2000)
            if (type == ChatMessageType.TEXT && safeText.isBlank()) {
                return Result.failure(IllegalArgumentException("Message cannot be empty."))
            }
            if ((type == ChatMessageType.PHOTO || type == ChatMessageType.ONE_TIME_PHOTO || type == ChatMessageType.VOICE) &&
                mediaBase64.isBlank()
            ) {
                return Result.failure(IllegalArgumentException("Media payload is empty."))
            }
            check(mediaBase64.length <= 400_000) { "Attachment exceeds maximum allowed size." }

            val isOneTime = type == ChatMessageType.ONE_TIME_PHOTO || oneTime
            val resolvedType = if (isOneTime && type == ChatMessageType.PHOTO) {
                ChatMessageType.ONE_TIME_PHOTO
            } else {
                type
            }

            val previewText = when (resolvedType) {
                ChatMessageType.TEXT -> safeText.take(120)
                ChatMessageType.PHOTO -> if (safeText.isNotBlank()) "📷 $safeText".take(120) else "📷 Photo"
                ChatMessageType.ONE_TIME_PHOTO -> "🔒 View-Once Photo"
                ChatMessageType.VOICE -> "🎤 Voice message (${(mediaDurationMs / 1000).coerceAtLeast(1)}s)"
            }

            val msgPayload = mapOf(
                "roomId" to room.id,
                "senderId" to uid,
                "senderName" to sender.displayName.ifBlank { "JH User" }.take(100),
                "memberUids" to room.memberUids,
                "type" to resolvedType.wireValue,
                "text" to safeText,
                "mediaBase64" to mediaBase64,
                "mediaDurationMs" to mediaDurationMs.coerceIn(0, 60_000),
                "oneTime" to isOneTime,
                "consumed" to false,
                "viewedBy" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(
                roomRef,
                mapOf(
                    "lastMessageText" to previewText,
                    "lastMessageType" to resolvedType.wireValue,
                    "lastSenderId" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    /**
     * Permanently marks a View-Once photo as consumed AND wipes `mediaBase64` from Firestore
     * so it can never be reopened and frees cloud storage immediately.
     */
    suspend fun consumeOneTimePhoto(roomId: String, message: ChatMessage): Result<Unit> {
        val msgRef = db.collection("chat_rooms")
            .document(roomId)
            .collection("messages")
            .document(message.id)
        return try {
            val uid = requireUserId()
            if (!message.oneTime || message.consumed || message.senderId == uid) {
                return Result.success(Unit)
            }
            val updatedViewers = (message.viewedBy + uid).distinct().take(30)
            msgRef.update(
                mapOf(
                    "consumed" to true,
                    "viewedBy" to updatedViewers,
                    "mediaBase64" to "",
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, msgRef.path)
            Result.failure(e)
        }
    }
}
