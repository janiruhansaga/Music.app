package com.example.security

import com.example.data.update.UpdateManifestVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.Provider
import java.security.Security
import java.util.Base64

/**
 * Verifies pure-Java Tink Ed25519 manifest verification under Android Robolectric runtime
 * (using the project's pre-cached API 36 SDK so CI never fails on transient Maven Central
 * Robolectric SDK downloads) and explicitly proves zero dependence on API 33+ JCA Ed25519
 * providers by temporarily removing all JCA Ed25519/EdDSA providers during verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdateManifestVerifierApiCompatTest {

    // RFC 8032 Section 7.1 TEST 1 vector (empty message)
    private val rfcTest1PubSpkiBase64 = Base64.getEncoder().encodeToString(
        UpdateManifestVerifier.ED25519_SPKI_PREFIX + hexToBytes(
            "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
        ),
    )
    private val rfcTest1SigBase64 = Base64.getEncoder().encodeToString(
        hexToBytes(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        ),
    )

    // RFC 8032 Section 7.1 TEST 2 vector (1-byte message 0x72)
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
                payload = ByteArray(0),
                signatureBase64 = rfcTest1SigBase64,
                publicKeyBase64 = rfcTest1PubSpkiBase64,
            ),
        )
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
    fun verifyEd25519_worksOnAndroidRuntime() {
        assertPureJavaEd25519Works()
    }

    @Test
    fun verifyEd25519_worksWithoutAnyJcaEd25519Provider_simulatingApi24To32() {
        val removed = mutableListOf<Pair<Int, Provider>>()
        val providers = Security.getProviders()
        providers.forEachIndexed { index, provider ->
            val offersEd25519 = provider.services.any { service ->
                service.algorithm.equals("Ed25519", ignoreCase = true) ||
                    service.algorithm.equals("EdDSA", ignoreCase = true)
            }
            if (offersEd25519) {
                removed += (index + 1) to provider
            }
        }

        try {
            removed.forEach { (_, provider) ->
                Security.removeProvider(provider.name)
            }
            // Confirm JCA Signature.getInstance("Ed25519") is unavailable, matching Android API 24-32
            val jcaUnavailable = runCatching {
                java.security.Signature.getInstance("Ed25519")
            }.isFailure
            assertTrue("Expected JCA Ed25519 to be unavailable during API 24-32 simulation", jcaUnavailable)

            // Pure-Java Tink verification must still pass RFC 8032 vectors and reject tampered payloads
            assertPureJavaEd25519Works()
        } finally {
            removed.forEach { (position, provider) ->
                Security.insertProviderAt(provider, position)
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
