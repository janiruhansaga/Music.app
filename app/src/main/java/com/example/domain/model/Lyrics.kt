package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Synced(
        val lines: List<LyricLine>,
        val source: String = "LRCLIB",
    ) : LyricsState
    data class Plain(
        val text: String,
        val source: String = "LRCLIB",
    ) : LyricsState
    data class NotFound(val reason: String = "No lyrics found") : LyricsState
}
