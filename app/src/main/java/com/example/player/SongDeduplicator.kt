package com.example.player

import com.example.domain.model.Track
import java.text.Normalizer
import java.util.Locale

/**
 * Smart title & metadata similarity detector that identifies when two YouTube tracks
 * represent the **same song uploaded by different channels** (e.g., Official Video vs.
 * Lyrics Video vs. Official Audio vs. Slowed + Reverb vs. Cover vs. Fan Re-upload),
 * while allowing genuinely different songs by the same artist.
 *
 * Fully Unicode-aware (supports Latin, Sinhala, Tamil, Hindi/Devanagari, etc.).
 */
object SongDeduplicator {

    // Escape both `]` and `}` explicitly because Android's ICU regex engine throws
    // PatternSyntaxException on unescaped literal `}` / `]` (unlike OpenJDK's JVM regex engine).
    private val BRACKET_CONTENT_REGEX = Regex("""(\([^)]*\)|\[[^\]]*\]|\{[^\}]*\}|【[^】]*】|《[^》]*》)""")
    private val SEGMENT_SPLIT_REGEX = Regex("""\s*(?:\||｜|—|–|//|•|~|:|\s+-\s+)\s*""")
    // Include \p{M} (Unicode combining marks) so Sinhala/Tamil/Devanagari vowel signs stay attached to letters.
    private val WORD_REGEX = Regex("""[\p{L}\p{M}\p{N}]+""")
    private val YEAR_REGEX = Regex("""^(19|20)\d{2}$""")

    private val NOISE_WORDS = setOf(
        "official", "video", "music", "audio", "lyric", "lyrics", "song", "songs",
        "full", "hd", "uhd", "4k", "8k", "mv", "m", "v", "new", "latest", "trending",
        "viral", "hit", "hits", "best", "top", "super", "original", "version", "ver",
        "remix", "cover", "live", "acoustic", "unplugged", "slowed", "reverb", "sped",
        "up", "nightcore", "lofi", "lo", "fi", "chill", "bass", "boosted", "8d",
        "status", "whatsapp", "tiktok", "tik", "tok", "shorts", "short", "reel", "reels",
        "teaser", "trailer", "promo", "clip", "scene", "ost", "soundtrack", "theme",
        "karaoke", "instrumental", "mashup", "medley", "mix", "dj", "edit", "ringtone",
        "feat", "ft", "featuring", "prod", "by", "x", "vs", "with", "and", "the",
        "topic", "vevo", "records", "record", "entertainment", "studio", "studios",
        "tv", "channel", "media", "production", "productions", "films", "pictures",
        "mp3", "mp4", "hq", "high", "quality", "sinhala", "tamil", "hindi", "english",
        "bollywood", "kollywood", "sri", "lanka", "srilanka", "sl", "indian", "punjabi",
        "subscribe", "free", "download", "watch", "listen", "album", "single", "ep",
        "track", "release", "released", "visualizer", "visualiser", "performance",
        "session", "sessions", "concert", "stage", "show", "episode",
    )

    private val GENERIC_SINGLE_WORDS = setOf(
        "love", "life", "time", "night", "baby", "heart", "dream", "dreams",
        "home", "fire", "rain", "star", "stars", "world", "mind", "soul",
        "eyes", "stay", "away", "alone", "again", "back", "down", "more",
        "never", "always", "forever", "tonight", "today", "tomorrow", "hello",
        "sorry", "please", "dance", "party", "happy", "broken", "angel",
    )

    private data class SongFingerprint(
        val id: String,
        val fullTokens: List<String>,
        val coreTitleTokens: List<String>,
        val coreTitleSet: Set<String>,
        val coreTitleJoined: String,
        val segments: List<List<String>>,
        val artistTokens: Set<String>,
        val rawHasRemixOrCoverHint: Boolean,
    )

    /**
     * Filters [candidates] to remove any track that duplicates a track in [existing]
     * OR duplicates an earlier track in [candidates] itself.
     */
    fun filterUniqueCandidates(
        candidates: List<Track>,
        existing: Collection<Track>,
    ): List<Track> {
        if (candidates.isEmpty()) return emptyList()
        val seenFingerprints = existing.map { fingerprint(it) }.toMutableList()
        val unique = ArrayList<Track>(candidates.size)
        for (candidate in candidates) {
            val fp = fingerprint(candidate)
            if (seenFingerprints.none { isSameSong(it, fp) }) {
                unique += candidate
                seenFingerprints += fp
            }
        }
        return unique
    }

    /**
     * Returns true if [candidate] represents the same song as any track in [existing].
     */
    fun isDuplicateOfAny(candidate: Track, existing: Collection<Track>): Boolean {
        if (existing.isEmpty()) return false
        val fp = fingerprint(candidate)
        return existing.any { isSameSong(fingerprint(it), fp) }
    }

    /**
     * Returns true if [a] and [b] are very likely the same song (even if uploaded
     * by different YouTube channels with different video IDs or decorative suffixes).
     */
    fun isSameSong(a: Track, b: Track): Boolean {
        if (a.id.isNotBlank() && a.id == b.id) return true
        return isSameSong(fingerprint(a), fingerprint(b))
    }

