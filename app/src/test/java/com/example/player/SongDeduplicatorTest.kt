package com.example.player

import com.example.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongDeduplicatorTest {

    private fun track(id: String, title: String, artist: String) = Track(
        id = id,
        title = title,
        artist = artist,
    )

    @Test
    fun blocksSameSongUploadedByDifferentChannels() {
        val original = track("id1", "Sanda Mithuri - Kasun Kalhara (Official Music Video)", "Kasun Kalhara")
        val lyricsReupload = track("id2", "Sanda Mithuri | Lyrics Video | New Sinhala Song 2025", "SL Lyrics Hub")
        val slowedReupload = track("id3", "Sanda Mithuri (Slowed + Reverb) - Chill Vibes", "Lofi Sri Lanka")
        val audioReupload = track("id4", "Sanda Mithuri Official Audio HD", "Music Box LK")
        val coverReupload = track("id5", "Sanda Mithuri (Acoustic Cover)", "Random Singer")

        assertTrue(SongDeduplicator.isSameSong(original, lyricsReupload))
        assertTrue(SongDeduplicator.isSameSong(original, slowedReupload))
        assertTrue(SongDeduplicator.isSameSong(original, audioReupload))
        assertTrue(SongDeduplicator.isSameSong(original, coverReupload))
    }

    @Test
    fun blocksSinhalaUnicodeDuplicateUploads() {
        val a = track("s1", "සඳ මිතුරි - Kasun Kalhara (Official Video)", "Kasun Kalhara")
        val b = track("s2", "සඳ මිතුරි | Lyrics Video", "Sinhala Lyrics TV")
        val c = track("s3", "සඳ මිතුරි (Slowed & Reverb)", "Chill LK")

        assertTrue(SongDeduplicator.isSameSong(a, b))
        assertTrue(SongDeduplicator.isSameSong(a, c))
    }

    @Test
    fun allowsDifferentSongsBySameArtist() {
        val song1 = track("k1", "Kasun Kalhara - Sanda Mithuri (Official Video)", "Kasun Kalhara")
        val song2 = track("k2", "Kasun Kalhara - Mal Mitak Thiyanna (Official Video)", "Kasun Kalhara")
        val song3 = track("k3", "Kasun Kalhara - Radical Premaya", "Channel Reupload")
        val song4 = track("k4", "Kasun Kalhara - Ananthayata Yana Para Dige", "Another Channel")

        assertFalse(SongDeduplicator.isSameSong(song1, song2))
        assertFalse(SongDeduplicator.isSameSong(song3, song4))
    }

    @Test
    fun filtersMixedAutoplayListKeepingOnlyUniqueSongs() {
        val seed = track("v0", "Shape of You (Official Music Video)", "Ed Sheeran")
        val candidates = listOf(
            track("v1", "Ed Sheeran - Shape of You [Lyrics]", "7clouds"),
            track("v2", "Shape of You (Slowed + Reverb)", "Vibezz"),
            track("v3", "Perfect - Ed Sheeran (Official Music Video)", "Ed Sheeran"),
            track("v4", "Perfect (Lyrics) | Ed Sheeran", "Lyrics World"),
            track("v5", "Blinding Lights", "The Weeknd"),
            track("v6", "The Weeknd - Blinding Lights (Official Audio)", "TheWeekndVEVO"),
        )

        val unique = SongDeduplicator.filterUniqueCandidates(candidates, existing = listOf(seed))
        assertEquals(listOf("v3", "v5"), unique.map { it.id })
    }
}
