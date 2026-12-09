package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.domain.model.Track

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val isLocal: Boolean = false,
    val localUri: String? = null,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
) {
    fun toDomain(): Track = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isLocal = isLocal,
        localUri = localUri,
        isFavorite = isFavorite,
        isDownloaded = isDownloaded,
    )

    companion object {
        fun fromDomain(track: Track): SongEntity = SongEntity(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            thumbnailUrl = track.thumbnailUrl,
            isLocal = track.isLocal,
            localUri = track.localUri,
            isFavorite = track.isFavorite,
            isDownloaded = track.isDownloaded,
        )
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val playlistId: Long = 0L,
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val isPublic: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["playlistId"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId"), Index("songId")],
)
data class PlaylistSongCrossRef(
    val playlistId: Long,
    val songId: String,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
)

data class PlaylistWithSongs(
    @Embedded val playlist: PlaylistEntity,
    @Relation(
        parentColumn = "playlistId",
        entityColumn = "id",
        associateBy = Junction(
            value = PlaylistSongCrossRef::class,
            parentColumn = "playlistId",
            entityColumn = "songId",
        ),
    )
    val songs: List<SongEntity>,
)

@Entity(
    tableName = "play_history",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("songId"), Index("playedAt")],
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val historyId: Long = 0L,
    val songId: String,
    val playedAt: Long = System.currentTimeMillis(),
)

data class HistoryWithSong(
    @Embedded val history: PlayHistoryEntity,
    @Relation(
        parentColumn = "songId",
        entityColumn = "id",
    )
    val song: SongEntity,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "listening_sessions",
    indices = [Index("playedAt"), Index("songId")],
)
data class ListeningSessionEntity(
    @PrimaryKey(autoGenerate = true) val sessionId: Long = 0L,
    val songId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val listenedMs: Long,
    val playedAt: Long = System.currentTimeMillis(),
)
