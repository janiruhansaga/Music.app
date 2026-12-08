package com.example.data.lyrics

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.example.data.cloud.OperationType
import com.example.data.cloud.handleFirestoreError
import com.example.domain.model.Track
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Keep
@IgnoreExtraProperties
data class SharedLyricsDoc(
    @DocumentId val id: String = "",
    val trackId: String = "",
    val trackTitle: String = "",
    val artistName: String = "",
    val lyricsText: String = "",
    val synced: Boolean = false,
    val contributorUid: String = "",
    val contributorName: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
)

/**
 * Community Shared Lyrics cloud store backed by Firestore `/shared_lyrics/{lyricsId}`.
 * Uses the named database (`R.string.firestore_database_id`) and strictly enforces auth gating.
 */
@Singleton
class CloudLyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    fun isSignedIn(): Boolean = !Firebase.auth.currentUser?.uid.isNullOrBlank()

    fun sanitizeLyricsDocId(trackId: String): String {
        val cleaned = trackId.trim()
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(120)
        return cleaned.ifBlank { "track_${trackId.hashCode().toUInt()}" }
    }

    suspend fun getSharedLyrics(trackId: String): SharedLyricsDoc? {
        if (!isSignedIn()) return null
        val docId = sanitizeLyricsDocId(trackId)
        val path = "shared_lyrics/$docId"
        return try {
            val snap = db.collection("shared_lyrics").document(docId).get().await()
            if (!snap.exists()) return null
            snap.toSharedLyricsDoc()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            null
        }
    }

    suspend fun upsertSharedLyrics(
        track: Track,
        lyricsText: String,
        isSynced: Boolean,
    ): Result<Boolean> {
        val user = Firebase.auth.currentUser
            ?: return Result.failure(IllegalStateException("Sign in with Google to share lyrics to the cloud."))
        val uid = user.uid
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("Sign in with Google to share lyrics to the cloud."))
        }

        val cleanText = lyricsText.trim().take(25_000)
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Lyrics cannot be empty."))
        }

        val docId = sanitizeLyricsDocId(track.id)
        val path = "shared_lyrics/$docId"
        val docRef = db.collection("shared_lyrics").document(docId)

        val safeTrackId = track.id.trim().take(200).ifBlank { docId }
        val safeTitle = track.title.trim().take(200).ifBlank { "Unknown Track" }
        val safeArtist = track.artist.trim().take(200).ifBlank { "Unknown Artist" }
        val safeContributor = (user.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "JH Music Listener").take(100)

        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                val existingOwner = existing.getString("contributorUid").orEmpty()
                if (existingOwner != uid) {
                    // Another user already contributed community lyrics for this track; keep local copy safely.
                    return Result.success(false)
                }
                val updatePayload = mapOf<String, Any>(
                    "trackTitle" to safeTitle,
                    "artistName" to safeArtist,
                    "lyricsText" to cleanText,
                    "synced" to isSynced,
                    "contributorName" to safeContributor,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updatePayload).await()
                Result.success(true)
            } else {
                val createPayload = mapOf<String, Any>(
                    "trackId" to safeTrackId,
                    "trackTitle" to safeTitle,
                    "artistName" to safeArtist,
                    "lyricsText" to cleanText,
                    "synced" to isSynced,
                    "contributorUid" to uid,
                    "contributorName" to safeContributor,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createPayload).await()
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving shared lyrics at $path: ${e.message}")
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun DocumentSnapshot.toSharedLyricsDoc(): SharedLyricsDoc? {
        val text = getString("lyricsText")?.trim().orEmpty()
        if (text.isBlank()) return null
        return SharedLyricsDoc(
            id = id,
            trackId = getString("trackId").orEmpty(),
            trackTitle = getString("trackTitle").orEmpty(),
            artistName = getString("artistName").orEmpty(),
            lyricsText = text,
            synced = getBoolean("synced") ?: false,
            contributorUid = getString("contributorUid").orEmpty(),
            contributorName = getString("contributorName").orEmpty().ifBlank { "Community" },
            createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    companion object {
        private const val TAG = "CloudLyricsRepository"
    }
}
