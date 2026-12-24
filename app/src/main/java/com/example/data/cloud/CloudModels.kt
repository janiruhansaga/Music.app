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

@Keep
@IgnoreExtraProperties
data class PublicPlaylistTrack(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String = "",
) {
    fun toDomainTrack(): Track = Track(
        id = trackId,
        title = title.ifBlank { "Unknown Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl.takeIf { it.isNotBlank() },
        isLocal = false,
        localUri = null,
        isFavorite = false,
        isDownloaded = false,
    )
}

@Keep
@IgnoreExtraProperties
data class PublicPlaylist(
    @DocumentId val id: String = "",
    val creatorUid: String = "",
    val creatorName: String = "",
    val creatorPhotoUrl: String? = null,
    val localPlaylistId: Long = 0L,
    val name: String = "",
    val description: String? = null,
    val coverUrl: String? = null,
    val publicPlaylist: Boolean = true,
    val trackCount: Long = 0L,
    val tracks: List<PublicPlaylistTrack> = emptyList(),
    val likedByUids: List<String> = emptyList(),
    val savedByUids: List<String> = emptyList(),
    val likesCount: Long = 0L,
    val savesCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun toDomainTracks(): List<Track> = tracks
        .filter { it.trackId.isNotBlank() }
        .map { it.toDomainTrack() }

    fun effectiveCoverUrl(): String? =
        coverUrl?.takeIf { it.isNotBlank() }
            ?: tracks.firstOrNull { it.thumbnailUrl.isNotBlank() }?.thumbnailUrl

    fun isLikedBy(uid: String?): Boolean = !uid.isNullOrBlank() && likedByUids.contains(uid)

    fun effectiveLikesCount(): Long = maxOf(likesCount, likedByUids.size.toLong())

    fun trendingScore(): Long = (effectiveLikesCount() * 2L) + savesCount
}

@Keep
@IgnoreExtraProperties
data class ListeningPresence(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val listening: Boolean = false,
    val shareEnabled: Boolean = true,
    val trackId: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackThumbnailUrl: String? = null,
    val trackDurationMs: Long = 0L,
    val playableOnline: Boolean = false,
    val friendUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    /**
     * Returns true only when sharing is enabled, the friend is actively playing a song,
     * and the status heartbeat is fresh (within 25 minutes) so crashed/offline sessions
     * automatically fall back to "Not listening right now".
     */
    fun isActivelyListeningNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!shareEnabled || !listening || trackTitle.isBlank()) return false
        val lastMs = updatedAt?.toDate()?.time ?: nowMs
        return (nowMs - lastMs) <= STALE_PRESENCE_WINDOW_MS
    }

    fun toDomainTrackOrNull(): Track? {
        if (!playableOnline || trackId.isBlank() || trackTitle.isBlank()) return null
        return Track(
            id = trackId,
            title = trackTitle,
            artist = trackArtist.ifBlank { "Unknown Artist" },
            album = "",
            durationMs = trackDurationMs,
            thumbnailUrl = trackThumbnailUrl?.takeIf { it.isNotBlank() },
            isLocal = false,
            localUri = null,
            isFavorite = false,
            isDownloaded = false,
        )
    }

    companion object {
        const val STALE_PRESENCE_WINDOW_MS = 25 * 60_000L
    }
}

private val INVALID_ID_CHARS = Regex("[^a-zA-Z0-9_\\-]")

/**
 * Normalizes arbitrary track/playlist identifiers into valid Firestore document IDs
 * matching `^[a-zA-Z0-9_\-]+$` with length 1..128 to satisfy security rule `isValidId()`.
 */
fun sanitizeFirestoreDocId(rawId: String): String {
    val cleaned = rawId.trim().replace(INVALID_ID_CHARS, "_").take(128)
    return cleaned.ifBlank { "item_${rawId.hashCode().toUInt()}" }
}

fun publicPlaylistDocId(creatorUid: String, localPlaylistId: Long): String =
    sanitizeFirestoreDocId("pub_${creatorUid}_$localPlaylistId")

/**
 * Privacy-safe foreground presence heartbeat (no PII) stored at `/app_presence/{userId}`.
 * Queried with `.whereEqualTo("active", true)` to compute the real-time active users count.
 */
@Keep
@IgnoreExtraProperties
data class AppPresence(
    @DocumentId val id: String = "",
    val userId: String = "",
    val active: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    fun isCurrentlyActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!active) return false
        val lastMs = updatedAt?.toDate()?.time ?: nowMs
        return (nowMs - lastMs) <= ACTIVE_WINDOW_MS
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 90_000L
        const val ACTIVE_WINDOW_MS = 4 * 60_000L
    }
}

/**
 * Developer-published live app release metadata stored at `/app_config/latest_release`.
 * Readable by all signed-in users for instant live update popups; writable only by the developer.
 */
@Keep
@IgnoreExtraProperties
data class CloudAppRelease(
    @DocumentId val id: String = "",
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val releaseNotes: String = "",
    val downloadUrl: String = "",
    val sha256: String = "",
    val signature: String = "",
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    companion object {
        const val DEVELOPER_EMAIL = "janiruhansaga2025@gmail.com"
        const val CONFIG_COLLECTION = "app_config"
        const val LATEST_RELEASE_DOC_ID = "latest_release"
    }
}

/**
 * Owner-isolated linked device session stored at `/users/{userId}/devices/{deviceId}`.
 * Supports up to [MAX_LINKED_DEVICES] (2) simultaneous devices signed into the same Google account.
 */
@Keep
@IgnoreExtraProperties
data class UserDeviceSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val osVersion: String = "",
    val active: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun effectiveDeviceId(): String = deviceId.ifBlank { id }

    fun isRecentlyActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!active) return false
        val lastMs = updatedAt?.toDate()?.time ?: nowMs
        return (nowMs - lastMs) <= AppPresence.ACTIVE_WINDOW_MS
    }

    companion object {
        const val MAX_LINKED_DEVICES = 2
    }
}

