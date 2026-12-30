package com.example.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress

class SafeUrlValidatorTest {

    @Test
    fun parseCanonicalHttpsUrl_rejectsCleartextUserinfoAndNon443Ports() {
        assertNull(SafeUrlValidator.parseCanonicalHttpsUrl("http://janiruhansaga.com/version.json"))
        assertNull(SafeUrlValidator.parseCanonicalHttpsUrl("https://user:pass@janiruhansaga.com/version.json"))
        assertNull(SafeUrlValidator.parseCanonicalHttpsUrl("https://janiruhansaga.com:8443/version.json"))
        assertNull(SafeUrlValidator.parseCanonicalHttpsUrl("javascript:alert(1)"))
        assertNull(SafeUrlValidator.parseCanonicalHttpsUrl("file:///etc/passwd"))
        assertTrue(SafeUrlValidator.parseCanonicalHttpsUrl("https://janiruhansaga.com/version.json") != null)
    }

    @Test
    fun isPublicInetAddress_blocksLoopbackPrivateLinkLocalMetadataCgnatAndIpv6Private() {
        val blockedIps = listOf(
            "127.0.0.1",
            "10.0.0.1",
            "172.16.0.5",
            "172.31.255.254",
            "192.168.1.1",
            "169.254.169.254", // cloud metadata
            "100.64.0.1",      // CGNAT
            "0.0.0.0",
            "224.0.0.1",       // multicast
            "::1",             // IPv6 loopback
            "fe80::1",         // IPv6 link-local
            "fc00::1",         // IPv6 ULA
            "fd12:3456:789a::1",
        )
        for (ip in blockedIps) {
            val addr = InetAddress.getByName(ip)
            assertFalse("Expected $ip to be blocked as non-public", SafeUrlValidator.isPublicInetAddress(addr))
        }

        val publicIps = listOf("8.8.8.8", "1.1.1.1", "142.250.190.78")
        for (ip in publicIps) {
            val addr = InetAddress.getByName(ip)
            assertTrue("Expected $ip to be accepted as public", SafeUrlValidator.isPublicInetAddress(addr))
        }
    }

    @Test
    fun googleMapsAllowlist_acceptsOfficialMapsAndBlocksEvilHosts() {
        assertTrue(SafeUrlValidator.isAllowedGoogleMapsUrl("https://maps.app.goo.gl/abc123"))
        assertTrue(SafeUrlValidator.isAllowedGoogleMapsUrl("https://goo.gl/maps/xyz"))
        assertTrue(SafeUrlValidator.isAllowedGoogleMapsUrl("https://www.google.com/maps/place/Colombo"))
        assertFalse(SafeUrlValidator.isAllowedGoogleMapsUrl("https://evil.com/maps.app.goo.gl"))
        assertFalse(SafeUrlValidator.isAllowedGoogleMapsUrl("https://maps.app.goo.gl.evil.com/abc"))
        assertFalse(SafeUrlValidator.isAllowedGoogleMapsUrl("http://169.254.169.254/latest/meta-data/"))
        assertFalse(SafeUrlValidator.isAllowedGoogleMapsUrl("https://www.google.com/search?q=test"))
    }

    @Test
    fun chatGifAllowlist_restrictsToNotoEmojiAndWikimedia() {
        assertTrue(SafeUrlValidator.isAllowedChatGifUrl("https://fonts.gstatic.com/s/e/notoemoji/latest/1f525/512.gif"))
        assertTrue(SafeUrlValidator.isAllowedChatGifUrl("https://upload.wikimedia.org/wikipedia/commons/a/ab/Test.gif"))
        assertFalse(SafeUrlValidator.isAllowedChatGifUrl("https://tracker.evil.com/pixel.gif"))
        assertFalse(SafeUrlValidator.isAllowedChatGifUrl("http://fonts.gstatic.com/s/e/notoemoji/latest/1f525/512.gif"))
        assertFalse(SafeUrlValidator.isAllowedChatGifUrl("https://fonts.gstatic.com/other/path.gif"))
    }

    @Test
    fun updateAllowlists_blockThirdPartyHosts() {
        assertTrue(SafeUrlValidator.isAllowedUpdateFeedUrl("https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json"))
        assertTrue(SafeUrlValidator.isAllowedUpdateFeedUrl("https://janiruportfolo.vercel.app/version.json"))
        assertTrue(SafeUrlValidator.isAllowedUpdateFeedUrl("https://janiruhansaga.com/version.json"))
        assertFalse(SafeUrlValidator.isAllowedUpdateFeedUrl("https://evil-attacker.vercel.app/version.json"))
        assertFalse(SafeUrlValidator.isAllowedUpdateFeedUrl("https://raw.githubusercontent.com/attacker/evil/main/version.json"))
        assertFalse(SafeUrlValidator.isAllowedUpdateFeedUrl("https://evil.example/version.json"))

        assertTrue(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://janiruportfolo.vercel.app/download"))
        assertTrue(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://janiruhansaga.com/download/jh-music.apk"))
        assertTrue(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://github.com/janiruhansaga/Music.app/releases/latest"))
        assertFalse(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://evil-attacker.vercel.app/download"))
        assertFalse(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://github.com/attacker/repo/releases/latest"))
        assertFalse(SafeUrlValidator.isAllowedUpdateDownloadUrl("https://malicious.site/app.apk"))
    }

    @Test
    fun readBoundedUtf8_capsResponseSizeStrictly() {
        val bigPayload = "X".repeat(10_000).toByteArray(Charsets.UTF_8)
        val result = SafeUrlValidator.readBoundedUtf8(ByteArrayInputStream(bigPayload), maxBytes = 1024)
        assertEquals(1024, result.length)
    }
}
