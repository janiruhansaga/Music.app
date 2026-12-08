package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

@Immutable
data class LyricsCandidate(
    val id: String,
    val trackName: String,
    val artistName: String,
    val albumName: String = "",
    val durationSec: Int? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val source: String = "LRCLIB",
) {
    val isSynced: Boolean
        get() = !syncedLyrics.isNullOrBlank()

    val previewText: String
        get() = (syncedLyrics ?: plainLyrics)
            .orEmpty()
            .replace(Regex("""\[\d{1,2}:\d{2}(?:\.\d{1,3})?\]\s*"""), "")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString(" • ")
}

sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Synced(
        val lines: List<LyricLine>,
        val source: String = "LRCLIB",
        val rawText: String = "",
    ) : LyricsState
    data class Plain(
        val text: String,
        val source: String = "LRCLIB",
    ) : LyricsState
    data class NotFound(val reason: String = "No lyrics found") : LyricsState
}
