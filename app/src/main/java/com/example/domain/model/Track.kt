package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val isLocal: Boolean = false,
    val localUri: String? = null,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
) {
    /**
     * Playback URI passed to Media3. Online tracks use the custom `jhmusic://yt/{videoId}` scheme
     * which [com.example.player.JHMusicDataSourceFactory] resolves transparently via NewPipe Extractor
     * while preserving a stable cache key for [androidx.media3.datasource.cache.SimpleCache].
     */
    val playbackUri: String
        get() = if (isLocal && !localUri.isNullOrBlank()) {
            localUri
        } else {
            "$YT_SCHEME_PREFIX$id"
        }

    companion object {
        const val YT_SCHEME_PREFIX = "jhmusic://yt/"
    }
}

enum class SearchFilter(val label: String, val ytMusicParams: String) {
    ALL("All", ""),
    SONGS("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    VIDEOS("Videos", "EgWKAQIQAWoKEAkQBRAKEAMQBA%3D%3D"),
    LATEST("Latest", ""),
    LYRICS("Lyrics", ""),
    ALBUMS("Albums", "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"),
}

@Immutable
data class HomeSection(
    val title: String,
    val subtitle: String = "",
    val tracks: List<Track>,
)

@Immutable
data class ArtistItem(
    val browseId: String = "",
    val name: String,
    val subscribers: String = "",
    val thumbnailUrl: String? = null,
)

@Immutable
data class ArtistDetail(
    val artist: ArtistItem,
    val description: String = "",
    val bannerUrl: String? = null,
    val topSongs: List<Track> = emptyList(),
    val latestSongs: List<Track> = emptyList(),
    val allSongs: List<Track> = emptyList(),
)

@Immutable
data class StreamAudioResult(
    val videoId: String,
    val audioUrl: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val contentLength: Long,
    val expiresAtMs: Long,
    val userAgent: String? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val sourceLabel: String = "",
    val usePostMethod: Boolean = true,
)

@Immutable
data class StreamVideoResult(
    val videoId: String,
    val videoUrl: String,
    val mimeType: String,
    val qualityLabel: String = "",
    val height: Int = 720,
    val width: Int = 1280,
    val expiresAtMs: Long,
    val userAgent: String? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val sourceLabel: String = "",
    val usePostMethod: Boolean = true,
)
