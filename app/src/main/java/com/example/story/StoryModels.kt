package com.example.story

import androidx.compose.runtime.Immutable
import com.example.domain.model.Track

enum class StoryStudioTab(val shortLabel: String) {
    ISRC("IG ISRC"),
    STYLE("Photo"),
    LYRICS("Lyrics"),
    CLIP("Trim"),
}

enum class StoryLyricAnimation(
    val displayName: String,
    val subtitle: String,
) {
    KARAOKE_GLOW("Karaoke Glow", "Word-by-word highlight"),
    KINETIC_SLIDE("Kinetic Slide", "Smooth lyric scroll"),
    TYPEWRITER("Typewriter", "Live typing reveal"),
    NEON_POP("Neon Pop", "Punchy bounce & glow"),
    MINIMAL_FADE("Editorial", "Clean cinematic fade"),
}

/**
 * Unified single-piece Instagram-style Music Stickers (artwork + title + artist together in ONE card).
 */
enum class StoryCardStyle(
    val displayName: String,
) {
    IG_DARK("IG Dark"),
    IG_LIGHT("IG White"),
    IG_ALBUM_CARD("IG Cover"),
    IG_GLASS_MINI("Glass Mini"),
}

enum class StoryExportMode(val label: String) {
    FULL_STORY("Full 9:16 Story"),
    CARD_AUDIO_ONLY("Card + Audio Only"),
}

enum class CardOnlyBackdrop(
    val label: String,
    val argb: Int,
) {
    PURE_BLACK("Pure Black", 0xFF000000.toInt()),
    SOFT_DARK("Studio Dark", 0xFF10131C.toInt()),
    GREEN_SCREEN("Green Screen", 0xFF00B140.toInt()),
}

/**
 * Instagram-inspired photo filters & lighting effects for Story background photos.
 */
enum class StoryPhotoEffect(
    val displayName: String,
    val previewAccentArgb: Int,
) {
    ORIGINAL("Normal", 0xFF94A3B8.toInt()),
    PARIS("Paris", 0xFFFBCFE8.toInt()),
    LOS_ANGELES("LA Sun", 0xFFFBBF24.toInt()),
    TOKYO("Tokyo", 0xFFE2E8F0.toInt()),
    RIO("Rio", 0xFFFB7185.toInt()),
    MELBOURNE("Melbourne", 0xFF7DD3FC.toInt()),
    VINTAGE_90S("90s Film", 0xFFD97706.toInt()),
    CINEMA("Cinema", 0xFF2DD4BF.toInt()),
    NEON("Neon", 0xFFE879F9.toInt()),
    DREAM_BLUR("Dream Blur", 0xFFA78BFA.toInt()),
}

enum class StoryBackdropTheme(
    val displayName: String,
    val startArgb: Int,
    val midArgb: Int,
    val endArgb: Int,
    val accentArgb: Int,
) {
    ALBUM_GLOW(
        displayName = "Album Glow",
        startArgb = 0xFF1F1638.toInt(),
        midArgb = 0xFF121024.toInt(),
        endArgb = 0xFF090A12.toInt(),
        accentArgb = 0xFFF43F5E.toInt(),
    ),
    MIDNIGHT_AURORA(
        displayName = "Aurora",
        startArgb = 0xFF0F1D3A.toInt(),
        midArgb = 0xFF1C1242.toInt(),
        endArgb = 0xFF090B16.toInt(),
        accentArgb = 0xFF38BDF8.toInt(),
    ),
    CRIMSON_PULSE(
        displayName = "Crimson",
        startArgb = 0xFF430C22.toInt(),
        midArgb = 0xFF210A1C.toInt(),
        endArgb = 0xFF0D0812.toInt(),
        accentArgb = 0xFFFB7185.toInt(),
    ),
    SUNSET_AMBER(
        displayName = "Sunset",
        startArgb = 0xFF4D1E16.toInt(),
        midArgb = 0xFF2D1227.toInt(),
        endArgb = 0xFF120B17.toInt(),
        accentArgb = 0xFFF59E0B.toInt(),
    ),
    EMERALD_VIBE(
        displayName = "Emerald",
        startArgb = 0xFF072E25.toInt(),
        midArgb = 0xFF0A1D21.toInt(),
        endArgb = 0xFF080D12.toInt(),
        accentArgb = 0xFF34D399.toInt(),
    ),
}

