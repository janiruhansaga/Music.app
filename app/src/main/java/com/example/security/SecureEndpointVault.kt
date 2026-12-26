package com.example.security

import android.net.Uri
import com.example.BuildConfig

/**
 * Centralizes BuildConfig-injected endpoints and strict HTTPS URL validation
 * so sensitive URLs are never scattered across UI/data classes and cleartext
 * or unsafe URI schemes (http://, javascript:, file://) are rejected.
 */
object SecureEndpointVault {

    val updateFeedUrl: String
        get() = BuildConfig.UPDATE_FEED_URL.trim()

    val lrclibBaseUrl: String
        get() = BuildConfig.LRCLIB_BASE_URL.trim().let {
            if (it.endsWith("/")) it else "$it/"
        }

    val driveFilesEndpoint: String
        get() = BuildConfig.DRIVE_FILES_ENDPOINT.trim()

    val driveUploadEndpoint: String
        get() = BuildConfig.DRIVE_UPLOAD_ENDPOINT.trim()

    /**
     * Exact SHA-256 certificate pin for the key that signed *this* APK build.
     * Used exclusively for runtime APK self-verification (fail-closed, no fallback).
     */
    val activeApkSigningCertSha256: String
        get() = BuildConfig.ACTIVE_APK_SIGNING_CERT_SHA256.trim()

    /**
     * Dedicated production release signing certificate SHA-256 identity.
     * Preserved independently from [activeApkSigningCertSha256] and never silently
     * substituted as a fallback for active APK self-verification.
     */
    val trustedReleaseSigningCertSha256: String
        get() = BuildConfig.RELEASE_SIGNING_CERT_SHA256.trim()

    val expectedReleaseSigningCertSha256: String
        get() = trustedReleaseSigningCertSha256

    val updateManifestPublicKey: String
        get() = BuildConfig.UPDATE_MANIFEST_PUBLIC_KEY.trim()

    fun isSafeHttpsUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        val host = parsed.host?.lowercase() ?: return false
        if (scheme != "https" || host.isBlank()) return false
        // Reject loopback / local metadata hosts
        if (host == "localhost" || host == "127.0.0.1" || host == "169.254.169.254") return false
        return true
    }
}
