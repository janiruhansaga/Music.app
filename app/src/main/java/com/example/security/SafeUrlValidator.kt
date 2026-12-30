package com.example.security

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Central SSRF, untrusted redirect, and media-URL allowlist defense for JH Music.
 *
 * Security guarantees:
 * - Canonical URL parsing via OkHttp [HttpUrl] (rejects userinfo spoofing, non-HTTPS, non-443 ports).
 * - Host + path allowlists for Google Maps share links, official app update feeds/downloads, and chat GIFs.
 * - DNS + IP validation rejecting loopback, RFC 1918 private networks, link-local (169.254.0.0/16),
 *   CGNAT (100.64.0.0/10), IPv6 ULA/link-local/loopback, multicast, and unspecified addresses.
 * - Manual redirect resolution (max 5 hops) with `followRedirects(false)` / `followSslRedirects(false)`,
 *   re-validating every hop against host allowlist & private-IP checks.
 * - Strictly bounded response body reads (e.g., 24 KiB for Maps short-link inspection).
 */
object SafeUrlValidator {

    const val MAX_REDIRECT_HOPS = 5
    const val MAX_MAPS_BODY_BYTES = 24 * 1024 // 24 KiB

    private val ALLOWED_MAPS_HOSTS = setOf(
        "maps.app.goo.gl",
        "goo.gl",
        "maps.google.com",
        "www.google.com",
        "google.com",
    )

    private val ALLOWED_CHAT_GIF_HOSTS = setOf(
        "fonts.gstatic.com",
        "upload.wikimedia.org",
    )

    private val ALLOWED_UPDATE_FEED_HOSTS = setOf(
        "raw.githubusercontent.com",
        "api.github.com",
        "janiruportfolo.vercel.app",
        "janiruhansaga.com",
        "www.janiruhansaga.com",
    )