    private fun isSameSong(a: SongFingerprint, b: SongFingerprint): Boolean {
        if (a.id.isNotBlank() && a.id == b.id) return true

        // 1. Exact match on cleaned core song title (with artist & noise stripped)
        if (a.coreTitleJoined.isNotBlank() && a.coreTitleJoined == b.coreTitleJoined) {
            return true
        }

        // 2. Compare cleaned core token sets
        val setA = a.coreTitleSet
        val setB = b.coreTitleSet
        if (setA.isNotEmpty() && setB.isNotEmpty()) {
            val intersectionCount = setA.count { it in setB }
            if (intersectionCount > 0) {
                val minSize = minOf(setA.size, setB.size)
                val maxSize = maxOf(setA.size, setB.size)
                val containment = intersectionCount.toDouble() / minSize
                val dice = (2.0 * intersectionCount) / (setA.size + setB.size)

                // Strong Dice similarity catches minor typos / extra descriptor words
                if (dice >= 0.72 && (intersectionCount >= 2 || isDistinctiveSingleMatch(setA, setB))) {
                    return true
                }

                // High containment when the shorter core title is genuinely descriptive
                // (e.g. "Sanda Mithuri" inside "Sanda Mithuri Kasun Kalhara")
                val shorterSet = if (setA.size <= setB.size) setA else setB
                val shorterJoined = shorterSet.joinToString(" ")
                val shorterIsDescriptive =
                    shorterSet.size >= 2 ||
                        (shorterSet.size == 1 && shorterJoined.length >= 6 && shorterJoined !in GENERIC_SINGLE_WORDS)

                if (containment >= 0.99 && shorterIsDescriptive) {
                    // Guard against "Same Artist Prefix in Title" false positives when artist wasn't in the artist field:
                    // e.g. "Kasun Kalhara - Sanda Mithuri" vs "Kasun Kalhara - Mal Mitak"
                    if (!looksLikeDifferentSongBySameArtistInTitle(a, b, setA, setB)) {
                        return true
                    }
                }

                // Fuzzy containment for longer titles (e.g., 3 of 4 words match)
                if (minSize >= 3 && containment >= 0.75 && maxSize <= minSize + 3) {
                    if (!looksLikeDifferentSongBySameArtistInTitle(a, b, setA, setB)) {
                        return true
                    }
                }
            }
        }

        // 3. Segment-to-segment exact/high-overlap match:
        // Catches "Artist - Song Title | Official Video" vs "Song Title (Lyrics) - Fan Channel"
        if (a.segments.isNotEmpty() && b.segments.isNotEmpty()) {
            for ((idxA, segA) in a.segments.withIndex()) {
                val segASet = segA.toSet()
                if (segASet.isEmpty()) continue
                for ((idxB, segB) in b.segments.withIndex()) {
                    val segBSet = segB.toSet()
                    if (segBSet.isEmpty()) continue

                    val overlap = segASet.count { it in segBSet }
                    val minSeg = minOf(segASet.size, segBSet.size)
                    val segDice = (2.0 * overlap) / (segASet.size + segBSet.size)

                    val segIsDistinctive =
                        overlap >= 2 ||
                            (overlap == 1 && segASet.first().length >= 6 && segASet.first() !in GENERIC_SINGLE_WORDS)

                    if (segDice >= 0.85 && segIsDistinctive) {
                        // Make sure we didn't merely match an artist-only segment in both titles
                        // while the actual song title segments are totally different.
                        val bothMultiSegment = a.segments.size >= 2 && b.segments.size >= 2
                        if (bothMultiSegment) {
                            val matchesKnownArtist =
                                segASet.all { it in a.artistTokens } || segBSet.all { it in b.artistTokens }
                            if (matchesKnownArtist) continue

                            // If BOTH titles have 2+ segments and ONLY the same positional prefix matched
                            // while the remaining segments share ZERO words, check if it's "Artist - Song1" vs "Artist - Song2"
                            val otherA = a.segments.filterIndexed { i, _ -> i != idxA }.flatten().toSet()
                            val otherB = b.segments.filterIndexed { i, _ -> i != idxB }.flatten().toSet()
                            val otherOverlap = otherA.count { it in otherB }
                            if (otherA.isNotEmpty() && otherB.isNotEmpty() && otherOverlap == 0) {
                                // If neither track has remix/cover hint AND the matched segment is short (<= 2 words)
                                // at position 0, treat it cautiously as same artist with different songs.
                                if (idxA == 0 && idxB == 0 && minSeg <= 2 && !a.rawHasRemixOrCoverHint && !b.rawHasRemixOrCoverHint) {
                                    continue
                                }
                            }
                        }
                        return true
                    }
                }
            }
        }

        // 4. Compact string containment for squished/hyphenated titles (e.g., "SandaMithuri" vs "Sanda Mithuri")
        val compactA = a.coreTitleTokens.joinToString("")
        val compactB = b.coreTitleTokens.joinToString("")
        if (compactA.length >= 7 && compactB.length >= 7) {
            if (compactA == compactB) return true
            val shorter = if (compactA.length <= compactB.length) compactA else compactB
            val longer = if (compactA.length <= compactB.length) compactB else compactA
            if (shorter.length >= 8 && longer.contains(shorter) && shorter.length.toDouble() / longer.length >= 0.55) {
                if (!looksLikeDifferentSongBySameArtistInTitle(a, b, setA, setB)) {
                    return true
                }
            }
        }

        return false
    }

