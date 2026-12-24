package com.example.security

import com.example.data.update.UpdateManifestVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

/**
 * Verifies pure-Java Tink Ed25519 manifest verification under Robolectric Android runtimes
 * spanning minSdk (API 24) through targetSdk (API 36), confirming zero dependence on API 33+ JCA Ed25519.
 */
@RunWith(RobolectricTestRunner::class)
class UpdateManifestVerifierApiCompatTest {

    // RFC 8032 Section 7.1 TEST 2 vector (pure-Java verification — no KeyPairGenerator/JCA Ed25519)
    private val rfcTest2PubSpkiBase64 = Base64.getEncoder().encodeToString(
        UpdateManifestVerifier.ED25519_SPKI_PREFIX + hexToBytes(
            "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
        ),
    )
    private val rfcTest2Msg = byteArrayOf(0x72)
    private val rfcTest2SigBase64 = Base64.getEncoder().encodeToString(
        hexToBytes(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
        ),
    )

    private fun assertPureJavaEd25519Works() {
        assertTrue(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                payload = rfcTest2Msg,
                signatureBase64 = rfcTest2SigBase64,
                publicKeyBase64 = rfcTest2PubSpkiBase64,
            ),
        )
        assertFalse(
            UpdateManifestVerifier.verifyEd25519SignatureBytes(
                payload = byteArrayOf(0x73),
                signatureBase64 = rfcTest2SigBase64,
                publicKeyBase64 = rfcTest2PubSpkiBase64,
            ),
        )
    }

    @Test
    @Config(sdk = [24])
    fun verifyEd25519_worksOnAndroidApi24() {
        assertPureJavaEd25519Works()
    }

    @Test
    @Config(sdk = [28])
    fun verifyEd25519_worksOnAndroidApi28() {
        assertPureJavaEd25519Works()
    }

    @Test
    @Config(sdk = [32])
    fun verifyEd25519_worksOnAndroidApi32() {
        assertPureJavaEd25519Works()
    }

    @Test
    @Config(sdk = [36])
    fun verifyEd25519_worksOnAndroidApi36() {
        assertPureJavaEd25519Works()
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
