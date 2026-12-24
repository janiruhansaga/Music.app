package com.example.jam

import android.util.Log
import com.example.BuildConfig
import com.example.domain.model.Track
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

class GroupJamRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
) {
    private enum class OperationType { CREATE, UPDATE, DELETE, GET, LIST }

    private val sessionsCollection get() = db.collection(COLLECTION_JAM_SESSIONS)
    private val secureRandom = SecureRandom()

    private fun requireUserId(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("Please sign in with Google to use Group Jam.")

    private fun handleFirestoreError(e: Exception, op: OperationType, path: String) {
        val code = (e as? FirebaseFirestoreException)?.code?.name ?: e.javaClass.simpleName
        if (BuildConfig.DEBUG) {
            val uid = auth.currentUser?.uid ?: "unauthenticated"
            Log.e(TAG, "FirestoreError op=$op path=$path uid=$uid code=$code msg=${e.message}", e)
        } else {
            Log.e(TAG, "FirestoreError op=$op code=$code")
        }
    }

    private fun generateRoomCode(): String {
        val chars = ROOM_CODE_ALPHABET
        return buildString(ROOM_CODE_LENGTH) {
            repeat(ROOM_CODE_LENGTH) {
                append(chars[secureRandom.nextInt(chars.length)])
            }
        }
    }

    fun normalizeRoomCode(raw: String): String {
        val stripped = raw.trim()
            .uppercase(Locale.US)
            .removePrefix("JAM_")
            .removePrefix("JAM-")
            .filter { it in 'A'..'Z' || it in '0'..'9' }
        return stripped.take(ROOM_CODE_LENGTH)
    }

    /**
     * Observes active Group Jam sessions where the current user is a joined member OR an invited friend.
     * Strictly matches `allow list` rules (array-contains on memberUids / invitedUids).
     */
    fun observeAvailableJams(uid: String): Flow<List<JamSession>> {
        if (uid.isBlank()) return flowOf(emptyList())

        val memberFlow = sessionsCollection
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(JamSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.getOrNull()
                }.filter { it.active }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (error is CancellationException && firestoreError == null) throw error
                Log.w(TAG, "observeMemberJams failed: ${error.message}")
                emit(emptyList())
            }

        val invitedFlow = sessionsCollection
            .whereArrayContains("invitedUids", uid)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(JamSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.getOrNull()
                }.filter { it.active }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (error is CancellationException && firestoreError == null) throw error
                Log.w(TAG, "observeInvitedJams failed: ${error.message}")
                emit(emptyList())
            }

        return combine(memberFlow, invitedFlow) { memberRooms, invitedRooms ->
            val merged = LinkedHashMap<String, JamSession>()
            memberRooms.forEach { merged[it.id] = it }
            invitedRooms.forEach { merged.putIfAbsent(it.id, it) }
            merged.values.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
        }
    }

    fun observeSession(sessionId: String): Flow<JamSession?> {
        if (sessionId.isBlank()) return flowOf(null)
        return sessionsCollection
            .document(sessionId)
            .snapshots()
            .map { doc ->
                if (!doc.exists()) {
                    null
                } else {
                    runCatching {
                        doc.toObject(JamSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.getOrNull()
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (error is CancellationException && firestoreError == null) throw error
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "observeSession($sessionId) failed: ${error.message}")
                } else {
                    Log.w(TAG, "observeSession failed: ${error.javaClass.simpleName}")
                }
                emit(null)
            }
    }

    suspend fun createSession(
        roomName: String,
        hostDisplayName: String,
        hostPhotoUrl: String?,
        invitedFriendUids: List<String>,
        initialTrack: Track?,
        initialPlaying: Boolean,
        initialPositionMs: Long,
        guestsCanAdd: Boolean = true,
        guestsCanControl: Boolean = false,
    ): Result<JamSession> = try {
        val uid = requireUserId()
        val safeName = roomName.trim().take(60).ifBlank { "${hostDisplayName.trim().take(24)}'s Jam" }
        val safeHostName = hostDisplayName.trim().take(60).ifBlank { "Host" }

        // Pick a fresh 6-char room code (retry up to 3 times if unlikely collision occurs)
        var chosenCode = generateRoomCode()
        var chosenDocId = "jam_$chosenCode"
        for (attempt in 0 until 3) {
            val existing = runCatching { sessionsCollection.document(chosenDocId).get().await() }.getOrNull()
            if (existing == null || !existing.exists()) break
            chosenCode = generateRoomCode()
            chosenDocId = "jam_$chosenCode"
        }

        val nowMs = System.currentTimeMillis()
        val onlineInitial = initialTrack?.takeIf { !it.isLocal && it.id.isNotBlank() }
        val initialQueueEntry = onlineInitial?.let { track ->
            JamQueueTrack.fromTrack(
                track = track,
                addedByUid = uid,
                addedByName = safeHostName,
                entryId = UUID.randomUUID().toString().take(12),
                nowMs = nowMs,
            )
        }

        val invitedClean = invitedFriendUids
            .map { it.trim() }
            .filter { it.isNotBlank() && it != uid }
            .distinct()
            .take(50)

        val memberNames = mapOf(uid to safeHostName)
        val memberPhotos = if (!hostPhotoUrl.isNullOrBlank()) {
            mapOf(uid to hostPhotoUrl.trim().take(500))
        } else {
            emptyMap()
        }

        val payload = linkedMapOf<String, Any?>(
            "roomCode" to chosenCode,
            "name" to safeName,
            "createdBy" to uid,
            "hostUid" to uid,
            "hostName" to safeHostName,
            "active" to true,
            "guestsCanAdd" to guestsCanAdd,
            "guestsCanControl" to guestsCanControl,
            "memberUids" to listOf(uid),
            "memberNames" to memberNames,
            "memberPhotos" to memberPhotos,
            "invitedUids" to invitedClean,
            "kickedUids" to emptyList<String>(),
            "currentTrackId" to (onlineInitial?.id?.take(128) ?: ""),
            "currentTrackTitle" to (onlineInitial?.title?.trim()?.take(200) ?: ""),
            "currentTrackArtist" to (onlineInitial?.artist?.trim()?.take(150) ?: ""),
            "currentTrackThumbnailUrl" to onlineInitial?.thumbnailUrl?.trim()?.take(500),
            "currentTrackDurationMs" to (onlineInitial?.durationMs?.coerceIn(0L, 86_400_000L) ?: 0L),
            "currentQueueIndex" to if (initialQueueEntry != null) 0 else -1,
            "playing" to (onlineInitial != null && initialPlaying),
            "positionMs" to if (onlineInitial != null) initialPositionMs.coerceIn(0L, 86_400_000L) else 0L,
            "playbackUpdatedAtMs" to nowMs,
            "queue" to listOfNotNull(initialQueueEntry?.toFirestoreMap()),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
        ).filterValues { it != null }

        sessionsCollection.document(chosenDocId).set(payload).await()

        val createdSession = JamSession(
            id = chosenDocId,
            roomCode = chosenCode,
            name = safeName,
            createdBy = uid,
            hostUid = uid,
            hostName = safeHostName,
            active = true,
            guestsCanAdd = guestsCanAdd,
            guestsCanControl = guestsCanControl,
            memberUids = listOf(uid),
            memberNames = memberNames,
            memberPhotos = memberPhotos,
            invitedUids = invitedClean,
            currentTrackId = onlineInitial?.id?.take(128) ?: "",
            currentTrackTitle = onlineInitial?.title?.trim()?.take(200) ?: "",
            currentTrackArtist = onlineInitial?.artist?.trim()?.take(150) ?: "",
            currentTrackThumbnailUrl = onlineInitial?.thumbnailUrl?.trim()?.take(500),
            currentTrackDurationMs = onlineInitial?.durationMs?.coerceIn(0L, 86_400_000L) ?: 0L,
            currentQueueIndex = if (initialQueueEntry != null) 0 else -1,
            playing = onlineInitial != null && initialPlaying,
            positionMs = if (onlineInitial != null) initialPositionMs.coerceIn(0L, 86_400_000L) else 0L,
            playbackUpdatedAtMs = nowMs,
            queue = listOfNotNull(initialQueueEntry?.toFirestoreMap()),
        )
        Result.success(createdSession)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.CREATE, COLLECTION_JAM_SESSIONS)
        Result.failure(e)
    }

    suspend fun joinSessionByCode(
        rawCode: String,
        displayName: String,
        photoUrl: String?,
    ): Result<JamSession> = try {
        val uid = requireUserId()
        val code = normalizeRoomCode(rawCode)
        if (code.length != ROOM_CODE_LENGTH) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-character Group Jam code."))
        }
        val sessionId = "jam_$code"
        val docRef = sessionsCollection.document(sessionId)
        val snap = docRef.get().await()
        if (!snap.exists()) {
            return Result.failure(IllegalStateException("No live Group Jam found with code $code."))
        }
        val session = snap.toObject(JamSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?: return Result.failure(IllegalStateException("Unable to load Group Jam session."))

        if (!session.active) {
            return Result.failure(IllegalStateException("This Group Jam session has already ended."))
        }
        if (session.kickedUids.contains(uid)) {
            return Result.failure(IllegalStateException("You were removed from this Group Jam session by the host."))
        }

        if (session.memberUids.contains(uid)) {
            return Result.success(session)
        }
        if (session.memberUids.size >= MAX_MEMBERS) {
            return Result.failure(IllegalStateException("This Group Jam room is full ($MAX_MEMBERS friends max)."))
        }

        val safeName = displayName.trim().take(60).ifBlank { "Friend" }
        val updatedMemberUids = session.memberUids + uid
        val updatedNames = session.memberNames.toMutableMap().apply { put(uid, safeName) }
        val updatedPhotos = session.memberPhotos.toMutableMap().apply {
            if (!photoUrl.isNullOrBlank()) put(uid, photoUrl.trim().take(500))
        }

        docRef.update(
            mapOf(
                "memberUids" to updatedMemberUids,
                "memberNames" to updatedNames,
                "memberPhotos" to updatedPhotos,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()

        Result.success(
            session.copy(
                memberUids = updatedMemberUids,
                memberNames = updatedNames,
                memberPhotos = updatedPhotos,
            ),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/$rawCode")
        Result.failure(e)
    }

    suspend fun leaveSession(session: JamSession): Result<Unit> = try {
        val uid = requireUserId()
        if (!session.active) return Result.success(Unit)
        if (session.hostUid == uid) {
            return endSession(session.id)
        }
        if (!session.memberUids.contains(uid)) return Result.success(Unit)

        val updatedMemberUids = session.memberUids.filterNot { it == uid }
        val updatedNames = session.memberNames.filterKeys { it != uid }
        val updatedPhotos = session.memberPhotos.filterKeys { it != uid }

        sessionsCollection.document(session.id).update(
            mapOf(
                "memberUids" to updatedMemberUids,
                "memberNames" to updatedNames,
                "memberPhotos" to updatedPhotos,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    suspend fun endSession(sessionId: String): Result<Unit> = try {
        requireUserId()
        sessionsCollection.document(sessionId).update(
            mapOf(
                "active" to false,
                "playing" to false,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/$sessionId")
        Result.failure(e)
    }

    suspend fun addTrackToQueue(
        session: JamSession,
        track: Track,
        adderName: String,
    ): Result<JamQueueTrack> = try {
        val uid = requireUserId()
        if (track.isLocal) {
            return Result.failure(IllegalArgumentException("Only online songs can be shared in a Group Jam."))
        }
        if (!session.canUserAddSongs(uid)) {
            return Result.failure(IllegalStateException("Host has locked song additions for this Jam."))
        }
        val currentQueue = session.parsedQueue()
        if (currentQueue.size >= MAX_QUEUE_SIZE) {
            return Result.failure(IllegalStateException("Group song queue is full ($MAX_QUEUE_SIZE songs max)."))
        }

        val entry = JamQueueTrack.fromTrack(
            track = track,
            addedByUid = uid,
            addedByName = adderName,
            entryId = UUID.randomUUID().toString().take(12),
        )
        val updatedQueueMaps = (currentQueue + entry).map { it.toFirestoreMap() }

        // If Host adds a song while nothing is playing yet, also start playing it right away!
        if (session.isHost(uid) && session.currentTrackId.isBlank()) {
            val nowMs = System.currentTimeMillis()
            val updateMap = linkedMapOf<String, Any?>(
                "queue" to updatedQueueMaps,
                "currentTrackId" to entry.trackId,
                "currentTrackTitle" to entry.title,
                "currentTrackArtist" to entry.artist,
                "currentTrackThumbnailUrl" to entry.thumbnailUrl.takeIf { it.isNotBlank() },
                "currentTrackDurationMs" to entry.durationMs,
                "currentQueueIndex" to currentQueue.size,
                "playing" to true,
                "positionMs" to 0L,
                "playbackUpdatedAtMs" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            sessionsCollection.document(session.id).update(updateMap).await()
        } else {
            sessionsCollection.document(session.id).update(
                mapOf(
                    "queue" to updatedQueueMaps,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
        Result.success(entry)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    suspend fun removeTrackFromQueue(
        session: JamSession,
        entryId: String,
    ): Result<Unit> = try {
        val uid = requireUserId()
        val currentQueue = session.parsedQueue()
        val target = currentQueue.firstOrNull { it.entryId == entryId }
            ?: return Result.success(Unit)
        val canRemove = session.isHost(uid) || (session.guestsCanAdd && target.addedByUid == uid)
        if (!canRemove) {
            return Result.failure(IllegalStateException("Only the Host or the friend who added this song can remove it."))
        }
        val updatedQueueMaps = currentQueue
            .filterNot { it.entryId == entryId }
            .map { it.toFirestoreMap() }

        sessionsCollection.document(session.id).update(
            mapOf(
                "queue" to updatedQueueMaps,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    suspend fun syncPlaybackState(
        sessionId: String,
        track: Track?,
        queueIndex: Int,
        playing: Boolean,
        positionMs: Long,
    ): Result<Unit> = try {
        requireUserId()
        val nowMs = System.currentTimeMillis()
        val onlineTrack = track?.takeIf { !it.isLocal && it.id.isNotBlank() }
        val payload = linkedMapOf<String, Any?>(
            "currentTrackId" to (onlineTrack?.id?.take(128) ?: ""),
            "currentTrackTitle" to (onlineTrack?.title?.trim()?.take(200) ?: ""),
            "currentTrackArtist" to (onlineTrack?.artist?.trim()?.take(150) ?: ""),
            "currentTrackThumbnailUrl" to (onlineTrack?.thumbnailUrl?.trim()?.take(500) ?: ""),
            "currentTrackDurationMs" to (onlineTrack?.durationMs?.coerceIn(0L, 86_400_000L) ?: 0L),
            "currentQueueIndex" to queueIndex.coerceIn(-1, MAX_QUEUE_SIZE),
            "playing" to playing,
            "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
            "playbackUpdatedAtMs" to nowMs,
            "updatedAt" to FieldValue.serverTimestamp(),
        ).filterValues { it != null }

        sessionsCollection.document(sessionId).update(payload).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/$sessionId")
        Result.failure(e)
    }

    suspend fun sendReaction(
        sessionId: String,
        emoji: String,
        senderName: String,
    ): Result<Unit> = try {
        val uid = requireUserId()
        val safeEmoji = emoji.trim().take(16).ifBlank { "🔥" }
        val safeSender = senderName.trim().take(60).ifBlank { "Friend" }
        sessionsCollection.document(sessionId).update(
            mapOf(
                "lastReactionEmoji" to safeEmoji,
                "lastReactionBy" to safeSender,
                "lastReactionByUid" to uid,
                "lastReactionAtMs" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/$sessionId")
        Result.failure(e)
    }

    suspend fun updatePermissions(
        sessionId: String,
        guestsCanAdd: Boolean,
        guestsCanControl: Boolean,
    ): Result<Unit> = try {
        requireUserId()
        sessionsCollection.document(sessionId).update(
            mapOf(
                "guestsCanAdd" to guestsCanAdd,
                "guestsCanControl" to guestsCanControl,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/$sessionId")
        Result.failure(e)
    }

    suspend fun inviteFriends(
        session: JamSession,
        friendUids: List<String>,
    ): Result<Unit> = try {
        val uid = requireUserId()
        val mergedInvites = (session.invitedUids + friendUids)
            .map { it.trim() }
            .filter { it.isNotBlank() && it != uid }
            .distinct()
            .take(50)
        sessionsCollection.document(session.id).update(
            mapOf(
                "invitedUids" to mergedInvites,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    suspend fun transferHost(
        session: JamSession,
        newHostUid: String,
    ): Result<Unit> = try {
        val uid = requireUserId()
        if (session.hostUid != uid) {
            return Result.failure(IllegalStateException("Only the current Host can transfer Host control."))
        }
        if (!session.memberUids.contains(newHostUid)) {
            return Result.failure(IllegalStateException("Selected friend is no longer in this Group Jam."))
        }
        val newHostName = session.memberDisplayName(newHostUid).take(60)
        sessionsCollection.document(session.id).update(
            mapOf(
                "hostUid" to newHostUid,
                "hostName" to newHostName,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    suspend fun kickMember(
        session: JamSession,
        targetUid: String,
    ): Result<Unit> = try {
        val uid = requireUserId()
        if (session.hostUid != uid) {
            return Result.failure(IllegalStateException("Only the Host can remove members."))
        }
        if (targetUid == uid) {
            return Result.failure(IllegalStateException("Host cannot kick themselves — use End Jam instead."))
        }
        val updatedMembers = session.memberUids.filterNot { it == targetUid }
        val updatedNames = session.memberNames.filterKeys { it != targetUid }
        val updatedPhotos = session.memberPhotos.filterKeys { it != targetUid }
        val updatedInvites = session.invitedUids.filterNot { it == targetUid }
        val updatedKicked = (session.kickedUids + targetUid).distinct().take(100)

        sessionsCollection.document(session.id).update(
            mapOf(
                "memberUids" to updatedMembers,
                "memberNames" to updatedNames,
                "memberPhotos" to updatedPhotos,
                "invitedUids" to updatedInvites,
                "kickedUids" to updatedKicked,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_JAM_SESSIONS/${session.id}")
        Result.failure(e)
    }

    companion object {
        private const val TAG = "GroupJamRepository"
        const val COLLECTION_JAM_SESSIONS = "jam_sessions"
        private const val ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        const val ROOM_CODE_LENGTH = 6
        const val MAX_MEMBERS = 30
        const val MAX_QUEUE_SIZE = 100
    }
}
