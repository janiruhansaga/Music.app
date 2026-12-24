package com.example.chat

import android.content.Context
import com.example.R
import com.example.data.cloud.OperationType
import com.example.data.cloud.handleFirestoreError
import com.example.security.SafeUrlValidator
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
 * Firestore repository for JH Music Secure Chat & Communities:
 * - Discoverable directory with Nickname, Member Tag & Privacy Controls (/chat_users)
 * - Friend requests (/friend_requests) & Accepted friendships (/friendships)
 * - 1-on-1 DMs, Group Chats, Communities & Official Developer Feedback Community (/chat_rooms)
 * - Real-time messages with Quote Replies, @Mentions, Member Tags, Photos, View-Once & Voice Notes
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
            val rawEmail = (user.email?.trim()?.lowercase()?.takeIf { it.length >= 3 }
                ?: "${uid.take(8)}@jhmusic.app").take(254)
            val safePhoto = user.photoUrl?.toString()?.trim()?.takeIf { it.isNotBlank() }?.take(500)
            val isDeveloper = user.isEmailVerified && rawEmail.equals(DEVELOPER_EMAIL, ignoreCase = true)

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val existingUser = runCatching { existingSnap.toObject(ChatUser::class.java) }.getOrNull()
                val preservedNickname = existingUser?.nickname?.trim().orEmpty().take(40)
                val preservedTag = existingUser?.memberTag?.trim().orEmpty()
                    .ifBlank { if (isDeveloper) "Developer" else "" }
                    .take(24)
                val preservedDiscoverable = existingUser?.discoverable ?: true
                val preservedHideEmail = existingUser?.hideEmail ?: false
                val persistedEmail = if (preservedHideEmail) "" else rawEmail
                val preservedInvites = existingUser?.allowGroupInvites
                    ?.takeIf { it == "everyone" || it == "friends_only" }
                    ?: "everyone"

                val updateMap = buildMap<String, Any> {
                    put("displayName", safeName)
                    put("nickname", preservedNickname)
                    put("memberTag", preservedTag)
                    put("emailLower", persistedEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("discoverable", preservedDiscoverable)
                    put("hideEmail", preservedHideEmail)
                    put("allowGroupInvites", preservedInvites)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updateMap).await()
                Result.success(
                    ChatUser(
                        id = uid,
                        userId = uid,
                        displayName = safeName,
                        nickname = preservedNickname,
                        memberTag = preservedTag,
                        emailLower = persistedEmail,
                        photoUrl = safePhoto,
                        discoverable = preservedDiscoverable,
                        hideEmail = preservedHideEmail,
                        allowGroupInvites = preservedInvites,
                    ),
                )
            } else {
                val defaultTag = if (isDeveloper) "Developer" else ""
                val createMap = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    put("nickname", "")
                    put("memberTag", defaultTag)
                    put("emailLower", rawEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("discoverable", true)
                    put("hideEmail", false)
                    put("allowGroupInvites", "everyone")
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createMap).await()
                Result.success(
                    ChatUser(
                        id = uid,
                        userId = uid,
                        displayName = safeName,
                        nickname = "",
                        memberTag = defaultTag,
                        emailLower = rawEmail,
                        photoUrl = safePhoto,
                        discoverable = true,
                        hideEmail = false,
                        allowGroupInvites = "everyone",
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateProfileAndPrivacy(
        currentUser: ChatUser,
        nickname: String,
        memberTag: String,
        discoverable: Boolean,
        hideEmail: Boolean,
        allowGroupInvites: String,
    ): Result<ChatUser> {
        val docRef = db.collection("chat_users").document(currentUser.userId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }

            val cleanNickname = nickname.trim().take(40)
            val cleanTag = memberTag.trim().take(24)
            val cleanInvites = if (allowGroupInvites == "friends_only") "friends_only" else "everyone"
            val persistedEmail = if (hideEmail) {
                ""
            } else {
                (auth.currentUser?.email?.trim()?.lowercase()?.takeIf { it.length >= 3 }
                    ?: currentUser.emailLower.takeIf { it.length >= 3 }
                    ?: "${uid.take(8)}@jhmusic.app").take(254)
            }

            docRef.update(
                mapOf(
                    "nickname" to cleanNickname,
                    "memberTag" to cleanTag,
                    "emailLower" to persistedEmail,
                    "discoverable" to discoverable,
                    "hideEmail" to hideEmail,
                    "allowGroupInvites" to cleanInvites,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            Result.success(
                currentUser.copy(
                    nickname = cleanNickname,
                    memberTag = cleanTag,
                    emailLower = persistedEmail,
                    discoverable = discoverable,
                    hideEmail = hideEmail,
                    allowGroupInvites = cleanInvites,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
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
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(ChatUser::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                        .filter { it.userId.isNotBlank() && it.userId != currentUserId }
                        .sortedBy { it.effectiveName.lowercase() }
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
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(FriendRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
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
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(Friendship::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedBy { it.friendName(currentUserId).lowercase() }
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
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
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

    /**
     * Observes all public-join Communities (including the Official Developer Feedback Community).
     * Single-field equality filter (`publicJoin == true`) requires zero composite indexes.
     */
    fun observePublicCommunities(currentUserId: String): Flow<List<ChatRoom>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chat_rooms"
        emitAll(
            db.collection(path)
                .whereEqualTo("publicJoin", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                        .filter { it.community }
                        .sortedWith(
                            compareByDescending<ChatRoom> { it.officialCommunity }
                                .thenByDescending { it.memberUids.size }
                                .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L },
                        )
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

    fun observeMessages(
        roomId: String,
        currentUserId: String,
        isPublicCommunity: Boolean = false,
    ): Flow<List<ChatMessage>> = flow {
        if (roomId.isBlank() || currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chat_rooms/$roomId/messages"
        val baseCollection = db.collection("chat_rooms").document(roomId).collection("messages")
        val query = if (isPublicCommunity) {
            baseCollection.whereEqualTo("publicCommunity", true)
        } else {
            baseCollection.whereArrayContains("memberUids", currentUserId)
        }
        emitAll(
            query
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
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

    // --- Official Main Developer Feedback Community & User Communities ---

    /**
     * Opens (or bootstraps on first ever visit) the Official JH Music Developer Feedback Community
     * (`jh_music_official_community`) and ensures the signed-in user is joined so they can
     * immediately message the developer or read announcements.
     */
    suspend fun openOrJoinOfficialCommunity(currentUser: ChatUser): Result<ChatRoom> {
        val docRef = db.collection("chat_rooms").document(OFFICIAL_COMMUNITY_ID)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }

            val snap = docRef.get().await()
            if (snap.exists()) {
                val room = snap.toObject(
                    ChatRoom::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ) ?: throw IllegalStateException("Could not read Official Community.")

                if (!room.memberUids.contains(uid)) {
                    return joinPublicCommunity(room, currentUser)
                }

                // Keep developer's tag/admin status and user's nickname synced
                val updatedNames = room.memberNames.toMutableMap().apply {
                    put(uid, currentUser.effectiveName.take(100))
                }
                val updatedTags = room.memberTags.toMutableMap().apply {
                    if (currentUser.isDeveloper) {
                        put(uid, "Developer")
                    } else if (currentUser.effectiveTag.isNotBlank() && get(uid).isNullOrBlank()) {
                        put(uid, currentUser.effectiveTag.take(24))
                    }
                }
                val needsSync = updatedNames != room.memberNames || updatedTags != room.memberTags
                if (needsSync) {
                    runCatching {
                        docRef.update(
                            mapOf(
                                "memberNames" to updatedNames,
                                "memberTags" to updatedTags,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        ).await()
                    }
                }
                Result.success(room.copy(memberNames = updatedNames, memberTags = updatedTags))
            } else {
                val isVerifiedDeveloper = auth.currentUser?.isEmailVerified == true &&
                    auth.currentUser?.email.equals(DEVELOPER_EMAIL, ignoreCase = true)
                if (!isVerifiedDeveloper) {
                    return Result.failure(
                        IllegalStateException(
                            "The Official Community is being initialized by the JH Music developer. Please try again shortly.",
                        ),
                    )
                }
                val memberNames = mapOf(uid to currentUser.effectiveName.take(100))
                val initialTag = "Developer"
                val memberTags = mapOf(uid to initialTag)
                val adminUids = listOf(uid)

                val payload = mapOf(
                    "groupChat" to true,
                    "community" to true,
                    "officialCommunity" to true,
                    "publicJoin" to true,
                    "name" to OFFICIAL_COMMUNITY_NAME,
                    "description" to OFFICIAL_COMMUNITY_DESC,
                    "createdBy" to uid,
                    "memberUids" to listOf(uid),
                    "memberNames" to memberNames,
                    "memberTags" to memberTags,
                    "adminUids" to adminUids,
                    "onlyAdminsCanMessage" to false,
                    "onlyAdminsCanEditInfo" to true,
                    "membersCanInvite" to true,
                    "lastMessageText" to "Welcome! Send your feedback directly to the JH Music developer.",
                    "lastMessageType" to "system",
                    "lastSenderId" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
                Result.success(
                    ChatRoom(
                        id = OFFICIAL_COMMUNITY_ID,
                        groupChat = true,
                        community = true,
                        officialCommunity = true,
                        publicJoin = true,
                        name = OFFICIAL_COMMUNITY_NAME,
                        description = OFFICIAL_COMMUNITY_DESC,
                        createdBy = uid,
                        memberUids = listOf(uid),
                        memberNames = memberNames,
                        memberTags = memberTags,
                        adminUids = adminUids,
                        onlyAdminsCanMessage = false,
                        onlyAdminsCanEditInfo = true,
                        membersCanInvite = true,
                        lastMessageText = "Welcome! Send your feedback directly to the JH Music developer.",
                        lastMessageType = "system",
                        lastSenderId = uid,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createCommunity(
        currentUser: ChatUser,
        name: String,
        description: String,
        publicJoin: Boolean,
        onlyAdminsCanMessage: Boolean,
        selectedFriends: List<Friendship>,
    ): Result<ChatRoom> {
        val safeName = name.trim().take(100)
        if (safeName.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a community name."))
        }
        val safeDesc = description.trim().take(400)
        val roomId = "comm_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val docRef = db.collection("chat_rooms").document(roomId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }

            val memberNames = mutableMapOf(uid to currentUser.effectiveName.take(100))
            val memberTags = mutableMapOf(
                uid to (currentUser.effectiveTag.ifBlank { "Creator" }).take(24),
            )
            val memberUids = mutableSetOf(uid)
            selectedFriends.take(100).forEach { friendship ->
                val fUid = friendship.friendUid(uid)
                memberUids.add(fUid)
                memberNames[fUid] = friendship.friendName(uid).take(100)
            }
            val sortedMembers = memberUids.sorted()
            val adminUids = listOf(uid)

            val payload = mapOf(
                "groupChat" to true,
                "community" to true,
                "officialCommunity" to false,
                "publicJoin" to publicJoin,
                "name" to safeName,
                "description" to safeDesc,
                "createdBy" to uid,
                "memberUids" to sortedMembers,
                "memberNames" to memberNames,
                "memberTags" to memberTags,
                "adminUids" to adminUids,
                "onlyAdminsCanMessage" to onlyAdminsCanMessage,
                "onlyAdminsCanEditInfo" to true,
                "membersCanInvite" to true,
                "lastMessageText" to "${currentUser.effectiveName} created this community",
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
                    community = true,
                    officialCommunity = false,
                    publicJoin = publicJoin,
                    name = safeName,
                    description = safeDesc,
                    createdBy = uid,
                    memberUids = sortedMembers,
                    memberNames = memberNames,
                    memberTags = memberTags,
                    adminUids = adminUids,
                    onlyAdminsCanMessage = onlyAdminsCanMessage,
                    onlyAdminsCanEditInfo = true,
                    membersCanInvite = true,
                    lastMessageText = "${currentUser.effectiveName} created this community",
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

    suspend fun joinPublicCommunity(room: ChatRoom, currentUser: ChatUser): Result<ChatRoom> {
        val docRef = db.collection("chat_rooms").document(room.id)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }
            if (room.memberUids.contains(uid)) return Result.success(room)

            val updatedMembers = (room.memberUids + uid).distinct()
            val updatedNames = room.memberNames.toMutableMap().apply {
                put(uid, currentUser.effectiveName.take(100))
            }
            val updatedTags = room.memberTags.toMutableMap().apply {
                val tag = if (currentUser.isDeveloper) "Developer" else currentUser.effectiveTag
                if (tag.isNotBlank()) put(uid, tag.take(24))
            }

            docRef.update(
                mapOf(
                    "memberUids" to updatedMembers,
                    "memberNames" to updatedNames,
                    "memberTags" to updatedTags,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            Result.success(
                room.copy(
                    memberUids = updatedMembers,
                    memberNames = updatedNames,
                    memberTags = updatedTags,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun leaveRoom(room: ChatRoom, currentUserId: String): Result<Unit> {
        val docRef = db.collection("chat_rooms").document(room.id)
        return try {
            val uid = requireUserId()
            check(uid == currentUserId) { "Authenticated user mismatch." }
            val remaining = room.memberUids.filter { it != uid }
            if (remaining.isEmpty()) {
                docRef.delete().await()
                return Result.success(Unit)
            }
            val updatedNames = room.memberNames.toMutableMap().apply { remove(uid) }
            val updatedTags = room.memberTags.toMutableMap().apply { remove(uid) }
            docRef.update(
                mapOf(
                    "memberUids" to remaining,
                    "memberNames" to updatedNames,
                    "memberTags" to updatedTags,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateRoomPermissionsAndInfo(
        room: ChatRoom,
        currentUser: ChatUser,
        name: String = room.name,
        description: String = room.description,
        onlyAdminsCanMessage: Boolean = room.onlyAdminsCanMessage,
        onlyAdminsCanEditInfo: Boolean = room.onlyAdminsCanEditInfo,
        membersCanInvite: Boolean = room.membersCanInvite,
        publicJoin: Boolean = room.publicJoin,
        adminUids: List<String> = room.adminUids,
        memberUids: List<String> = room.memberUids,
        memberNames: Map<String, String> = room.memberNames,
        memberTags: Map<String, String> = room.memberTags,
    ): Result<ChatRoom> {
        val docRef = db.collection("chat_rooms").document(room.id)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }
            val isAdmin = room.isAdmin(uid, currentUser.emailLower)

            val safeName = name.trim().ifBlank { room.name }.take(100)
            val safeDesc = description.trim().take(400)

            val updates = if (isAdmin) {
                buildMap<String, Any> {
                    put("name", safeName)
                    put("description", safeDesc)
                    put("onlyAdminsCanMessage", onlyAdminsCanMessage)
                    put("onlyAdminsCanEditInfo", onlyAdminsCanEditInfo)
                    put("membersCanInvite", membersCanInvite)
                    if (room.community) put("publicJoin", publicJoin)
                    put("adminUids", adminUids.distinct().take(30))
                    put("memberUids", memberUids.distinct())
                    put("memberNames", memberNames)
                    put("memberTags", memberTags)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
            } else if (!room.onlyAdminsCanEditInfo && (safeName != room.name || safeDesc != room.description)) {
                mapOf(
                    "name" to safeName,
                    "description" to safeDesc,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            } else if (room.membersCanInvite && memberUids.size > room.memberUids.size) {
                val safeInviteNames = room.memberNames.toMutableMap().apply {
                    memberNames.forEach { (k, v) ->
                        if (!containsKey(k)) put(k, v)
                    }
                }
                mapOf(
                    "memberUids" to memberUids.distinct(),
                    "memberNames" to safeInviteNames,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            } else {
                val selfNames = room.memberNames.toMutableMap().apply {
                    memberNames[uid]?.let { put(uid, it) }
                }
                val selfTags = room.memberTags.toMutableMap().apply {
                    memberTags[uid]?.let { put(uid, it) }
                }
                mapOf(
                    "memberUids" to room.memberUids,
                    "memberNames" to selfNames,
                    "memberTags" to selfTags,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            }

            docRef.update(updates).await()
            Result.success(
                room.copy(
                    name = safeName,
                    description = safeDesc,
                    onlyAdminsCanMessage = if (isAdmin) onlyAdminsCanMessage else room.onlyAdminsCanMessage,
                    onlyAdminsCanEditInfo = if (isAdmin) onlyAdminsCanEditInfo else room.onlyAdminsCanEditInfo,
                    membersCanInvite = if (isAdmin) membersCanInvite else room.membersCanInvite,
                    publicJoin = if (isAdmin && room.community) publicJoin else room.publicJoin,
                    adminUids = if (isAdmin) adminUids.distinct().take(30) else room.adminUids,
                    memberUids = memberUids.distinct(),
                    memberNames = memberNames,
                    memberTags = memberTags,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    // --- Friend Requests & Friendships ---

    suspend fun sendFriendRequest(currentUser: ChatUser, targetUser: ChatUser): Result<Unit> {
        val requestId = "${currentUser.userId}_${targetUser.userId}"
        val docRef = db.collection("friend_requests").document(requestId)
        return try {
            val uid = requireUserId()
            check(uid == currentUser.userId) { "Authenticated user mismatch." }
            check(uid != targetUser.userId) { "Cannot send a friend request to yourself." }

            val existing = runCatching { docRef.get().await() }.getOrNull()
            if (existing != null && existing.exists()) {
                val status = existing.getString("status")
                if (status == "pending") return Result.success(Unit)
                if (status == "declined") docRef.delete().await()
            }

            val payload = buildMap<String, Any> {
                put("fromUid", currentUser.userId)
                put("toUid", targetUser.userId)
                put("fromName", currentUser.effectiveName.take(100))
                put("fromEmail", currentUser.emailLower.take(254))
                currentUser.photoUrl?.takeIf { it.isNotBlank() }?.let { put("fromPhotoUrl", it.take(500)) }
                put("toName", targetUser.effectiveName.take(100))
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
                currentUser.userId to currentUser.effectiveName.take(100),
                friendUid to friendName.take(100),
            )

            val payload = mapOf(
                "groupChat" to false,
                "community" to false,
                "officialCommunity" to false,
                "publicJoin" to false,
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
        onlyAdminsCanMessage: Boolean = false,
        onlyAdminsCanEditInfo: Boolean = true,
        membersCanInvite: Boolean = true,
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

            val memberNames = mutableMapOf(uid to currentUser.effectiveName.take(100))
            val memberTags = mutableMapOf(
                uid to (currentUser.effectiveTag.ifBlank { "Admin" }).take(24),
            )
            val memberUids = mutableSetOf(uid)
            selectedFriends.take(29).forEach { friendship ->
                val fUid = friendship.friendUid(uid)
                memberUids.add(fUid)
                memberNames[fUid] = friendship.friendName(uid).take(100)
            }
            val sortedMembers = memberUids.sorted()
            val adminUids = listOf(uid)

            val payload = mapOf(
                "groupChat" to true,
                "community" to false,
                "officialCommunity" to false,
                "publicJoin" to false,
                "name" to safeGroupName,
                "description" to "",
                "createdBy" to uid,
                "memberUids" to sortedMembers,
                "memberNames" to memberNames,
                "memberTags" to memberTags,
                "adminUids" to adminUids,
                "onlyAdminsCanMessage" to onlyAdminsCanMessage,
                "onlyAdminsCanEditInfo" to onlyAdminsCanEditInfo,
                "membersCanInvite" to membersCanInvite,
                "lastMessageText" to "${currentUser.effectiveName} created the group",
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
                    memberTags = memberTags,
                    adminUids = adminUids,
                    onlyAdminsCanMessage = onlyAdminsCanMessage,
                    onlyAdminsCanEditInfo = onlyAdminsCanEditInfo,
                    membersCanInvite = membersCanInvite,
                    lastMessageText = "${currentUser.effectiveName} created the group",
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
        mediaUrl: String = "",
        mediaDurationMs: Int = 0,
        oneTime: Boolean = false,
        replyTo: ChatMessage? = null,
        mentionedUids: List<String> = emptyList(),
    ): Result<ChatMessage> {
        val roomRef = db.collection("chat_rooms").document(room.id)
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val msgRef = roomRef.collection("messages").document(msgId)
        return try {
            val uid = requireUserId()
            check(uid == sender.userId) { "Authenticated user mismatch." }
            check(room.canSendMessages(uid, sender.emailLower)) {
                "Only admins can send messages in this room."
            }

            val safeText = text.trim().take(2000)
            val safeMediaUrl = mediaUrl.trim().take(600)
            if (safeMediaUrl.isNotEmpty()) {
                check(SafeUrlValidator.isAllowedChatGifUrl(safeMediaUrl)) {
                    "GIF URL must be from an approved JH Music GIF provider."
                }
            }
            if (type == ChatMessageType.TEXT && safeText.isBlank()) {
                return Result.failure(IllegalArgumentException("Message cannot be empty."))
            }
            if ((type == ChatMessageType.PHOTO || type == ChatMessageType.ONE_TIME_PHOTO || type == ChatMessageType.VOICE) &&
                mediaBase64.isBlank()
            ) {
                return Result.failure(IllegalArgumentException("Media payload is empty."))
            }
            if (type == ChatMessageType.GIF && mediaBase64.isBlank() && safeMediaUrl.isBlank()) {
                return Result.failure(IllegalArgumentException("GIF payload is empty."))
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
                ChatMessageType.GIF -> if (safeText.isNotBlank()) "🎬 GIF • $safeText".take(120) else "🎬 GIF"
            }

            val resolvedTag = when {
                sender.isDeveloper && room.officialCommunity -> "Developer"
                !room.memberTags[uid].isNullOrBlank() -> room.memberTags[uid]!!.trim()
                sender.effectiveTag.isNotBlank() -> sender.effectiveTag
                room.isAdmin(uid, sender.emailLower) && (room.groupChat || room.community) -> "Admin"
                else -> ""
            }.take(30)

            val replyPreviewText = replyTo?.let { target ->
                when (target.parsedType) {
                    ChatMessageType.TEXT -> target.text.take(200)
                    ChatMessageType.PHOTO -> target.text.ifBlank { "📷 Photo" }.take(200)
                    ChatMessageType.ONE_TIME_PHOTO -> "🔒 View-Once Photo"
                    ChatMessageType.VOICE -> "🎤 Voice Note"
                    ChatMessageType.GIF -> target.text.ifBlank { "🎬 GIF" }.take(200)
                }
            }.orEmpty()

            val cleanMentions = mentionedUids.distinct().filter { it.isNotBlank() }.take(30)
            val initialArchivedBy = if (!isOneTime && !room.publicJoin && !room.community) {
                listOf(uid)
            } else {
                emptyList()
            }

            val msgPayload = buildMap<String, Any> {
                put("roomId", room.id)
                put("senderId", uid)
                put("senderName", sender.effectiveName.take(100))
                if (resolvedTag.isNotBlank()) put("senderTag", resolvedTag)
                put("memberUids", room.memberUids)
                if (room.publicJoin) put("publicCommunity", true)
                put("type", resolvedType.wireValue)
                put("text", safeText)
                if (replyTo != null) {
                    put("replyToMessageId", replyTo.id.take(128))
                    put("replyToSenderName", replyTo.senderName.ifBlank { "Member" }.take(100))
                    put("replyToText", replyPreviewText.take(300))
                }
                if (cleanMentions.isNotEmpty()) {
                    put("mentionedUids", cleanMentions)
                }
                put("mediaBase64", mediaBase64)
                if (safeMediaUrl.isNotBlank()) {
                    put("mediaUrl", safeMediaUrl)
                }
                put("mediaDurationMs", mediaDurationMs.coerceIn(0, 60_000))
                put("oneTime", isOneTime)
                put("consumed", false)
                put("viewedBy", emptyList<String>())
                if (initialArchivedBy.isNotEmpty()) {
                    put("archivedBy", initialArchivedBy)
                }
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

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

            val nowTs = com.google.firebase.Timestamp.now()
            Result.success(
                ChatMessage(
                    id = msgId,
                    roomId = room.id,
                    senderId = uid,
                    senderName = sender.effectiveName.take(100),
                    senderTag = resolvedTag,
                    memberUids = room.memberUids,
                    publicCommunity = room.publicJoin,
                    type = resolvedType.wireValue,
                    text = safeText,
                    replyToMessageId = replyTo?.id?.take(128).orEmpty(),
                    replyToSenderName = replyTo?.senderName?.ifBlank { "Member" }?.take(100).orEmpty(),
                    replyToText = replyPreviewText.take(300),
                    mentionedUids = cleanMentions,
                    mediaBase64 = mediaBase64,
                    mediaUrl = safeMediaUrl,
                    mediaDurationMs = mediaDurationMs.coerceIn(0, 60_000),
                    oneTime = isOneTime,
                    consumed = false,
                    viewedBy = emptyList(),
                    archivedBy = initialArchivedBy,
                    reactions = emptyMap(),
                    createdAt = nowTs,
                    updatedAt = nowTs,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    /**
     * Toggles the current signed-in user's emoji reaction on a live Firestore message.
     * Enforces single-key self-update matching firestore.rules Action 3.
     */
    suspend fun toggleMessageReaction(
        roomId: String,
        message: ChatMessage,
        emoji: String,
    ): Result<Map<String, String>> {
        val cleanEmoji = emoji.trim().take(16)
        val msgRef = db.collection("chat_rooms")
            .document(roomId)
            .collection("messages")
            .document(message.id)
        return try {
            val uid = requireUserId()
            val updated = message.reactions.toMutableMap()
            if (cleanEmoji.isEmpty() || updated[uid] == cleanEmoji) {
                updated.remove(uid)
            } else {
                updated[uid] = cleanEmoji
            }
            // Best-effort Firestore update (message may already be archived-only after relay cleanup)
            runCatching {
                msgRef.update(
                    mapOf(
                        "reactions" to updated,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Marks a private non-View-Once message as safely saved in the user's local archive / Google Drive.
     * Once every member in the private room has archived their own copy, deletes the temporary relay
     * document from Firestore so Firebase storage stays near zero.
     *
     * NEVER runs for View-Once (`oneTime`) photos or Public Communities.
     */
    suspend fun acknowledgeArchivedAndCleanupRelay(
        room: ChatRoom,
        message: ChatMessage,
    ): Result<Boolean> {
        if (room.community || room.publicJoin || message.publicCommunity) return Result.success(false)
        if (message.oneTime || message.parsedType == ChatMessageType.ONE_TIME_PHOTO) return Result.success(false)
        if (message.id.isBlank() || room.id.isBlank()) return Result.success(false)

        val msgRef = db.collection("chat_rooms")
            .document(room.id)
            .collection("messages")
            .document(message.id)

        return try {
            val uid = requireUserId()
            if (!message.memberUids.contains(uid)) return Result.success(false)

            val updatedArchivedBy = (message.archivedBy + uid).distinct()
            val allMembersArchived = message.memberUids.isNotEmpty() &&
                message.memberUids.all { updatedArchivedBy.contains(it) }

            if (allMembersArchived) {
                msgRef.delete().await()
                Result.success(true)
            } else if (!message.archivedBy.contains(uid)) {
                msgRef.update(
                    mapOf(
                        "archivedBy" to updatedArchivedBy,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                Result.success(false)
            } else {
                Result.success(false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Relay cleanup is best-effort (e.g., if peer already cleaned it up concurrently)
            Result.failure(e)
        }
    }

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
