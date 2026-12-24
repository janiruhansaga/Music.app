package com.example.data.update

import android.util.Base64
import com.example.security.SafeUrlValidator
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Verifies in-app update manifests against:
 * 1. Strict download URL allowlist ([SafeUrlValidator.isAllowedUpdateDownloadUrl]).
 * 2. Anti-downgrade version floor (`latestVersionCode > currentVersionCode` when upgrade is required).
 * 3. Valid 64-hex SHA-256 APK digest validation.
 * 4. Strict Ed25519 digital signature over the canonical payload:
 *    `"$versionCode\n$versionName\n$downloadUrl\n$sha256"`.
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

    internal fun verifyEd25519SignatureBytes(
        payload: ByteArray,
        signatureBase64: String,
        publicKeyBase64: String,
    ): Boolean {
        val keyBytes = decodeBase64Flexible(publicKeyBase64) ?: return false
        val sigBytes = decodeBase64Flexible(signatureBase64) ?: return false
        if (keyBytes.isEmpty() || sigBytes.size != 64) return false

        val candidates = listOf(
            "Ed25519" to "Ed25519",
            "EdDSA" to "Ed25519",
        )
        for ((keyAlg, sigAlg) in candidates) {
            val verified = runCatching {
                val keySpec = X509EncodedKeySpec(keyBytes)
                val pubKey = KeyFactory.getInstance(keyAlg).generatePublic(keySpec)
                val verifier = Signature.getInstance(sigAlg)
                verifier.initVerify(pubKey)
                verifier.update(payload)
                verifier.verify(sigBytes)
            }.getOrNull()
            if (verified != null) return verified
        }
        return false
    }

    private fun decodeBase64Flexible(input: String): ByteArray? {
        val stripped = input
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s".toRegex(), "")
        if (stripped.isEmpty()) return null
        return runCatching {
            Base64.decode(stripped, Base64.DEFAULT)
        }.recoverCatching {
            java.util.Base64.getDecoder().decode(stripped)
        }.getOrNull()
    }
}
