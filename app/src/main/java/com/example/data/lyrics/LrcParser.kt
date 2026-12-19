package com.example.data.lyrics

import com.example.domain.model.LyricLine

/**
 * Full-featured `.lrc` parser supporting:
 * - Standard `[mm:ss.xx]` and millisecond `[mm:ss.xxx]` timestamps
 * - Multi-timestamp lines (e.g. `[00:15.20][01:24.50]Chorus line`)
 * - Full UTF-8 scripts (Sinhala, Tamil, Hindi, English, etc.)
 * - Fast binary search for the currently active lyric line index
 */
object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val METADATA_TAG_REGEX = Regex("""^\[(ar|ti|al|by|offset|re|ve|length):.*\]$""", RegexOption.IGNORE_CASE)

    fun parse(lrcContent: String): List<LyricLine> {
        if (lrcContent.isBlank()) return emptyList()

        val result = mutableListOf<LyricLine>()
        var offsetMs = 0L

        lrcContent.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("[offset:", ignoreCase = true) && line.endsWith("]")) {
                offsetMs = line.substringAfter(":").substringBefore("]").trim().toLongOrNull() ?: 0L
                return@forEach
            }
            if (METADATA_TAG_REGEX.matches(line)) return@forEach

            val matches = TIMESTAMP_REGEX.findAll(line).toList()
            if (matches.isEmpty()) return@forEach

            val lyricText = line.replace(TIMESTAMP_REGEX, "").trim()
            if (lyricText.isEmpty()) return@forEach

            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fractionStr = match.groupValues[3]
                val millis = when (fractionStr.length) {
                    0 -> 0L
                    1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                    else -> fractionStr.take(3).toLongOrNull() ?: 0L
                }
                val timestampMs = ((minutes * 60L + seconds) * 1000L + millis + offsetMs)
                    .coerceAtLeast(0L)
                result += LyricLine(timestampMs = timestampMs, text = lyricText)
            }
        }

        return result.sortedBy { it.timestampMs }
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.lastIndex
        var activeIndex = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= positionMs + 150L) {
                activeIndex = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return activeIndex
    }
}
