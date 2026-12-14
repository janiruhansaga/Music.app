package com.example.domain.model

import androidx.compose.runtime.Immutable

enum class VibeCategory(
    val id: String,
    val title: String,
    val shortBadge: String,
    val subtitle: String,
    val discoveryQuery: String,
    val accentStartArgb: Long,
    val accentEndArgb: Long,
) {
    CURRENT_VIBE(
        id = "vibe_current",
        title = "Your Current Vibe",
        shortBadge = "LIVE VIBE",
        subtitle = "Auto-mixed around what you're listening to right now",
        discoveryQuery = "trending songs mix",
        accentStartArgb = 0xFF7C3AED,
        accentEndArgb = 0xFFEC4899,
    ),
    SINHALA_ISLAND(
        id = "vibe_sinhala",
        title = "Sinhala & Island Vibes",
        shortBadge = "SINHALA MIX",
        subtitle = "Your Sri Lankan & local favorites blended together",
        discoveryQuery = "sinhala new hit songs",
        accentStartArgb = 0xFFEA580C,
        accentEndArgb = 0xFFE11D48,
    ),
    HYPE_RAP_PHONK(
        id = "vibe_hype_rap",
        title = "Hype, Rap & Phonk",
        shortBadge = "HIGH ENERGY",
        subtitle = "Hard beats, rap & drift energy you keep replaying",
        discoveryQuery = "best phonk rap bass hits",
        accentStartArgb = 0xFFDC2626,
        accentEndArgb = 0xFF7C2D12,
    ),
    CHILL_LATE_NIGHT(
        id = "vibe_chill_night",
        title = "Late Night & Chill",
        shortBadge = "CHILL VIBE",
        subtitle = "Mellow, slowed & midnight songs from your history",
        discoveryQuery = "late night chill slowed reverb songs",
        accentStartArgb = 0xFF0284C7,
        accentEndArgb = 0xFF4338CA,
    ),
    ROMANTIC_FEELS(
        id = "vibe_romantic",
        title = "Romantic & Feels",
        shortBadge = "FEELS MIX",
        subtitle = "Emotional melodies & love songs you've played before",
        discoveryQuery = "romantic melody acoustic love songs",
        accentStartArgb = 0xFFDB2777,
        accentEndArgb = 0xFF9333EA,
    ),
    PARTY_UPBEAT(
        id = "vibe_party",
        title = "Party & Dance Energy",
        shortBadge = "UPBEAT MIX",
        subtitle = "Remixes, pop & upbeat bangers in your rotation",
        discoveryQuery = "upbeat dance remix party hits",
        accentStartArgb = 0xFF059669,
        accentEndArgb = 0xFF0891B2,
    ),
    CLASSIC_NOSTALGIA(
        id = "vibe_classic",
        title = "Classic & Timeless",
        shortBadge = "THROWBACK",
        subtitle = "Unplugged, evergreen & throwback favorites",
        discoveryQuery = "evergreen classic acoustic hits",
        accentStartArgb = 0xFFD97706,
        accentEndArgb = 0xFF92400E,
    ),
}

@Immutable
data class VibeTrackItem(
    val track: Track,
    val isPreviouslyHeard: Boolean,
    val playCount: Int = 0,
)

@Immutable
data class AutoVibePlaylist(
    val id: String,
    val category: VibeCategory,
    val title: String,
    val subtitle: String,
    val tracks: List<VibeTrackItem>,
    val previouslyHeardCount: Int,
    val seedArtistOrTrack: String? = null,
    val discoveryQuery: String = category.discoveryQuery,
) {
    val domainTracks: List<Track>
        get() = tracks.map { it.track }

    val coverArtUrls: List<String>
        get() = tracks
            .mapNotNull { it.track.thumbnailUrl?.takeIf { url -> url.isNotBlank() } }
            .distinct()
            .take(4)
}
