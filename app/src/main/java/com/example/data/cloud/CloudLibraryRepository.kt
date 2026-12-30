package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.PlaylistWithSongs
import com.example.domain.model.Track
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

class CloudLibraryRepository(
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
            throw IllegalStateException("User must be signed in with Google before accessing cloud library.")
        }
        return uid
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                },
        )
    }

    fun observeCloudFavorites(userId: String): Flow<List<CloudFavoriteTrack>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/favorites"
        emitAll(
            db.collection("users").document(userId).collection("favorites")
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(CloudFavoriteTrack::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeCloudPlaylists(userId: String): Flow<List<CloudPlaylist>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/playlists"
        emitAll(
            db.collection("users").document(userId).collection("playlists")
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(CloudPlaylist::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun syncUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val docRef = db.collection("users").document(uid)
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Signed-in user changed; refusing cross-user profile sync." }

            val safeName = (user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "JH Music Listener").take(100)
            val safeEmail = user.email?.trim()?.takeIf { it.isNotBlank() }?.take(254)
            val safePhoto = user.photoUrl?.toString()?.trim()?.takeIf { it.isNotBlank() }?.take(500)

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updatePayload = buildMap<String, Any> {
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            } else {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    if (safePhoto != null) put("photoUrl", safePhoto)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun upsertFavorite(track: Track): Result<Unit> {
        if (track.isLocal) return Result.success(Unit)
        val docId = sanitizeFirestoreDocId(track.id)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/favorites/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("favorites").document(docId)
            docPath = docRef.path

            val safeTrackId = track.id.trim().ifBlank { docId }.take(200)
            val safeTitle = track.title.trim().ifBlank { "Unknown Track" }.take(200)
            val safeArtist = track.artist.trim().ifBlank { "Unknown Artist" }.take(200)
            val safeAlbum = track.album.trim().takeIf { it.isNotBlank() }?.take(200)
            val safeDuration = track.durationMs.coerceIn(0L, 86_400_000L)
            val safeThumb = track.thumbnailUrl?.trim()?.takeIf { it.isNotBlank() }?.take(500)

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updatePayload = buildMap<String, Any> {
                    put("title", safeTitle)
                    put("artist", safeArtist)
                    if (safeAlbum != null) put("album", safeAlbum)
                    put("durationMs", safeDuration)
                    if (safeThumb != null) put("thumbnailUrl", safeThumb)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            } else {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("trackId", safeTrackId)
                    put("title", safeTitle)
                    put("artist", safeArtist)
                    if (safeAlbum != null) put("album", safeAlbum)
                    put("durationMs", safeDuration)
                    if (safeThumb != null) put("thumbnailUrl", safeThumb)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteFavorite(trackId: String): Result<Unit> {
        val docId = sanitizeFirestoreDocId(trackId)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/favorites/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("favorites").document(docId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertPlaylist(
        localPlaylistId: Long,
        name: String,
        description: String?,
        coverUrl: String?,
        trackCount: Int,
    ): Result<Unit> {
        val docId = sanitizeFirestoreDocId("pl_$localPlaylistId")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/playlists/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("playlists").document(docId)
            docPath = docRef.path

            val safeName = name.trim().ifBlank { "Untitled Playlist" }.take(120)
            val safeDesc = description?.trim()?.takeIf { it.isNotBlank() }?.take(500)
            val safeCover = coverUrl?.trim()?.takeIf { it.isNotBlank() }?.take(500)
            val safeCount = trackCount.coerceIn(0, 5000).toLong()

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updatePayload = buildMap<String, Any> {
                    put("name", safeName)
                    if (safeDesc != null) put("description", safeDesc)
                    if (safeCover != null) put("coverUrl", safeCover)
                    put("trackCount", safeCount)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            } else {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("name", safeName)
                    if (safeDesc != null) put("description", safeDesc)
                    if (safeCover != null) put("coverUrl", safeCover)
                    put("trackCount", safeCount)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(localPlaylistId: Long): Result<Unit> {
        val docId = sanitizeFirestoreDocId("pl_$localPlaylistId")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/playlists/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("playlists").document(docId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- YouTube Music-style Community Public Playlists (/public_playlists) ---

    fun observePublicPlaylists(currentUserId: String): Flow<List<PublicPlaylist>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "public_playlists"
        emitAll(
            db.collection("public_playlists")
                .whereEqualTo("publicPlaylist", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(PublicPlaylist::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedWith(
                        compareByDescending<PublicPlaylist> { it.trendingScore() }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L },
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                },
        )
    }

    suspend fun publishOrUpdatePublicPlaylist(
        user: FirebaseUser,
        displayNameOverride: String?,
        playlistWithSongs: PlaylistWithSongs,
    ): Result<Unit> {
        val uid = user.uid
        val docId = publicPlaylistDocId(uid, playlistWithSongs.playlist.playlistId)
        val docRef = db.collection("public_playlists").document(docId)
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Signed-in user mismatch for public playlist publish." }

            val safeCreatorName = (displayNameOverride?.trim()?.takeIf { it.isNotBlank() }
                ?: user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "JH Music Listener").take(100)
            val safeCreatorPhoto = user.photoUrl?.toString()?.trim()?.take(500).orEmpty()
            val safeName = playlistWithSongs.playlist.name.trim().ifBlank { "Untitled Playlist" }.take(120)
            val safeDesc = playlistWithSongs.playlist.description.trim().take(500)

            // Include up to 200 playable online tracks so any user can play them directly
            val onlineTracks = playlistWithSongs.songs
                .filter { !it.isLocal && it.id.isNotBlank() }
                .take(200)
                .map { song ->
                    mapOf(
                        "trackId" to song.id.trim().take(200),
                        "title" to song.title.trim().ifBlank { "Unknown Track" }.take(200),
                        "artist" to song.artist.trim().ifBlank { "Unknown Artist" }.take(200),
                        "album" to song.album.trim().take(200),
                        "durationMs" to song.durationMs.coerceIn(0L, 86_400_000L),
                        "thumbnailUrl" to (song.thumbnailUrl?.trim()?.take(500) ?: ""),
                    )
                }

            val safeCover = (playlistWithSongs.playlist.coverUrl?.trim()?.takeIf { it.isNotBlank() }
                ?: playlistWithSongs.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl?.trim()
                ?: "").take(500)

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updatePayload = mapOf<String, Any>(
                    "creatorName" to safeCreatorName,
                    "creatorPhotoUrl" to safeCreatorPhoto,
                    "name" to safeName,
                    "description" to safeDesc,
                    "coverUrl" to safeCover,
                    "publicPlaylist" to true,
                    "trackCount" to onlineTracks.size.toLong(),
                    "tracks" to onlineTracks,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf<String, Any>(
                    "creatorUid" to uid,
                    "creatorName" to safeCreatorName,
                    "creatorPhotoUrl" to safeCreatorPhoto,
                    "localPlaylistId" to playlistWithSongs.playlist.playlistId.coerceIn(0L, 999_999_999L),
                    "name" to safeName,
                    "description" to safeDesc,
                    "coverUrl" to safeCover,
                    "publicPlaylist" to true,
                    "trackCount" to onlineTracks.size.toLong(),
                    "tracks" to onlineTracks,
                    "likedByUids" to emptyList<String>(),
                    "savedByUids" to emptyList<String>(),
                    "likesCount" to 0L,
                    "savesCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun unpublishPublicPlaylist(localPlaylistId: Long): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val docId = publicPlaylistDocId(uid, localPlaylistId)
        val docRef = db.collection("public_playlists").document(docId)
        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Atomically toggles the signed-in user's Like on a community Public Playlist.
     * Returns true if the playlist is now liked, false if unliked.
     */
    suspend fun togglePublicPlaylistLike(playlistDocId: String): Result<Boolean> {
        val docRef = db.collection("public_playlists").document(playlistDocId)
        return try {
            val uid = requireUserId()
            val nowLiked = db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) {
                    throw IllegalStateException("Public playlist no longer exists.")
                }
                val currentLiked = (snap.get("likedByUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.distinct()
                    .orEmpty()
                val alreadyLiked = uid in currentLiked
                val nextLiked = if (alreadyLiked) {
                    currentLiked.filter { it != uid }
                } else {
                    if (currentLiked.size >= 500) {
                        throw IllegalStateException("This playlist has reached the like list limit.")
                    }
                    currentLiked + uid
                }
                tx.update(
                    docRef,
                    mapOf(
                        "likedByUids" to nextLiked,
                        "likesCount" to nextLiked.size.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
                !alreadyLiked
            }.await()
            Result.success(nowLiked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Atomically records a unique save on a community Public Playlist (deduplicated per UID via savedByUids).
     */
    suspend fun incrementPublicPlaylistSaves(playlistDocId: String): Result<Unit> {
        val docRef = db.collection("public_playlists").document(playlistDocId)
        return try {
            val uid = requireUserId()
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) return@runTransaction
                val currentSaved = (snap.get("savedByUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.distinct()
                    .orEmpty()
                if (uid in currentSaved || currentSaved.size >= 500) {
                    return@runTransaction
                }
                val currentSaves = (snap.getLong("savesCount") ?: 0L).coerceAtLeast(0L)
                tx.update(
                    docRef,
                    mapOf(
                        "savedByUids" to (currentSaved + uid),
                        "savesCount" to (currentSaves + 1L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    // --- Friends-Only Live "Now Listening" Presence (/listening_presence) ---

    fun observeFriendsListeningPresence(currentUserId: String): Flow<List<ListeningPresence>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "listening_presence"
        emitAll(
            db.collection("listening_presence")
                .whereArrayContains("friendUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(ListeningPresence::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                },
        )
    }

    suspend fun updateListeningPresence(
        user: FirebaseUser,
        displayNameOverride: String?,
        listening: Boolean,
        track: Track?,
        friendUids: List<String>,
        shareEnabled: Boolean,
    ): Result<Unit> {
        val uid = user.uid
        val docRef = db.collection("listening_presence").document(uid)
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Signed-in user mismatch for listening presence." }

            val safeName = (displayNameOverride?.trim()?.takeIf { it.isNotBlank() }
                ?: user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "JH Music Listener").take(100)
            val safePhoto = user.photoUrl?.toString()?.trim()?.take(500).orEmpty()
            val safeFriends = friendUids
                .map { it.trim() }
                .filter { it.isNotBlank() && it != uid }
                .distinct()
                .take(200)

            val activeTrack = if (shareEnabled && listening && track != null) track else null
            val effectiveListening = activeTrack != null
            val playableOnline = activeTrack != null && !activeTrack.isLocal && activeTrack.id.isNotBlank()

            val safeTrackId = if (playableOnline) activeTrack!!.id.trim().take(200) else ""
            val safeTrackTitle = activeTrack?.title?.trim()?.take(200).orEmpty()
            val safeTrackArtist = activeTrack?.artist?.trim()?.take(200).orEmpty()
            val safeTrackThumb = activeTrack?.thumbnailUrl?.trim()?.take(500).orEmpty()
            val safeDurationMs = activeTrack?.durationMs?.coerceIn(0L, 86_400_000L) ?: 0L

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updatePayload = mapOf<String, Any>(
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "listening" to effectiveListening,
                    "shareEnabled" to shareEnabled,
                    "trackId" to safeTrackId,
                    "trackTitle" to safeTrackTitle,
                    "trackArtist" to safeTrackArtist,
                    "trackThumbnailUrl" to safeTrackThumb,
                    "trackDurationMs" to safeDurationMs,
                    "playableOnline" to playableOnline,
                    "friendUids" to safeFriends,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "listening" to effectiveListening,
                    "shareEnabled" to shareEnabled,
                    "trackId" to safeTrackId,
                    "trackTitle" to safeTrackTitle,
                    "trackArtist" to safeTrackArtist,
                    "trackThumbnailUrl" to safeTrackThumb,
                    "trackDurationMs" to safeDurationMs,
                    "playableOnline" to playableOnline,
                    "friendUids" to safeFriends,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    // --- Real-Time Active App Users Presence (/app_presence) ---

    fun observeActiveAppPresences(currentUserId: String): Flow<List<AppPresence>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "app_presence"
        emitAll(
            db.collection("app_presence")
                .whereEqualTo("active", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(AppPresence::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                },
        )
    }

    // --- Multi-Device Linked Sessions (/users/{userId}/devices/{deviceId}, up to 2 devices) ---

    fun observeLinkedDevices(userId: String): Flow<List<UserDeviceSession>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/devices"
        emitAll(
            db.collection("users").document(userId).collection("devices")
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        runCatching {
                            doc.toObject(UserDeviceSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        }.getOrNull()
                    }.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                },
        )
    }

    /**
     * Registers or refreshes this device in `/users/{uid}/devices/{deviceId}` so up to
     * [UserDeviceSession.MAX_LINKED_DEVICES] (2) devices stay logged in simultaneously on the same
     * Google account. If more than 2 historical device records exist, prunes only the oldest excess
     * record(s) without ever logging out the other active device.
     */
    suspend fun upsertDeviceSession(
        deviceId: String,
        deviceName: String,
        osVersion: String,
        active: Boolean,
    ): Result<Unit> {
        val safeDeviceId = sanitizeFirestoreDocId(deviceId).take(64)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/devices/$safeDeviceId"
        return try {
            val uid = requireUserId()
            val devicesCol = db.collection("users").document(uid).collection("devices")
            val docRef = devicesCol.document(safeDeviceId)
            docPath = docRef.path

            val safeDeviceName = deviceName.trim().ifBlank { "Android Device" }.take(80)
            val safeOsVersion = osVersion.trim().ifBlank { "Android" }.take(30)

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "deviceName" to safeDeviceName,
                        "osVersion" to safeOsVersion,
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "deviceId" to safeDeviceId,
                        "deviceName" to safeDeviceName,
                        "osVersion" to safeOsVersion,
                        "active" to active,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()

                // Keep up to MAX_LINKED_DEVICES (2) linked sessions: prune only oldest overflow entries
                val allSnap = devicesCol.get().await()
                val others = allSnap.documents
                    .filter { it.id != safeDeviceId }
                    .sortedByDescending { it.getTimestamp("updatedAt")?.toDate()?.time ?: 0L }
                val allowedOthers = (UserDeviceSession.MAX_LINKED_DEVICES - 1).coerceAtLeast(1)
                if (others.size > allowedOthers) {
                    others.drop(allowedOthers).forEach { staleDoc ->
                        runCatching { staleDoc.reference.delete().await() }
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeDeviceSession(deviceId: String): Result<Unit> {
        val safeDeviceId = sanitizeFirestoreDocId(deviceId).take(64)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/devices/$safeDeviceId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("devices").document(safeDeviceId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAppPresence(
        active: Boolean,
        otherDeviceActive: Boolean = false,
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("User must be signed in before updating app presence."))
        }
        // When two devices share the same account and one goes to background or signs out,
        // keep global app_presence active if the second device is still in foreground.
        val effectiveActive = active || otherDeviceActive
        val docRef = db.collection("app_presence").document(uid)
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Signed-in user mismatch for app presence." }

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "active" to effectiveActive,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "active" to effectiveActive,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    // --- Live App Release Broadcast (/app_config/latest_release) ---

    fun observeLatestAppRelease(currentUserId: String): Flow<CloudAppRelease?> = flow {
        if (currentUserId.isBlank()) {
            emit(null)
            return@flow
        }
        val docRef = db.collection(CloudAppRelease.CONFIG_COLLECTION)
            .document(CloudAppRelease.LATEST_RELEASE_DOC_ID)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            CloudAppRelease::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == currentUserId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    emit(null)
                },
        )
    }

    suspend fun fetchLatestAppReleaseOnce(): CloudAppRelease? {
        if (auth.currentUser == null) return null
        val docRef = db.collection(CloudAppRelease.CONFIG_COLLECTION)
            .document(CloudAppRelease.LATEST_RELEASE_DOC_ID)
        return try {
            val snapshot = docRef.get().await()
            if (snapshot.exists()) {
                snapshot.toObject(
                    CloudAppRelease::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            null
        }
    }

    suspend fun publishAppReleaseUpdate(
        versionCode: Int,
        versionName: String,
        releaseNotes: String,
        downloadUrl: String,
        sha256: String = "",
        signature: String = "",
    ): Result<Unit> {
        val docRef = db.collection(CloudAppRelease.CONFIG_COLLECTION)
            .document(CloudAppRelease.LATEST_RELEASE_DOC_ID)
        return try {
            val uid = requireUserId()
            val currentUser = auth.currentUser
            val email = currentUser?.email.orEmpty()
            if (currentUser?.isEmailVerified != true || !email.equals(CloudAppRelease.DEVELOPER_EMAIL, ignoreCase = true)) {
                return Result.failure(SecurityException("Only the verified JH Music developer can broadcast app updates."))
            }

            val safeVersionCode = versionCode.coerceIn(1, 999_999)
            val safeVersionName = versionName.trim().take(40)
            if (safeVersionName.isBlank()) {
                return Result.failure(IllegalArgumentException("Version name cannot be empty."))
            }
            val safeNotes = releaseNotes.trim().take(1000)
            val safeUrl = downloadUrl.trim().take(500)
            if (!SafeUrlValidator.isAllowedUpdateDownloadUrl(safeUrl)) {
                return Result.failure(
                    IllegalArgumentException("Download URL must point to janiruportfolo.vercel.app or an official JH Music GitHub Releases HTTPS link."),
                )
            }
            val safeSha256 = sha256.trim().lowercase()
            if (safeSha256.isNotEmpty() && !Regex("^[a-f0-9]{64}$").matches(safeSha256)) {
                return Result.failure(
                    IllegalArgumentException("APK SHA-256 must be a valid 64-character hex digest."),
                )
            }
            val safeSignature = signature.trim().take(512)

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "latestVersionCode" to safeVersionCode,
                        "latestVersionName" to safeVersionName,
                        "releaseNotes" to safeNotes,
                        "downloadUrl" to safeUrl,
                        "sha256" to safeSha256,
                        "signature" to safeSignature,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "latestVersionCode" to safeVersionCode,
                        "latestVersionName" to safeVersionName,
                        "releaseNotes" to safeNotes,
                        "downloadUrl" to safeUrl,
                        "sha256" to safeSha256,
                        "signature" to safeSignature,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }
}

