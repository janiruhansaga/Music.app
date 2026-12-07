package com.example.data.cloud

import androidx.annotation.Keep
import com.example.domain.model.Track
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CloudFavoriteTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun toDomainTrack(): Track = Track(
        id = trackId.ifBlank { id },
        title = title,
        artist = artist,
        album = album.orEmpty(),
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isLocal = false,
        localUri = null,
        isFavorite = true,
        isDownloaded = false,
    )
}

@Keep
@IgnoreExtraProperties
data class CloudPlaylist(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String? = null,
    val coverUrl: String? = null,
    val trackCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

private val INVALID_ID_CHARS = Regex("[^a-zA-Z0-9_\\-]")

/**
 * Normalizes arbitrary track/playlist identifiers into valid Firestore document IDs
 * matching `^[a-zA-Z0-9_\-]+$` with length 1..128 to satisfy security rule `isValidId()`.
 */
fun sanitizeFirestoreDocId(rawId: String): String {
    val cleaned = rawId.trim().replace(INVALID_ID_CHARS, "_").take(128)
    return cleaned.ifBlank { "item_${rawId.hashCode().toUInt()}" }
}