enum class StoryAiLanguage(val label: String, val promptDirective: String) {
    AUTO("Auto", "Match the song's natural language (Sinhala, Singlish, English, Tamil, or Hindi as appropriate for the title and artist)."),
    SINHALA("සිංහල", "Write the story lyric lines in expressive, poetic Sinhala Unicode script."),
    SINGLISH("Singlish", "Write the story lyric lines in natural, modern Sri Lankan Singlish (Sinhala in Latin letters) that looks great on Instagram/WhatsApp stories."),
    ENGLISH("English", "Write the story lyric lines in clean, modern poetic English."),
}

enum class StoryShareTarget {
    INSTAGRAM_STORY,
    WHATSAPP_STATUS,
    SAVE_GALLERY,
    MORE_SHARE,
}

@Immutable
data class StoryTimedLine(
    val offsetMs: Long,
    val text: String,
)

@Immutable
data class StoryTransform(
    val stickerX: Float = 0.50f,
    val stickerY: Float = 0.76f,
    val stickerScale: Float = 1.0f,
    val lyricsX: Float = 0.50f,
    val lyricsY: Float = 0.44f,
    val lyricsScale: Float = 1.0f,
    val photoScale: Float = 1.0f,
    val photoOffsetX: Float = 0.0f,
    val photoOffsetY: Float = 0.0f,
)

@Immutable
data class StoryStudioUiState(
    val isOpen: Boolean = false,
    val track: Track? = null,
    val initialTab: StoryStudioTab = StoryStudioTab.ISRC,
    val resolvedDurationMs: Long = 0L,
    val isResolvingDuration: Boolean = false,
    val clipStartMs: Long = 0L,
    val clipDurationSec: Int = 15,
    val customBackgroundUri: String? = null,
    val photoEffect: StoryPhotoEffect = StoryPhotoEffect.ORIGINAL,
    val photoEffectIntensity: Float = 0.85f,
    val exportMode: StoryExportMode = StoryExportMode.FULL_STORY,
    val cardOnlyBackdrop: CardOnlyBackdrop = CardOnlyBackdrop.PURE_BLACK,
    val backdropTheme: StoryBackdropTheme = StoryBackdropTheme.ALBUM_GLOW,
    val cardStyle: StoryCardStyle = StoryCardStyle.IG_DARK,
    val transform: StoryTransform = StoryTransform(),
    val showLyrics: Boolean = false,
    val lyricAnimation: StoryLyricAnimation = StoryLyricAnimation.KARAOKE_GLOW,
    val lyricLines: List<StoryTimedLine> = emptyList(),
    val lyricSyncOffsetMs: Long = 0L,
    val rawSyncedLyricsAvailable: Boolean = false,
    val lyricsSourceLabel: String = "",
    val isLoadingLyrics: Boolean = false,
    val isGeneratingAiLyrics: Boolean = false,
    val aiLanguage: StoryAiLanguage = StoryAiLanguage.AUTO,
    val aiErrorMessage: String? = null,
    val isPreviewPlayingAudio: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStageLabel: String = "",
    val exportErrorMessage: String? = null,
    val lastExportedFilePath: String? = null,
    val activeShareTarget: StoryShareTarget? = null,
    // Instagram ISRC Finder state
    val isrcQuery: String = "",
    val isrcResults: List<IsrcTrackResult> = emptyList(),
    val isSearchingIsrc: Boolean = false,
    val isrcErrorMessage: String? = null,
    val lastCopiedIsrc: String? = null,
) {
    val clipDurationMs: Long
        get() = clipDurationSec * 1000L

    /**
     * Always returns a usable song duration so the Clip Trimmer slider is NEVER locked at 0:00
     * even when a Search/Home track hasn't reported its exact duration yet.
     */
    val effectiveDurationMs: Long
        get() = resolvedDurationMs.takeIf { it > 0L }
            ?: track?.durationMs?.takeIf { it > 0L }
            ?: 210_000L

    val hasExactDuration: Boolean
        get() = (resolvedDurationMs > 0L) || ((track?.durationMs ?: 0L) > 0L)

    val maxClipStartMs: Long
        get() {
            val total = effectiveDurationMs
            return if (total > clipDurationMs) total - clipDurationMs else 0L
        }
}