    private fun isDistinctiveSingleMatch(setA: Set<String>, setB: Set<String>): Boolean {
        val shared = setA.intersect(setB)
        if (shared.size != 1) return false
        val word = shared.first()
        return word.length >= 6 && word !in GENERIC_SINGLE_WORDS
    }

    private fun looksLikeDifferentSongBySameArtistInTitle(
        a: SongFingerprint,
        b: SongFingerprint,
        setA: Set<String>,
        setB: Set<String>,
    ): Boolean {
        if (a.segments.size < 2 || b.segments.size < 2) return false
        val firstA = a.segments[0].toSet()
        val firstB = b.segments[0].toSet()
        val restA = a.segments.drop(1).flatten().toSet()
        val restB = b.segments.drop(1).flatten().toSet()
        // If segment 0 is identical (likely artist name) AND the remaining segments have zero overlap
        if (firstA.isNotEmpty() && firstA == firstB && restA.isNotEmpty() && restB.isNotEmpty()) {
            if (restA.none { it in restB }) {
                return true
            }
        }
        // Also if all shared words are solely from one track's artist tokens
        val shared = setA.intersect(setB)
        if (shared.isNotEmpty() && (shared.all { it in a.artistTokens } || shared.all { it in b.artistTokens })) {
            return true
        }
        return false
    }

    private fun fingerprint(track: Track): SongFingerprint {
        val normalizedRawTitle = normalizeUnicode(track.title)
        val rawLower = normalizedRawTitle.lowercase(Locale.ROOT)
        val hasRemixOrCoverHint =
            rawLower.contains("cover") ||
                rawLower.contains("remix") ||
                rawLower.contains("slowed") ||
                rawLower.contains("reverb") ||
                rawLower.contains("lyric") ||
                rawLower.contains("audio") ||
                rawLower.contains("video") ||
                rawLower.contains("live") ||
                rawLower.contains("acoustic") ||
                rawLower.contains("unplugged") ||
                rawLower.contains("lofi") ||
                rawLower.contains("karaoke")

        val artistTokens = tokenizeMeaningful(normalizeUnicode(track.artist), dropNoise = true).toSet()

        // Strip bracketed annotations first: (Official Video), [Lyrics], [Slowed + Reverb], etc.
        val withoutBrackets = BRACKET_CONTENT_REGEX.replace(normalizedRawTitle, " ").trim()
        val titleBase = withoutBrackets.ifBlank { normalizedRawTitle }

        // Split into meaningful segments along |, -, —, –, //, :
        val rawSegments = titleBase
            .split(SEGMENT_SPLIT_REGEX)
            .map { seg -> tokenizeMeaningful(seg, dropNoise = true) }
            .filter { it.isNotEmpty() }

        // Remove segments that consist purely of the artist/channel name (if other song-title segments remain)
        val nonArtistSegments = rawSegments.filterNot { seg ->
            artistTokens.isNotEmpty() && seg.all { it in artistTokens }
        }
        val effectiveSegments = if (nonArtistSegments.isNotEmpty()) nonArtistSegments else rawSegments

        val fullTokens = tokenizeMeaningful(titleBase, dropNoise = true)

        // Strip known artist tokens from core title tokens (only if song tokens remain)
        val strippedArtistCore = effectiveSegments
            .flatten()
            .filterNot { it in artistTokens }
        val coreTokens = when {
            strippedArtistCore.isNotEmpty() -> strippedArtistCore
            effectiveSegments.isNotEmpty() -> effectiveSegments.flatten()
            fullTokens.isNotEmpty() -> fullTokens
            else -> tokenizeMeaningful(normalizedRawTitle, dropNoise = false)
        }

        return SongFingerprint(
            id = track.id,
            fullTokens = fullTokens,
            coreTitleTokens = coreTokens,
            coreTitleSet = coreTokens.toSet(),
            coreTitleJoined = coreTokens.joinToString(" "),
            segments = effectiveSegments,
            artistTokens = artistTokens,
            rawHasRemixOrCoverHint = hasRemixOrCoverHint,
        )
    }

    private fun normalizeUnicode(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        return Normalizer.normalize(trimmed, Normalizer.Form.NFC)
    }

    private fun tokenizeMeaningful(input: String, dropNoise: Boolean): List<String> {
        if (input.isBlank()) return emptyList()
        val lower = input.lowercase(Locale.ROOT)
        return WORD_REGEX.findAll(lower)
            .map { it.value }
            .filter { token ->
                if (token.isBlank()) return@filter false
                if (!dropNoise) return@filter true
                if (token.length == 1 && token[0] in 'a'..'z') return@filter false
                if (YEAR_REGEX.matches(token)) return@filter false
                token !in NOISE_WORDS
            }
            .toList()
    }
}
