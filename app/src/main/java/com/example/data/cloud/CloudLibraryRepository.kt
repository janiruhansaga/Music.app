package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.domain.model.Track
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
                    snapshot.toObjects(
                        CloudFavoriteTrack::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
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
                    snapshot.toObjects(
                        CloudPlaylist::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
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
}
