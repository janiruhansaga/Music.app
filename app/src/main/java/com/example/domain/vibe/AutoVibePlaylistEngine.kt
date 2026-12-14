package com.example.domain.vibe

import com.example.data.local.ListeningSessionEntity
import com.example.domain.model.AutoVibePlaylist
import com.example.domain.model.Track
import com.example.domain.model.VibeCategory
import com.example.domain.model.VibeTrackItem
import java.util.Calendar
import java.util.Locale

/**
 * Deterministic, instant on-device Vibe Mix Engine.
 *
 * Groups the songs a user listens to (history, favorites, downloads, and play sessions)
 * into auto-generated Vibe Playlists where each playlist includes songs of that same vibe
 * that the user has previously listened to, optionally blended with fresh matching tracks.
 */
object AutoVibePlaylistEngine {

    private val sinhalaUnicodeRegex = Regex("""[\u0D80-\u0DFF]""")

    private val sinhalaKeywords = listOf(
        "sinhala", "baila", "bailatronic", "lanka", "sri lanka", "colombo", "kandy",
        "hasalaka", "sheela", "rastha", "yohani", "dinesh", "gamage", "umaria",
        "bathiya", "santhush", "bns", "kasun", "kalhara", "chamara", "shihan",
        "ridma", "kaveesha", "supun", "perera", "sajitha", "mihiran", "ravi",
        "royster", "costa", "smokio", "drill team", "manike", "nadagam", "kawi",
        "oba", "mage", "adare", "aadare", "sitha", "hitha", "sanda", "raya",
        "dawasak", "mathaka", "heena", "mal ", "hiru", "derana", "charitha",
        "attalage", "yaka crew", "wasthi", "centigradz", "iraj", "pasan",
        "kaizer", "kaiz", "master d", "daddy", "wayo", "infinity", "flashback",
    )

    private val hypeRapPhonkKeywords = listOf(
        "phonk", "rap", "hip hop", "hip-hop", "drill", "trap", "bass", "gym",
        "workout", "sigma", "drift", "freestyle", "cypher", "gangster", "rage",
        "suicideboys", "eminem", "kendrick", "drake", "travis scott", "metro boomin",
        "central cee", "21 savage", "future", "playboi", "xxxtentacion", "juice wrld",
        "pop smoke", "lil ", "young ", "kanye", "yeat", "carti", "nf ", "tupac",
        "2pac", "snoop", "nas ", "j cole", "rastha", "darkphonk", "hardstyle",
        "brazilian", "funk", "montagem", "krush",
    )

    private val chillLateNightKeywords = listOf(
        "lofi", "lo-fi", "chill", "slowed", "reverb", "midnight", "night", "rain",
        "ambient", "sleep", "study", "calm", "soft", "piano", "instrumental",
        "mellow", "dream", "dreamy", "vibe", "indie", "acoustic", "late night",
        "lana del rey", "billie eilish", "joji", "the weeknd", "weeknd",
        "frank ocean", "cigarettes after sex", "cas ", "d4vd", "keshi", "laufey",
        "sza", "daniel caesar", "giveon", "mac demarco", "tame impala", "arctic",
    )

    private val romanticFeelsKeywords = listOf(
        "love", "heart", "romantic", "romance", "sad", "broken", "miss you",
        "forever", "baby", "darling", "kiss", "cry", "tears", "alone", "feel",
        "adare", "aadare", "premaya", "hitha", "sitha", "mathaka",
        "aashiqui", "tum ", "dil ", "pyaar", "ishq", "tera", "meri", "mere",
        "arijit", "atif", "darshan", "shreya", "jubin", "armann", "vishal",
        "ed sheeran", "john legend", "bruno mars", "taylor swift", "adele",
        "lewis capaldi", "sam smith", "shawn mendes", "charlie puth", "ballad",
        "melody", "duet",
    )

    private val partyUpbeatKeywords = listOf(
        "remix", "dj ", "club", "dance", "edm", "house", "techno", "party",
        "festival", "mashup", "nonstop", "non-stop", "baila", "beat", "pop",
        "upbeat", "summer", "vibes", "dua lipa", "calvin harris", "avicii",
        "martin garrix", "david guetta", "marshmello", "alan walker", "kygo",
        "bad bunny", "pitbull", "shakira", "rihanna", "lady gaga", "katy perry",
        "doja cat", "sabrina", "ariana", "justin bieber", "chainsmokers",
    )

