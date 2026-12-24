package com.example.security

import com.example.data.update.UpdateManifestVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class UpdateManifestVerifierTest {

    private val validSha = "a".repeat(64)
    private val validUrl = "https://janiruhansaga.com/download/jh-music-2.2.0.apk"

    private fun generateEd25519KeyPair(): Pair<java.security.PrivateKey, String> {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        return kp.private to pubB64
    }

    private fun signCanonical(
        privateKey: java.security.PrivateKey,
        versionCode: Int,
        versionName: String,
        downloadUrl: String,
        sha256: String,
    ): String {
        val payload = UpdateManifestVerifier.canonicalPayload(
            versionCode = versionCode,
            versionName = versionName,
            downloadUrl = downloadUrl,
            sha256 = sha256,
        )
        val sig = Signature.getInstance("Ed25519").apply {
            initSign(privateKey)
            update(payload)
        }.sign()
        return Base64.getEncoder().encodeToString(sig)
    }

    @Test
    fun verify_ed25519ValidSignaturePasses() {
        val (priv, pubB64) = generateEd25519KeyPair()
        val sigB64 = signCanonical(priv, 48, "2.2.0", validUrl, validSha)

        val result = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
            allowUnsignedInDev = false,
        )
        assertTrue(result is UpdateManifestVerifier.VerificationResult.VerifiedSigned)
    }

    @Test
    fun verify_rejectsMissingSignatureAndInvalidSignature() {
        val (priv, pubB64) = generateEd25519KeyPair()
        val validSig = signCanonical(priv, 48, "2.2.0", validUrl, validSha)

        val missingSig = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = "",
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(missingSig is UpdateManifestVerifier.VerificationResult.Rejected)

        // Flip a byte in the Ed25519 signature -> invalid signature
        val corruptedBytes = Base64.getDecoder().decode(validSig).also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val invalidSig = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = Base64.getEncoder().encodeToString(corruptedBytes),
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(invalidSig is UpdateManifestVerifier.VerificationResult.Rejected)

        // Signature from a different Ed25519 key pair -> rejected
        val (otherPriv, _) = generateEd25519KeyPair()
        val wrongKeySig = signCanonical(otherPriv, 48, "2.2.0", validUrl, validSha)
        val wrongKeyResult = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = wrongKeySig,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(wrongKeyResult is UpdateManifestVerifier.VerificationResult.Rejected)
    }

    @Test
    fun verify_failsClosedWhenProductionPublicKeyIsMissing() {
        val missingPubKeyProd = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = "",
            configuredPublicKeyBase64 = "",
            currentVersionCode = 47,
            requireUpgrade = true,
            allowUnsignedInDev = false,
        )
        assertTrue(missingPubKeyProd is UpdateManifestVerifier.VerificationResult.Rejected)

        // Explicitly isolated dev/testing mode permits unsigned ONLY when public key is blank and no forged sig
        val isolatedDev = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = "",
            configuredPublicKeyBase64 = "",
            currentVersionCode = 47,
            requireUpgrade = true,
            allowUnsignedInDev = true,
        )
        assertTrue(isolatedDev is UpdateManifestVerifier.VerificationResult.VerifiedUnsigned)
    }

    @Test
    fun verify_rejectsModifiedVersionCodeModifiedDownloadUrlAndIncorrectSha256() {
        val (priv, pubB64) = generateEd25519KeyPair()
        val sigB64 = signCanonical(priv, 48, "2.2.0", validUrl, validSha)

        // Modified versionCode -> signature mismatch
        val modifiedCode = UpdateManifestVerifier.verify(
            versionCode = 49,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(modifiedCode is UpdateManifestVerifier.VerificationResult.Rejected)

        // Modified downloadUrl -> signature mismatch
        val modifiedUrl = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = "https://janiruhansaga.com/download/tampered.apk",
            sha256 = validSha,
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(modifiedUrl is UpdateManifestVerifier.VerificationResult.Rejected)

        // Incorrect SHA-256 (valid 64-hex but different digest) -> signature mismatch
        val wrongSha = "b".repeat(64)
        val modifiedSha = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = wrongSha,
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(modifiedSha is UpdateManifestVerifier.VerificationResult.Rejected)

        // Missing or malformed SHA-256 when key is configured -> rejected
        val emptySha = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = "",
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(emptySha is UpdateManifestVerifier.VerificationResult.Rejected)

        val malformedSha = UpdateManifestVerifier.verify(
            versionCode = 48,
            versionName = "2.2.0",
            downloadUrl = validUrl,
            sha256 = "not-a-sha256",
            signatureBase64 = sigB64,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(malformedSha is UpdateManifestVerifier.VerificationResult.Rejected)

        // APK bytes SHA-256 validation helper
        val apkBytes = "fake-apk-payload-v2.2.0".toByteArray()
        val expectedDigest = UpdateManifestVerifier.computeSha256Hex(apkBytes)
        assertTrue(UpdateManifestVerifier.verifyApkSha256(apkBytes, expectedDigest))
        assertFalse(UpdateManifestVerifier.verifyApkSha256("tampered-apk".toByteArray(), expectedDigest))
        assertFalse(UpdateManifestVerifier.verifyApkSha256(apkBytes, "invalid-hex"))
    }

    @Test
    fun verify_rejectsUntrustedDownloadHostAndDowngrade() {
        val (priv, pubB64) = generateEd25519KeyPair()
        val evilUrl = "https://evil-mirror.example/jh-music.apk"
        val evilSig = signCanonical(priv, 50, "3.0.0", evilUrl, validSha)

        // Even with a valid signature, an untrusted download host MUST be rejected
        val untrusted = UpdateManifestVerifier.verify(
            versionCode = 50,
            versionName = "3.0.0",
            downloadUrl = evilUrl,
            sha256 = validSha,
            signatureBase64 = evilSig,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(untrusted is UpdateManifestVerifier.VerificationResult.Rejected)

        // Downgrade rejected
        val downgradeSig = signCanonical(priv, 46, "2.0.0", validUrl, validSha)
        val downgrade = UpdateManifestVerifier.verify(
            versionCode = 46,
            versionName = "2.0.0",
            downloadUrl = validUrl,
            sha256 = validSha,
            signatureBase64 = downgradeSig,
            configuredPublicKeyBase64 = pubB64,
            currentVersionCode = 47,
            requireUpgrade = true,
        )
        assertTrue(downgrade is UpdateManifestVerifier.VerificationResult.Rejected)
    }
}