    private val ALLOWED_UPDATE_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "janiruportfolo.vercel.app",
        "janiruhansaga.com",
        "www.janiruhansaga.com",
    )

    fun parseCanonicalHttpsUrl(rawUrl: String): HttpUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || trimmed.length > 2048) return null
        val url = trimmed.toHttpUrlOrNull() ?: return null
        if (!url.isHttps) return null
        if (url.port != 443) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.host.isBlank()) return null
        return url
    }

    fun isAllowedGoogleMapsUrl(rawUrl: String): Boolean {
        val url = parseCanonicalHttpsUrl(rawUrl) ?: return false
        val host = url.host.lowercase()
        if (host !in ALLOWED_MAPS_HOSTS) return false
        val path = url.encodedPath
        return when (host) {
            "goo.gl" -> path.startsWith("/maps/")
            "www.google.com", "google.com" -> path.startsWith("/maps")
            else -> true
        }
    }

    fun isAllowedChatGifUrl(rawUrl: String): Boolean {
        val url = parseCanonicalHttpsUrl(rawUrl) ?: return false
        val host = url.host.lowercase()
        if (host !in ALLOWED_CHAT_GIF_HOSTS) return false
        val path = url.encodedPath.lowercase()
        return when (host) {
            "fonts.gstatic.com" -> path.startsWith("/s/e/notoemoji/")
            "upload.wikimedia.org" -> path.startsWith("/wikipedia/")
            else -> false
        }
    }

    fun isAllowedUpdateFeedUrl(rawUrl: String): Boolean {
        val url = parseCanonicalHttpsUrl(rawUrl) ?: return false
        val host = url.host.lowercase()
        if (host !in ALLOWED_UPDATE_FEED_HOSTS) return false
        val path = url.encodedPath
        return when (host) {
            "raw.githubusercontent.com" -> path.startsWith("/janiruhansaga/Music.app/")
            "api.github.com" -> path == "/repos/janiruhansaga/Music.app/releases/latest"
            "janiruportfolo.vercel.app", "janiruhansaga.com", "www.janiruhansaga.com" -> true
            else -> false
        }
    }

    fun isAllowedUpdateDownloadUrl(rawUrl: String): Boolean {
        val url = parseCanonicalHttpsUrl(rawUrl) ?: return false
        val host = url.host.lowercase()
        if (host !in ALLOWED_UPDATE_DOWNLOAD_HOSTS) return false
        val path = url.encodedPath
        return when (host) {
            "github.com" -> path.startsWith("/janiruhansaga/Music.app/releases/")
            "objects.githubusercontent.com", "release-assets.githubusercontent.com" -> true
            "janiruportfolo.vercel.app", "janiruhansaga.com", "www.janiruhansaga.com" -> true
            else -> false
        }
    }

    fun isPublicInetAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }

        if (address is Inet4Address) {
            val bytes = address.address
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 0.0.0.0/8 ("this network")
            if (b0 == 0) return false
            // 10.0.0.0/8 (RFC 1918)
            if (b0 == 10) return false
            // 100.64.0.0/10 (Carrier-Grade NAT / RFC 6598)
            if (b0 == 100 && b1 in 64..127) return false
            // 127.0.0.0/8 (Loopback)
            if (b0 == 127) return false
            // 169.254.0.0/16 (Link-local / Cloud metadata 169.254.169.254)
            if (b0 == 169 && b1 == 254) return false
            // 172.16.0.0/12 (RFC 1918)
            if (b0 == 172 && b1 in 16..31) return false
            // 192.0.0.0/24 & 192.0.2.0/24 (IETF / TEST-NET-1)
            if (b0 == 192 && b1 == 0) return false
            // 192.168.0.0/16 (RFC 1918)
            if (b0 == 192 && b1 == 168) return false
            // 198.18.0.0/15 (Benchmarking)
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return false
            // 224.0.0.0/4 & 240.0.0.0/4 (Multicast / Reserved / Broadcast)
            if (b0 >= 224) return false
            return true
        }

        if (address is Inet6Address) {
            val bytes = address.address
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // Unique Local Address fc00::/7
            if ((b0 and 0xFE) == 0xFC) return false
            // Link-local fe80::/10
            if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return false
            // IPv4-mapped IPv6 ::ffff:0:0/96
            val isV4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            if (isV4Mapped) {
                val v4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                return isPublicInetAddress(v4)
            }
            return true
        }

        return false
    }

    fun resolvesOnlyToPublicIps(host: String): Boolean {
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all { isPublicInetAddress(it) }
        }.getOrDefault(false)
    }

    data class SafeRedirectFetchResult(
        val finalUrl: String,
        val bodySnippet: String,
    )

    /**
     * Resolves an allowlisted Google Maps share URL with manual redirect following (max 5 hops),
     * private-IP blocking on every hop, strict timeouts, and a 24 KiB body cap.
     */
    @Throws(IOException::class)
    fun resolveAllowlistedMapsUrl(
        baseClient: OkHttpClient,
        initialRawUrl: String,
        userAgent: String,
        maxHops: Int = MAX_REDIRECT_HOPS,
        maxBodyBytes: Int = MAX_MAPS_BODY_BYTES,
    ): SafeRedirectFetchResult? {
        if (!isAllowedGoogleMapsUrl(initialRawUrl)) return null
        var currentUrl = parseCanonicalHttpsUrl(initialRawUrl) ?: return null

        val noRedirectClient = baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()

        for (hop in 0..maxHops) {
            if (!isAllowedGoogleMapsUrl(currentUrl.toString())) return null
            if (!resolvesOnlyToPublicIps(currentUrl.host)) return null

            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", userAgent)
                .get()
                .build()

            noRedirectClient.newCall(request).execute().use { resp ->
                if (resp.isRedirect) {
                    val location = resp.header("Location")?.trim().orEmpty()
                    if (location.isBlank() || hop == maxHops) return null
                    val nextUrl = currentUrl.resolve(location) ?: return null
                    if (!isAllowedGoogleMapsUrl(nextUrl.toString())) return null
                    currentUrl = nextUrl
                } else {
                    if (!resp.isSuccessful) {
                        return SafeRedirectFetchResult(currentUrl.toString(), "")
                    }
                    val bodySnippet = readBoundedUtf8(resp.body?.byteStream(), maxBodyBytes)
                    return SafeRedirectFetchResult(currentUrl.toString(), bodySnippet)
                }
            }
        }
        return null
    }

    internal fun readBoundedUtf8(
        inputStream: java.io.InputStream?,
        maxBytes: Int,
    ): String {
        if (inputStream == null || maxBytes <= 0) return ""
        val out = ByteArrayOutputStream(minOf(maxBytes, 4096))
        val buf = ByteArray(4096)
        var total = 0
        inputStream.use { stream ->
            while (total < maxBytes) {
                val toRead = minOf(buf.size, maxBytes - total)
                val read = stream.read(buf, 0, toRead)
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Reads UTF-8 text from [inputStream] strictly bounded to [maxBytes].
     * Unlike [readBoundedUtf8] (which truncates snippets), this method throws [IOException]
     * if the response exceeds [maxBytes], preventing silent truncation or OOM on untrusted feeds.
     */
    @Throws(IOException::class)
    internal fun readBoundedUtf8OrThrow(
        inputStream: java.io.InputStream?,
        maxBytes: Int,
    ): String {
        if (inputStream == null || maxBytes <= 0) return ""
        val out = ByteArrayOutputStream(minOf(maxBytes, 4096))
        val buf = ByteArray(4096)
        var total = 0
        inputStream.use { stream ->
            while (true) {
                val read = stream.read(buf, 0, buf.size)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Response body exceeded maximum allowed size of $maxBytes bytes.")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Executes an HTTPS GET against an allowlisted update feed URL with manual redirect validation
     * (max [maxHops] hops), verifying every hop against [isAllowedUpdateFeedUrl] and public DNS
     * when [enforcePublicDns] is enabled, and enforcing [maxBodyBytes] strictly.
     */
    @Throws(IOException::class)
    internal fun fetchAllowlistedUpdateFeed(
        baseClient: OkHttpClient,
        initialRawUrl: String,
        headers: Map<String, String>,
        maxBodyBytes: Int,
        maxHops: Int = MAX_REDIRECT_HOPS,
        enforcePublicDns: Boolean = true,
    ): String {
        var currentUrl = parseCanonicalHttpsUrl(initialRawUrl)
            ?: throw SecurityException("Rejected non-HTTPS or malformed update feed URL.")
        if (!isAllowedUpdateFeedUrl(currentUrl.toString())) {
            throw SecurityException("Rejected untrusted update feed URL.")
        }

        val noRedirectClient = baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        for (hop in 0..maxHops) {
            if (!isAllowedUpdateFeedUrl(currentUrl.toString())) {
                throw SecurityException("Rejected untrusted update feed redirect target.")
            }
            if (enforcePublicDns && !resolvesOnlyToPublicIps(currentUrl.host)) {
                throw SecurityException("Update feed host resolved to a non-public IP address.")
            }

            val reqBuilder = Request.Builder().url(currentUrl).get()
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }

            noRedirectClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isRedirect) {
                    val location = resp.header("Location")?.trim().orEmpty()
                    if (location.isBlank()) {
                        throw SecurityException("Update feed redirect missing Location header.")
                    }
                    if (hop == maxHops) {
                        throw SecurityException("Update feed exceeded maximum redirect hops ($maxHops).")
                    }
                    val nextUrl = currentUrl.resolve(location)
                        ?: throw SecurityException("Malformed update feed redirect URL.")
                    if (!isAllowedUpdateFeedUrl(nextUrl.toString())) {
                        throw SecurityException("Blocked redirect to untrusted update host.")
                    }
                    currentUrl = nextUrl
                } else {
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Update server returned HTTP ${resp.code}")
                    }
                    val contentLength = resp.body?.contentLength() ?: -1L
                    if (contentLength > maxBodyBytes.toLong()) {
                        throw IOException("Update feed Content-Length ($contentLength) exceeds limit ($maxBodyBytes).")
                    }
                    return readBoundedUtf8OrThrow(resp.body?.byteStream(), maxBodyBytes)
                }
            }
        }
        throw SecurityException("Update feed redirect resolution failed.")
    }
}