    private val classicNostalgiaKeywords = listOf(
        "classic", "90s", "80s", "70s", "old", "retro", "unplugged", "evergreen",
        "nostalgia", "golden", "tribute", "symphony", "acoustic session", "live at",
        "queen", "beatles", "pink floyd", "michael jackson", "nirvana", "oasis",
        "coldplay", "linkin park", "backstreet", "westlife", "cyprian", "milton",
        "jothipala", "amaradeva", "victor rathnayake", "clarence", "gypsies",
        "gunadasa", "kapuge", "nanda malini", "sunil edirisinghe", "rookantha",
    )

    fun buildVibePlaylists(
        history: List<Track>,
        favorites: List<Track>,
        downloads: List<Track>,
        sessions: List<ListeningSessionEntity>,
        currentTrack: Track?,
        similarTracks: List<Track>,
        extraFreshByVibeId: Map<String, List<Track>> = emptyMap(),
    ): List<AutoVibePlaylist> {
        // 1. Build play-count & late-night statistics per song from listening sessions
        val playCountById = HashMap<String, Int>()
        val lateNightPlaysById = HashMap<String, Int>()
        val cal = Calendar.getInstance()
        sessions.forEach { session ->
            playCountById[session.songId] = (playCountById[session.songId] ?: 0) + 1
            cal.timeInMillis = session.playedAt
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour >= 21 || hour <= 4) {
                lateNightPlaysById[session.songId] = (lateNightPlaysById[session.songId] ?: 0) + 1
            }
        }

        // 2. Collect all distinct tracks the user has actually listened to / saved (most recent first)
        val heardTracksMap = LinkedHashMap<String, Track>()
        if (currentTrack != null) heardTracksMap[currentTrack.id] = currentTrack
        history.forEach { heardTracksMap.putIfAbsent(it.id, it) }
        favorites.forEach { heardTracksMap.putIfAbsent(it.id, it) }
        downloads.forEach { heardTracksMap.putIfAbsent(it.id, it) }

        val allHeardTracks = heardTracksMap.values.toList()
        if (allHeardTracks.isEmpty()) return emptyList()

        // 3. Score every previously heard track across vibe archetypes
        val categoryBuckets = LinkedHashMap<VibeCategory, MutableList<Pair<Track, Int>>>()
        val trackPrimaryVibe = HashMap<String, VibeCategory>()

        allHeardTracks.forEachIndexed { recencyIdx, track ->
            val scores = scoreTrackVibes(
                track = track,
                lateNightPlays = lateNightPlaysById[track.id] ?: 0,
            )
            val bestEntry = scores.maxByOrNull { it.value }
            val primaryVibe = if (bestEntry != null && bestEntry.value > 0) {
                bestEntry.key
            } else {
                // Fallback bucket using listening-time / recency
                if ((lateNightPlaysById[track.id] ?: 0) > 0) {
                    VibeCategory.CHILL_LATE_NIGHT
                } else {
                    VibeCategory.PARTY_UPBEAT
                }
            }
            trackPrimaryVibe[track.id] = primaryVibe

            val recencyBonus = (30 - recencyIdx).coerceAtLeast(0)
            val repeatBonus = ((playCountById[track.id] ?: 1) * 8).coerceAtMost(40)

            // Add track to every matching vibe where it has a strong signal (or its primary vibe)
            scores.forEach { (category, signal) ->
                if (signal >= 2 || category == primaryVibe) {
                    categoryBuckets
                        .getOrPut(category) { mutableListOf() }
                        .add(track to (signal * 25 + repeatBonus + recencyBonus))
                }
            }
        }

        val playlists = mutableListOf<AutoVibePlaylist>()

        // 4. Always build a live "Your Current Vibe" mix anchored on the active/latest song!
        val anchorTrack = currentTrack ?: allHeardTracks.first()
        val anchorVibe = trackPrimaryVibe[anchorTrack.id] ?: VibeCategory.CHILL_LATE_NIGHT
        val anchorArtistTokens = extractArtistTokens(anchorTrack.artist)

