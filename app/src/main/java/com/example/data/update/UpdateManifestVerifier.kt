package com.example.data.update

import android.util.Base64
import com.example.security.SafeUrlValidator
import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.MessageDigest

/**
 * Verifies in-app update manifests against:
 * 1. Strict download URL allowlist ([SafeUrlValidator.isAllowedUpdateDownloadUrl]).
 * 2. Anti-downgrade version floor (`latestVersionCode > currentVersionCode` when upgrade is required).
 * 3. Valid 64-hex SHA-256 APK digest validation.
 * 4. Pure-Java Ed25519 digital signature verification (Google Tink [Ed25519Verify]) over the
 *    canonical payload: `"$versionCode\n$versionName\n$downloadUrl\n$sha256"`.
 *
 * Platform compatibility:
 * - Uses Tink's pure-Java [Ed25519Verify] implementation so verification behaves identically across
 *   Android API 24–36+ without relying on Android 13+ (API 33) JCA `Ed25519` providers.
 * - Accepts standard X.509 SPKI DER-encoded Ed25519 public keys (44 bytes total: exact 12-byte
 *   ASN.1 prefix `302a300506032b6570032100` followed by 32-byte raw Ed25519 public key) supplied
 *   as single-line Base64 or PEM (`-----BEGIN PUBLIC KEY----- ... -----END PUBLIC KEY-----`).
 *
 * Fail-closed policy:
 * - Production builds ALWAYS fail closed (`allowUnsignedInDev = false`): if
 *   `UPDATE_MANIFEST_PUBLIC_KEY` is missing, malformed, or any manifest lacks a valid Ed25519
 *   signature and SHA-256 digest, verification returns [VerificationResult.Rejected].
 * - Whenever `configuredPublicKeyBase64` is non-blank (including debug/testing builds), every
 *   update candidate MUST carry a valid Ed25519 signature and valid 64-hex SHA-256 digest.
 * - Unsigned updates are accepted ONLY when `allowUnsignedInDev == true` AND no public key is
 *   configured AND no forged signature field is present.
 */
object UpdateManifestVerifier {

    private val SHA256_HEX_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val STRICT_BASE64_REGEX = Regex("^[A-Za-z0-9+/]+={0,2}$")
    private val PEM_HEADER_REGEX = Regex("-----BEGIN [A-Z0-9 ]+-----")
    private val PEM_FOOTER_REGEX = Regex("-----END [A-Z0-9 ]+-----")

    /**
     * Exact 12-byte ASN.1 DER SubjectPublicKeyInfo (SPKI) prefix for RFC 8410 Ed25519 public keys:
     * SEQUENCE (42) -> SEQUENCE (5) [OID 1.3.101.112] -> BIT STRING (33, 0 unused bits)
     */
    internal val ED25519_SPKI_PREFIX = byteArrayOf(
        0x30, 0x2A,
        0x30, 0x05,
        0x06, 0x03, 0x2B, 0x65, 0x70,
        0x03, 0x21, 0x00,
    )
    internal const val ED25519_RAW_PUBLIC_KEY_BYTES = 32
    internal const val ED25519_SPKI_DER_BYTES = 44 // 12-byte prefix + 32-byte raw key
    internal const val ED25519_SIGNATURE_BYTES = 64

    sealed interface VerificationResult {
        data object VerifiedSigned : VerificationResult
        data object VerifiedUnsigned : VerificationResult
        data class Rejected(val reason: String) : VerificationResult
    }

    fun isValidSha256(sha256: String): Boolean = SHA256_HEX_REGEX.matches(sha256.trim())

