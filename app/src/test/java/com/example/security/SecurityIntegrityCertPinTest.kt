package com.example.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityIntegrityCertPinTest {

    private val legacyCertHex = "1CA38C335A4936079A44C19C4A67011938933C5B1E3B841C40D55C6C139355F7"
    private val legacyCertColons = legacyCertHex.chunked(2).joinToString(":")
    private val prodCertHex = "A1B2C3D4E5F60718293A4B5C6D7E8F90123456789ABCDEF0123456789ABCDEF0"
    private val attackerCertHex = "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"

    private fun buildReleaseReport(
        posture: SecurityIntegrityManager.SigningPostureResult,
        activeCert: String,
    ): SecurityIntegrityReport = SecurityIntegrityReport(
        isRooted = false,
        isEmulator = false,
        isTampered = posture.tamperSignals.isNotEmpty(),
        isHookOrDebuggerDetected = false,
        isDebugBuild = false,
        activeCertSha256 = activeCert,
        isCertPinConfigured = posture.isCertPinConfigured,
        isSigningVerified = posture.isSigningVerified,
        isProductionReleaseCert = posture.isProductionReleaseCert,
        isLegacyCompatibilityCert = posture.isLegacyCompatibilityCert,
        tamperSignals = posture.tamperSignals,
    )

    @Test
    fun releaseBuild_missingActivePin_failsClosedEvenWhenTrustedReleasePinMatches() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = prodCertHex,
            activeApkPinSha256 = "",
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, prodCertHex)

        assertFalse(posture.isCertPinConfigured)
        assertFalse(posture.isSigningVerified)
        assertFalse(posture.isProductionReleaseCert)
        assertFalse(posture.isLegacyCompatibilityCert)
        assertTrue(report.isTampered)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(
            listOf("Active APK signing certificate pin is missing"),
            posture.tamperSignals,
        )
    }

    @Test
    fun releaseBuild_missingBothPins_failsClosed() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = legacyCertHex,
            activeApkPinSha256 = "   ",
            trustedReleasePinSha256 = "",
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, legacyCertHex)

        assertFalse(posture.isCertPinConfigured)
        assertFalse(posture.isSigningVerified)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(
            listOf("Active APK signing certificate pin is missing"),
            posture.tamperSignals,
        )
    }

    @Test
    fun releaseBuild_malformedActivePins_failClosed() {
        val malformedPins = listOf(
            "1CA38C33",
            "G".repeat(64),
            "A".repeat(63),
            "A".repeat(65),
            "not-a-valid-sha256-digest",
        )

        for (badPin in malformedPins) {
            val posture = SecurityIntegrityManager.evaluateSigningPosture(
                activeCertSha256 = legacyCertHex,
                activeApkPinSha256 = badPin,
                trustedReleasePinSha256 = prodCertHex,
                isDebugBuild = false,
            )
            val report = buildReleaseReport(posture, legacyCertHex)

            assertFalse("Expected unconfigured pin for '$badPin'", posture.isCertPinConfigured)
            assertFalse("Expected unverified for '$badPin'", posture.isSigningVerified)
            assertTrue("Expected release block for '$badPin'", report.shouldBlockInRelease)
            assertEquals(
                listOf("Active APK signing certificate pin is malformed"),
                posture.tamperSignals,
            )
        }
    }

    @Test
    fun releaseBuild_legacyPinned_acceptsMatchingLegacyCertAndMarksLegacyIdentity() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = legacyCertColons.lowercase(),
            activeApkPinSha256 = legacyCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, legacyCertColons)

        assertTrue(posture.isCertPinConfigured)
        assertTrue(posture.isSigningVerified)
        assertFalse(posture.isProductionReleaseCert)
        assertTrue(posture.isLegacyCompatibilityCert)
        assertTrue(posture.tamperSignals.isEmpty())
        assertFalse(report.isTampered)
        assertFalse(report.shouldBlockInRelease)
    }

    @Test
    fun releaseBuild_legacyPinned_rejectsProductionCert_noMultiCertAllowlist() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = prodCertHex,
            activeApkPinSha256 = legacyCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, prodCertHex)

        assertTrue(posture.isCertPinConfigured)
        assertFalse(posture.isSigningVerified)
        assertFalse(posture.isProductionReleaseCert)
        assertFalse(posture.isLegacyCompatibilityCert)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(listOf("APK signing certificate mismatch"), posture.tamperSignals)
    }

    @Test
    fun releaseBuild_legacyPinned_rejectsUnknownAttackerCert() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = attackerCertHex,
            activeApkPinSha256 = legacyCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, attackerCertHex)

        assertFalse(posture.isSigningVerified)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(listOf("APK signing certificate mismatch"), posture.tamperSignals)
    }

    @Test
    fun releaseBuild_productionPinned_acceptsMatchingProductionCert() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = prodCertHex.chunked(2).joinToString(":"),
            activeApkPinSha256 = prodCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, prodCertHex)

        assertTrue(posture.isCertPinConfigured)
        assertTrue(posture.isSigningVerified)
        assertTrue(posture.isProductionReleaseCert)
        assertFalse(posture.isLegacyCompatibilityCert)
        assertTrue(posture.tamperSignals.isEmpty())
        assertFalse(report.shouldBlockInRelease)
    }

    @Test
    fun releaseBuild_productionPinned_rejectsLegacyCert() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = legacyCertHex,
            activeApkPinSha256 = prodCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, legacyCertHex)

        assertFalse(posture.isSigningVerified)
        assertFalse(posture.isProductionReleaseCert)
        assertFalse(posture.isLegacyCompatibilityCert)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(listOf("APK signing certificate mismatch"), posture.tamperSignals)
    }

    @Test
    fun releaseBuild_blankRuntimeCert_failsClosed() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = "",
            activeApkPinSha256 = legacyCertHex,
            trustedReleasePinSha256 = prodCertHex,
            isDebugBuild = false,
        )
        val report = buildReleaseReport(posture, "")

        assertFalse(posture.isSigningVerified)
        assertTrue(report.shouldBlockInRelease)
        assertEquals(listOf("APK signing certificate mismatch"), posture.tamperSignals)
    }

    @Test
    fun debugBuild_unconfiguredPins_doesNotBlock() {
        val posture = SecurityIntegrityManager.evaluateSigningPosture(
            activeCertSha256 = legacyCertHex,
            activeApkPinSha256 = "",
            trustedReleasePinSha256 = "",
            isDebugBuild = true,
        )
        val report = SecurityIntegrityReport(
            isRooted = false,
            isEmulator = false,
            isTampered = posture.tamperSignals.isNotEmpty(),
            isHookOrDebuggerDetected = false,
            isDebugBuild = true,
            activeCertSha256 = legacyCertHex,
            isCertPinConfigured = posture.isCertPinConfigured,
            isSigningVerified = posture.isSigningVerified,
            isProductionReleaseCert = posture.isProductionReleaseCert,
            isLegacyCompatibilityCert = posture.isLegacyCompatibilityCert,
            tamperSignals = posture.tamperSignals,
        )

        assertFalse(posture.isCertPinConfigured)
        assertFalse(posture.isSigningVerified)
        assertTrue(posture.tamperSignals.isEmpty())
        assertFalse(report.shouldBlockInRelease)
    }
}