        val sameVibeHeard = allHeardTracks
            .filter { candidate ->
                candidate.id == anchorTrack.id ||
                    trackPrimaryVibe[candidate.id] == anchorVibe ||
                    sharesArtistToken(candidate.artist, anchorArtistTokens)
            }
            .sortedByDescending { candidate ->
                val isAnchor = if (candidate.id == anchorTrack.id) 200 else 0
                val sameArtist = if (sharesArtistToken(candidate.artist, anchorArtistTokens)) 80 else 0
                val plays = (playCountById[candidate.id] ?: 1) * 10
                isAnchor + sameArtist + plays
            }

        val currentExtra = extraFreshByVibeId[VibeCategory.CURRENT_VIBE.id].orEmpty()
        val combinedCurrent = mergeHeardAndFresh(
            heardTracks = sameVibeHeard.take(15),
            freshTracks = (similarTracks + currentExtra).take(12),
            heardIds = heardTracksMap.keys,
            playCountById = playCountById,
        )
        if (combinedCurrent.isNotEmpty()) {
            val heardCount = combinedCurrent.count { it.isPreviouslyHeard }
            val cleanArtist = primaryArtistName(anchorTrack.artist)
            val vibeTitle = "${anchorVibe.title.substringBefore(" &")} Radio"
                .takeIf { anchorVibe != VibeCategory.CURRENT_VIBE }
                ?: VibeCategory.CURRENT_VIBE.title
            playlists += AutoVibePlaylist(
                id = VibeCategory.CURRENT_VIBE.id,
                category = VibeCategory.CURRENT_VIBE,
                title = "Your Current Vibe",
                subtitle = if (cleanArtist.isNotBlank()) {
                    "Inspired by ${anchorTrack.title} • $heardCount songs you've heard"
                } else {
                    "$heardCount songs from your listening vibe"
                },
                tracks = combinedCurrent,
                previouslyHeardCount = heardCount,
                seedArtistOrTrack = anchorTrack.title,
                discoveryQuery = "${anchorTrack.title} $cleanArtist mix".trim(),
            )
        }

        // 5. Build distinct Vibe Playlists for every mood/vibe present in the user's listening history
        val orderedCategories = categoryBuckets.entries
            .filter { (cat, list) -> cat != VibeCategory.CURRENT_VIBE && list.size >= 2 }
            .sortedByDescending { (_, list) ->
                list.size * 40 + list.sumOf { it.second } / list.size.coerceAtLeast(1)
            }

        orderedCategories.forEach { (category, scoredTracks) ->
            val uniqueHeard = scoredTracks
                .sortedByDescending { it.second }
                .map { it.first }
                .distinctBy { it.id }
                .take(20)

            val freshForVibe = extraFreshByVibeId[category.id].orEmpty()
            val merged = mergeHeardAndFresh(
                heardTracks = uniqueHeard,
                freshTracks = freshForVibe,
                heardIds = heardTracksMap.keys,
                playCountById = playCountById,
            )

            if (merged.isNotEmpty()) {
                val heardCount = merged.count { it.isPreviouslyHeard }
                val topArtists = uniqueHeard
                    .map { primaryArtistName(it.artist) }
                    .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
                    .distinct()
                    .take(2)
                val subtitle = if (topArtists.isNotEmpty()) {
                    "${topArtists.joinToString(", ")} & more • $heardCount played before"
                } else {
                    "${category.subtitle} • $heardCount played before"
                }
                val dynamicQuery = if (topArtists.isNotEmpty()) {
                    "${topArtists.first()} ${category.discoveryQuery}"
                } else {
                    category.discoveryQuery
                }
                playlists += AutoVibePlaylist(
                    id = category.id,
                    category = category,
                    title = category.title,
                    subtitle = subtitle,
                    tracks = merged,
                    previouslyHeardCount = heardCount,
                    seedArtistOrTrack = topArtists.firstOrNull(),
                    discoveryQuery = dynamicQuery,
                )
            }
        }

