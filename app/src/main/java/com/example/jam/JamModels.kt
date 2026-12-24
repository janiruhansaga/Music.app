package com.example.jam

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.example.domain.model.Track
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

val JAM_REACTION_EMOJIS = listOf("🔥", "❤️", "🎵", "🎉", "💃", "👏")

@Immutable
data class JamQueueTrack(
    val entryId: String = "",
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String = "",
    val addedByUid: String = "",
    val addedByName: String = "",
    val addedAtMs: Long = 0L,
) {
    fun toTrack(): Track = Track(
        id = trackId,
        title = title.ifBlank { "Untitled Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album,
        durationMs = durationMs.coerceAtLeast(0L),
        thumbnailUrl = thumbnailUrl.takeIf { it.isNotBlank() },
        isLocal = false,
    )

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "entryId" to entryId.take(64),
        "trackId" to trackId.take(128),
        "title" to title.take(200),
        "artist" to artist.take(150),
        "album" to album.take(150),
        "durationMs" to durationMs.coerceIn(0L, 86_400_000L),
        "thumbnailUrl" to thumbnailUrl.take(500),
        "addedByUid" to addedByUid.take(128),
        "addedByName" to addedByName.take(60),
        "addedAtMs" to addedAtMs.coerceAtLeast(0L),
    )

    companion object {
        fun fromTrack(
            track: Track,
            addedByUid: String,
            addedByName: String,
            entryId: String,
            nowMs: Long = System.currentTimeMillis(),
        ): JamQueueTrack = JamQueueTrack(
            entryId = entryId,
            trackId = track.id.take(128),
            title = track.title.trim().take(200).ifBlank { "Untitled Track" },
            artist = track.artist.trim().take(150).ifBlank { "Unknown Artist" },
            album = track.album.trim().take(150),
            durationMs = track.durationMs.coerceIn(0L, 86_400_000L),
            thumbnailUrl = track.thumbnailUrl.orEmpty().trim().take(500),
            addedByUid = addedByUid.take(128),
            addedByName = addedByName.trim().take(60).ifBlank { "Friend" },
            addedAtMs = nowMs.coerceAtLeast(0L),
        )

        fun fromRawMap(raw: Map<String, Any?>): JamQueueTrack? {
            val trackId = (raw["trackId"] as? String)?.trim().orEmpty()
            if (trackId.isBlank()) return null
            val entryId = (raw["entryId"] as? String)?.trim().orEmpty().ifBlank { trackId }
            return JamQueueTrack(
                entryId = entryId,
                trackId = trackId,
                title = (raw["title"] as? String)?.trim().orEmpty().ifBlank { "Untitled Track" },
                artist = (raw["artist"] as? String)?.trim().orEmpty().ifBlank { "Unknown Artist" },
                album = (raw["album"] as? String)?.trim().orEmpty(),
                durationMs = (raw["durationMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                thumbnailUrl = (raw["thumbnailUrl"] as? String)?.trim().orEmpty(),
                addedByUid = (raw["addedByUid"] as? String)?.trim().orEmpty(),
                addedByName = (raw["addedByName"] as? String)?.trim().orEmpty().ifBlank { "Friend" },
                addedAtMs = (raw["addedAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class JamSession(
    @DocumentId val id: String = "",
    val roomCode: String = "",
    val name: String = "",
    val createdBy: String = "",
    val hostUid: String = "",
    val hostName: String = "",
    val active: Boolean = true,
    val guestsCanAdd: Boolean = true,
    val guestsCanControl: Boolean = false,
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberPhotos: Map<String, String> = emptyMap(),
    val invitedUids: List<String> = emptyList(),
    val kickedUids: List<String> = emptyList(),
    val currentTrackId: String = "",
    val currentTrackTitle: String = "",
    val currentTrackArtist: String = "",
    val currentTrackThumbnailUrl: String? = null,
    val currentTrackDurationMs: Long = 0L,
    val currentQueueIndex: Int = -1,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val playbackUpdatedAtMs: Long = 0L,
    val queue: List<Map<String, Any?>> = emptyList(),
    val lastReactionEmoji: String? = null,
    val lastReactionBy: String? = null,
    val lastReactionByUid: String? = null,
    val lastReactionAtMs: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun parsedQueue(): List<JamQueueTrack> =
        queue.mapNotNull { JamQueueTrack.fromRawMap(it) }

    fun isHost(uid: String?): Boolean = !uid.isNullOrBlank() && hostUid == uid

    fun canUserAddSongs(uid: String?): Boolean {
        if (uid.isNullOrBlank() || !memberUids.contains(uid)) return false
        return isHost(uid) || guestsCanAdd
    }

    fun canUserControlPlayback(uid: String?): Boolean {
        if (uid.isNullOrBlank() || !memberUids.contains(uid)) return false
        return isHost(uid) || guestsCanControl
    }

    fun memberDisplayName(uid: String): String =
        memberNames[uid]?.trim()?.takeIf { it.isNotBlank() }
            ?: if (uid == hostUid) hostName.ifBlank { "Host" } else "Friend"

    fun currentTrackAsDomain(): Track? {
        if (currentTrackId.isBlank()) return null
        return Track(
            id = currentTrackId,
            title = currentTrackTitle.ifBlank { "Untitled Track" },
            artist = currentTrackArtist.ifBlank { "Unknown Artist" },
            durationMs = currentTrackDurationMs.coerceAtLeast(0L),
            thumbnailUrl = currentTrackThumbnailUrl?.takeIf { it.isNotBlank() },
            isLocal = false,
        )
    }

    fun estimatedLivePositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        val base = positionMs.coerceAtLeast(0L)
        val estimated = if (playing && playbackUpdatedAtMs > 0L) {
            val elapsed = (nowMs - playbackUpdatedAtMs).coerceIn(0L, 120_000L)
            base + elapsed
        } else {
            base
        }
        return if (currentTrackDurationMs > 0L) {
            estimated.coerceIn(0L, currentTrackDurationMs)
        } else {
            estimated.coerceAtLeast(0L)
        }
    }
}

@Immutable
data class JamReactionBurst(
    val id: Long,
    val emoji: String,
    val senderName: String,
)

@Immutable
data class JamUiState(
    val activeSession: JamSession? = null,
    val availableFriendJams: List<JamSession> = emptyList(),
    val isCreating: Boolean = false,
    val isJoining: Boolean = false,
    val isUpdating: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val statusBanner: String? = null,
    val errorMessage: String? = null,
    val recentReactions: List<JamReactionBurst> = emptyList(),
)