    fun computeSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format("%02x", b.toInt() and 0xFF))
            }
        }
    }

    fun verifyApkSha256(apkBytes: ByteArray, expectedSha256: String): Boolean {
        val cleanExpected = expectedSha256.trim().lowercase()
        if (!isValidSha256(cleanExpected)) return false
        val actual = computeSha256Hex(apkBytes)
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.US_ASCII),
            cleanExpected.toByteArray(Charsets.US_ASCII),
        )
    }

    fun canonicalPayload(
        versionCode: Int,
        versionName: String,
        downloadUrl: String,
        sha256: String,
    ): ByteArray {
        val canonical = buildString {
            append(versionCode)
            append('\n')
            append(versionName.trim())
            append('\n')
            append(downloadUrl.trim())
            append('\n')
            append(sha256.trim().lowercase())
        }
        return canonical.toByteArray(Charsets.UTF_8)
    }

    fun verify(
        versionCode: Int,
        versionName: String,
        downloadUrl: String,
        sha256: String,
        signatureBase64: String,
        configuredPublicKeyBase64: String,
        currentVersionCode: Int,
        requireUpgrade: Boolean = false,
        allowUnsignedInDev: Boolean = false,
    ): VerificationResult {
        val cleanUrl = downloadUrl.trim()
        if (cleanUrl.isEmpty() || !SafeUrlValidator.isAllowedUpdateDownloadUrl(cleanUrl)) {
            return VerificationResult.Rejected("Untrusted or missing update download URL.")
        }

        if (versionCode <= 0) {
            return VerificationResult.Rejected("Invalid update versionCode.")
        }

        val cleanVersionName = versionName.trim()
        if (cleanVersionName.isEmpty()) {
            return VerificationResult.Rejected("Invalid update versionName.")
        }

        if (requireUpgrade && versionCode <= currentVersionCode) {
            return VerificationResult.Rejected("Update versionCode downgrade or replay rejected.")
        }

        val cleanSha256 = sha256.trim()
        if (cleanSha256.isNotEmpty() && !isValidSha256(cleanSha256)) {
            return VerificationResult.Rejected("Malformed APK SHA-256 digest in update manifest.")
        }

        val cleanPubKey = configuredPublicKeyBase64.trim()
        val cleanSig = signatureBase64.trim()

        if (cleanPubKey.isEmpty()) {
            if (!allowUnsignedInDev) {
                return VerificationResult.Rejected(
                    "Production update verification public key is not configured (fail-closed).",
                )
            }
            if (cleanSig.isNotEmpty()) {
                return VerificationResult.Rejected(
                    "Update manifest is signed, but no verification public key is configured.",
                )
            }
            return VerificationResult.VerifiedUnsigned
        }

        // Public key is configured -> enforce valid SHA-256 digest and valid Ed25519 signature unconditionally.
        if (!isValidSha256(cleanSha256)) {
            return VerificationResult.Rejected("Update manifest is missing a valid 64-hex APK SHA-256 digest.")
        }

        if (cleanSig.isEmpty()) {
            return VerificationResult.Rejected("Update manifest is missing required Ed25519 signature.")
        }

        val payload = canonicalPayload(
            versionCode = versionCode,
            versionName = cleanVersionName,
            downloadUrl = cleanUrl,
            sha256 = cleanSha256,
        )

        return if (verifyEd25519SignatureBytes(payload, cleanSig, cleanPubKey)) {
            VerificationResult.VerifiedSigned
        } else {
            VerificationResult.Rejected("Update manifest Ed25519 signature verification failed.")
        }
    }

    /**
     * Validates an X.509 SPKI DER Ed25519 public key (44 bytes with exact RFC 8410 prefix)
     * and returns the 32-byte raw Ed25519 public key, or `null` if malformed.
     */
    internal fun extractRawEd25519PublicKey(publicKeyBase64OrPem: String): ByteArray? {
        val spkiDer = decodeBase64Strict(publicKeyBase64OrPem) ?: return null
        if (spkiDer.size != ED25519_SPKI_DER_BYTES) return null
        for (i in ED25519_SPKI_PREFIX.indices) {
            if (spkiDer[i] != ED25519_SPKI_PREFIX[i]) return null
        }
        return spkiDer.copyOfRange(ED25519_SPKI_PREFIX.size, ED25519_SPKI_DER_BYTES)
    }

    /**
     * Verifies a 64-byte raw Ed25519 signature against [payload] using pure-Java Google Tink
     * [Ed25519Verify], ensuring consistent RFC 8032 verification across Android API 24–36+.
     */
    internal fun verifyEd25519SignatureBytes(
        payload: ByteArray,
        signatureBase64: String,
        publicKeyBase64: String,
    ): Boolean {
        val rawPublicKey = extractRawEd25519PublicKey(publicKeyBase64) ?: return false
        val sigBytes = decodeBase64Strict(signatureBase64) ?: return false
        if (rawPublicKey.size != ED25519_RAW_PUBLIC_KEY_BYTES) return false
        if (sigBytes.size != ED25519_SIGNATURE_BYTES) return false

        return runCatching {
            val verifier = Ed25519Verify(rawPublicKey)
            verifier.verify(sigBytes, payload)
            true
        }.getOrDefault(false)
    }

    private fun decodeBase64Strict(input: String): ByteArray? {
        val stripped = input
            .replace(PEM_HEADER_REGEX, "")
            .replace(PEM_FOOTER_REGEX, "")
            .replace(Regex("\\s+"), "")
        if (stripped.isEmpty() || stripped.length % 4 != 0) return null
        if (!STRICT_BASE64_REGEX.matches(stripped)) return null
        return runCatching {
            Base64.decode(stripped, Base64.NO_WRAP)
        }.recoverCatching {
            java.util.Base64.getDecoder().decode(stripped)
        }.getOrNull()
    }
}