        return playlists
    }

    private fun mergeHeardAndFresh(
        heardTracks: List<Track>,
        freshTracks: List<Track>,
        heardIds: Set<String>,
        playCountById: Map<String, Int>,
    ): List<VibeTrackItem> {
        val seenIds = HashSet<String>()
        val result = mutableListOf<VibeTrackItem>()

        // Interleave thoughtfully: lead with user's top previously heard tracks in this vibe,
        // then weave in any fresh recommendations so the playlist feels both familiar & alive.
        val dedupedHeard = heardTracks.filter { seenIds.add(it.id) }
        val dedupedFresh = freshTracks.filter { seenIds.add(it.id) }

        if (dedupedFresh.isEmpty()) {
            dedupedHeard.forEach { t ->
                result += VibeTrackItem(
                    track = t,
                    isPreviouslyHeard = true,
                    playCount = playCountById[t.id] ?: 1,
                )
            }
            return result
        }

        var hIdx = 0
        var fIdx = 0
        // First 2 tracks are always familiar previously heard tracks in this vibe
        repeat(2) {
            if (hIdx < dedupedHeard.size) {
                val t = dedupedHeard[hIdx++]
                result += VibeTrackItem(t, isPreviouslyHeard = true, playCount = playCountById[t.id] ?: 1)
            }
        }
        // Then alternate 2 heard + 1 fresh
        while (hIdx < dedupedHeard.size || fIdx < dedupedFresh.size) {
            repeat(2) {
                if (hIdx < dedupedHeard.size) {
                    val t = dedupedHeard[hIdx++]
                    result += VibeTrackItem(t, isPreviouslyHeard = true, playCount = playCountById[t.id] ?: 1)
                }
            }
            if (fIdx < dedupedFresh.size) {
                val t = dedupedFresh[fIdx++]
                val alreadyHeard = heardIds.contains(t.id)
                result += VibeTrackItem(
                    track = t,
                    isPreviouslyHeard = alreadyHeard,
                    playCount = if (alreadyHeard) (playCountById[t.id] ?: 1) else 0,
                )
            }
        }
        return result.take(30)
    }

    private fun scoreTrackVibes(
        track: Track,
        lateNightPlays: Int,
    ): Map<VibeCategory, Int> {
        val rawText = "${track.title} ${track.artist} ${track.album.orEmpty()}"
        val lower = rawText.lowercase(Locale.US)
        val scores = LinkedHashMap<VibeCategory, Int>()

        var sinhalaScore = keywordHits(lower, sinhalaKeywords) * 2
        if (sinhalaUnicodeRegex.containsMatchIn(rawText)) sinhalaScore += 5
        scores[VibeCategory.SINHALA_ISLAND] = sinhalaScore

        val hypeScore = keywordHits(lower, hypeRapPhonkKeywords) * 2
        scores[VibeCategory.HYPE_RAP_PHONK] = hypeScore

        var chillScore = keywordHits(lower, chillLateNightKeywords) * 2
        if (lateNightPlays >= 2) chillScore += 2
        else if (lateNightPlays == 1) chillScore += 1
        scores[VibeCategory.CHILL_LATE_NIGHT] = chillScore

        val romanticScore = keywordHits(lower, romanticFeelsKeywords) * 2
        scores[VibeCategory.ROMANTIC_FEELS] = romanticScore

        val partyScore = keywordHits(lower, partyUpbeatKeywords) * 2
        scores[VibeCategory.PARTY_UPBEAT] = partyScore

        val classicScore = keywordHits(lower, classicNostalgiaKeywords) * 2
        scores[VibeCategory.CLASSIC_NOSTALGIA] = classicScore

        return scores
    }

    private fun keywordHits(lowerText: String, keywords: List<String>): Int {
        var hits = 0
        for (kw in keywords) {
            if (lowerText.contains(kw)) {
                hits++
                if (hits >= 4) break
            }
        }
        return hits
    }

    private fun primaryArtistName(artist: String): String = artist
        .split(Regex("""\s*(?:,|&|feat\.?|ft\.?|x|•|·)\s*""", RegexOption.IGNORE_CASE))
        .firstOrNull { it.isNotBlank() }
        ?.trim()
        .orEmpty()

    private fun extractArtistTokens(artist: String): Set<String> = artist
        .lowercase(Locale.US)
        .split(Regex("""\s*(?:,|&|feat\.?|ft\.?|x|•|·|\|)\s*"""))
        .map { it.trim() }
        .filter { it.length >= 3 && it != "unknown artist" }
        .toSet()

    private fun sharesArtistToken(artist: String, anchorTokens: Set<String>): Boolean {
        if (anchorTokens.isEmpty()) return false
        val lower = artist.lowercase(Locale.US)
        return anchorTokens.any { lower.contains(it) }
    }
}
