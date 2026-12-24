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

    // --- RFC 8032 Section 7.1 Known-Answer Tests (Pure-Java Tink Ed25519Verify) ---

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace("\\s+".toRegex(), "")
        require(clean.length % 2 == 0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun spkiBase64FromRawEd25519(rawPubHex: String): String {
        val spki = UpdateManifestVerifier.ED25519_SPKI_PREFIX + hexToBytes(rawPubHex)
        return Base64.getEncoder().encodeToString(spki)
    }

    @Test
    fun verifyEd25519_rfc8032KnownAnswerVectorsPassAndRejectTampering() {
        data class Vector(val name: String, val pubHex: String, val msgHex: String, val sigHex: String)

        val vectors = listOf(
            // RFC 8032 Section 7.1 TEST 1 (empty message)
            Vector(
                name = "RFC8032-TEST1",
                pubHex = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
                msgHex = "",
                sigHex = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                    "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
            ),
            // RFC 8032 Section 7.1 TEST 2 (1-byte message 0x72)
            Vector(
                name = "RFC8032-TEST2",
                pubHex = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
                msgHex = "72",
                sigHex = "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                    "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
            ),
            // RFC 8032 Section 7.1 TEST 3 (2-byte message 0xaf82)
            Vector(
                name = "RFC8032-TEST3",
                pubHex = "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025",
                msgHex = "af82",
                sigHex = "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac" +
                    "18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a",
            ),
        )

        for (v in vectors) {
            val spkiB64 = spkiBase64FromRawEd25519(v.pubHex)
            val msgBytes = hexToBytes(v.msgHex)
            val sigBytes = hexToBytes(v.sigHex)
            val sigB64 = Base64.getEncoder().encodeToString(sigBytes)

            assertTrue(
                "${v.name} single-line SPKI must pass",
                UpdateManifestVerifier.verifyEd25519SignatureBytes(msgBytes, sigB64, spkiB64),
            )

            // Multi-line PEM with CRLF and surrounding whitespace must also verify identically
            val pemWithCrlf = "  -----BEGIN PUBLIC KEY-----\r\n" +
                spkiB64.substring(0, 32) + "\r\n" +
                spkiB64.substring(32) + "\r\n" +
                "-----END PUBLIC KEY-----  "
            assertTrue(
                "${v.name} PEM CRLF SPKI must pass",
                UpdateManifestVerifier.verifyEd25519SignatureBytes(msgBytes, sigB64, pemWithCrlf),
            )

            // Flip 1 bit in signature -> must reject
            val badSig = sigBytes.copyOf().also { it[63] = (it[63].toInt() xor 0x01).toByte() }
            assertFalse(
                "${v.name} tampered signature must fail",
                UpdateManifestVerifier.verifyEd25519SignatureBytes(
                    msgBytes,
                    Base64.getEncoder().encodeToString(badSig),
                    spkiB64,
                ),
            )

            // Mutated message -> must reject
            val badMsg = msgBytes + byteArrayOf(0x00)
            assertFalse(
                "${v.name} tampered message must fail",
                UpdateManifestVerifier.verifyEd25519SignatureBytes(badMsg, sigB64, spkiB64),
            )
        }
    }

    @Test
    fun verifyEd25519_rejectsMalformedSpkiPublicKeysAndBadSignatures() {
        val rawPub = hexToBytes("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val validSpki = UpdateManifestVerifier.ED25519_SPKI_PREFIX + rawPub
        val validSig = hexToBytes(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        val validSigB64 = Base64.getEncoder().encodeToString(validSig)
        val validSpkiB64 = Base64.getEncoder().encodeToString(validSpki)
        val emptyMsg = ByteArray(0)

        // 1. Raw 32-byte key without X.509 SPKI header -> rejected
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                validSigB64,
                Base64.getEncoder().encodeToString(rawPub),
            ),
        )

        // 2. Wrong OID in SPKI prefix (X25519 OID 0x6e instead of Ed25519 0x70) -> rejected
        val x25519Spki = validSpki.copyOf().also { it[8] = 0x6E }
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                validSigB64,
                Base64.getEncoder().encodeToString(x25519Spki),
            ),
        )

        // 3. Truncated SPKI (43 bytes) -> rejected
        val truncatedSpki = validSpki.copyOfRange(0, 43)
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                validSigB64,
                Base64.getEncoder().encodeToString(truncatedSpki),
            ),
        )

        // 4. Trailing byte after SPKI (45 bytes) -> rejected
        val extendedSpki = validSpki + byteArrayOf(0x00)
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                validSigB64,
                Base64.getEncoder().encodeToString(extendedSpki),
            ),
        )

        // 5. Invalid Base64 characters / broken padding -> rejected
        assertFalse(UpdateManifestVerifier.verifyEd25519SignatureBytes(emptyMsg, validSigB64, "not-valid-base64!!!"))
        assertFalse(UpdateManifestVerifier.verifyEd25519SignatureBytes(emptyMsg, validSigB64, "ABC"))

        // 6. Wrong-length signatures (63 bytes & 65 bytes) -> rejected
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                Base64.getEncoder().encodeToString(validSig.copyOfRange(0, 63)),
                validSpkiB64,
            ),
        )
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                emptyMsg,
                Base64.getEncoder().encodeToString(validSig + byteArrayOf(0x00)),
                validSpkiB64,
            ),
        )
    }
}
