package com.example.data.update

import com.example.data.cloud.CloudAppRelease
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateCheckerTest {

    private val validSha = "a".repeat(64)
    private val validDownloadUrl = "https://janiruhansaga.com/download/jh-music-2.2.0.apk"

    private fun generateKeyPair(): Pair<PrivateKey, String> {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        return kp.private to pubB64
    }

    private fun signManifest(
        privateKey: PrivateKey,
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

    private fun mockHttpClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(request: okhttp3.Request, body: String, code: Int = 200): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun productionChecker(
        pubKey: String,
        client: OkHttpClient = OkHttpClient(),
        allowUnsignedDevUpdates: Boolean = false,
        isDebug: Boolean = false,
        currentCode: Int = 47,
        currentName: String = "2.1.1",
    ): AppUpdateChecker = AppUpdateChecker(
        okHttpClient = client,
        manifestPublicKeyProvider = { pubKey },
        isDebugBuildProvider = { isDebug },
        allowUnsignedDevUpdates = allowUnsignedDevUpdates,
        currentVersionCodeProvider = { currentCode },
        currentVersionNameProvider = { currentName },
        enforcePublicDnsOnRedirects = false,
    )

    @Test
    fun pickHighestUpdate_selectsOnlySingleLatestSignedVersionAcrossSources() {
        val (_, pubKey) = generateKeyPair()
        val checker = productionChecker(pubKey = pubKey)

        val olderSigned = AppUpdateInfo(
            latestVersionCode = 48,
            latestVersionName = "2.1.2",
            releaseNotes = "Older signed",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )
        val unsignedHigher = AppUpdateInfo(
            latestVersionCode = 99,
            latestVersionName = "9.9.9",
            releaseNotes = "Unsigned spoofed GitHub release",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = false,
            sha256 = "",
        )
        val newestSigned = AppUpdateInfo(
            latestVersionCode = 50,
            latestVersionName = "2.2.0",
            releaseNotes = "Latest signed release",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )

        val picked = checker.pickHighestUpdate(listOf(olderSigned, unsignedHigher, newestSigned))
        assertEquals(50, picked?.latestVersionCode)
        assertEquals("2.2.0", picked?.latestVersionName)
        assertTrue(picked?.isSignatureVerified == true)
    }

    @Test
    fun pickHighestUpdate_ignoresUnavailableBlankUntrustedOrMissingShaCandidates() {
        val (_, pubKey) = generateKeyPair()
        val checker = productionChecker(pubKey = pubKey)

        val unavailableNewer = AppUpdateInfo(
            latestVersionCode = 99,
            latestVersionName = "3.0.0",
            releaseNotes = "Not available",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = false,
            isSignatureVerified = true,
            sha256 = validSha,
        )
        val blankUrlNewer = AppUpdateInfo(
            latestVersionCode = 98,
            latestVersionName = "2.9.0",
            releaseNotes = "Missing url",
            downloadUrl = "",
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )
        val untrustedHost = AppUpdateInfo(
            latestVersionCode = 97,
            latestVersionName = "2.8.0",
            releaseNotes = "Untrusted host",
            downloadUrl = "https://evil.example.com/jh-music.apk",
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )
        val missingSha = AppUpdateInfo(
            latestVersionCode = 96,
            latestVersionName = "2.7.0",
            releaseNotes = "Missing sha256",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = "",
        )
        val validLatest = AppUpdateInfo(
            latestVersionCode = 49,
            latestVersionName = "2.1.9",
            releaseNotes = "Valid signed latest",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )

        val picked = checker.pickHighestUpdate(
            listOf(unavailableNewer, blankUrlNewer, untrustedHost, missingSha, validLatest),
        )
        assertEquals(validLatest, picked)
        assertNull(checker.pickHighestUpdate(listOf(unavailableNewer, blankUrlNewer, untrustedHost, missingSha)))
    }

    @Test
    fun isNewerVersion_gatesDismissedAndOlderReleasesWhileAllowingStrictlyNewer() {
        val (_, pubKey) = generateKeyPair()
        val checker = productionChecker(pubKey = pubKey)

        assertTrue(checker.isNewerVersion(48, "2.2.0", 0, ""))
        assertFalse(checker.isNewerVersion(46, "2.0.0", 48, "2.2.0"))
        assertFalse(checker.isNewerVersion(48, "2.2.0", 48, "2.2.0"))
        assertTrue(checker.isNewerVersion(49, "2.2.0", 48, "2.2.0"))
        assertTrue(checker.isNewerVersion(49, "2.3.0", 48, "2.2.0"))
    }

    @Test
    fun isHigherVersion_prefersHigherSemVerOverSyntheticFallbackCode() {
        val (_, pubKey) = generateKeyPair()
        val checker = productionChecker(pubKey = pubKey)

        val staleTag = AppUpdateInfo(
            latestVersionCode = 51,
            latestVersionName = "2.1.5",
            releaseNotes = "Old tag",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )
        val actualLatest = AppUpdateInfo(
            latestVersionCode = 50,
            latestVersionName = "2.2.0",
            releaseNotes = "Actual latest",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
            isSignatureVerified = true,
            sha256 = validSha,
        )

        assertTrue(checker.isHigherVersion(actualLatest, staleTag))
        assertFalse(checker.isHigherVersion(staleTag, actualLatest))
        assertEquals(actualLatest, checker.pickHighestUpdate(listOf(staleTag, actualLatest)))
    }

    @Test
    fun productionBuild_failsClosedWhenPublicKeyIsMissingEvenIfDevFlagRequested() = runTest {
        val client = mockHttpClient { req ->
            jsonResponse(
                req,
                """{"latestVersionCode":49,"latestVersionName":"2.2.0","releaseNotes":"Test","downloadUrl":"$validDownloadUrl","sha256":"$validSha","signature":""}""",
            )
        }
        // Even if allowUnsignedDevUpdates = true is passed, isDebug = false MUST fail closed!
        val prodChecker = productionChecker(
            pubKey = "",
            client = client,
            allowUnsignedDevUpdates = true,
            isDebug = false,
        )

        assertFalse(prodChecker.isUnsignedDevModeAllowed())
        assertTrue(prodChecker.isSignatureRequired())

        val result = prodChecker.checkForUpdate(
            feedInput = "https://janiruhansaga.com/version.json",
            cloudRelease = CloudAppRelease(
                latestVersionCode = 49,
                latestVersionName = "2.2.0",
                releaseNotes = "Unsigned cloud broadcast",
                downloadUrl = validDownloadUrl,
            ),
        )
        assertTrue("Production without public key must fail closed with Error", result is UpdateCheckResult.Error)
        assertNull(prodChecker.evaluateCloudRelease(
            CloudAppRelease(
                latestVersionCode = 49,
                latestVersionName = "2.2.0",
                downloadUrl = validDownloadUrl,
            ),
        ))
    }

    @Test
    fun evaluateCloudRelease_acceptsValidEd25519AndRejectsUnsignedOrTampered() {
        val (priv, pubKey) = generateKeyPair()
        val checker = productionChecker(pubKey = pubKey)
        val sig = signManifest(priv, 49, "2.2.0", validDownloadUrl, validSha)

        val validCloud = CloudAppRelease(
            latestVersionCode = 49,
            latestVersionName = "2.2.0",
            releaseNotes = "Signed cloud release",
            downloadUrl = validDownloadUrl,
            sha256 = validSha,
            signature = sig,
        )
        val evaluated = checker.evaluateCloudRelease(validCloud)
        assertNotNull(evaluated)
        assertTrue(evaluated!!.isSignatureVerified)
        assertEquals(validSha, evaluated.sha256)
        assertEquals(AppUpdateChecker.OFFICIAL_UPDATE_URL, evaluated.downloadUrl)

        // Unsigned cloud broadcast rejected
        assertNull(checker.evaluateCloudRelease(validCloud.copy(signature = "")))
        // Tampered versionCode rejected
        assertNull(checker.evaluateCloudRelease(validCloud.copy(latestVersionCode = 50)))
        // Tampered downloadUrl rejected
        assertNull(checker.evaluateCloudRelease(validCloud.copy(downloadUrl = "https://janiruhansaga.com/other.apk")))
        // Incorrect sha256 rejected
        assertNull(checker.evaluateCloudRelease(validCloud.copy(sha256 = "b".repeat(64))))
        // Untrusted host rejected
        assertNull(checker.evaluateCloudRelease(validCloud.copy(downloadUrl = "https://evil.example/app.apk")))

        // Official GitHub Releases direct APK URL is preserved (not rewritten to janiruhansaga.com)
        val directGhApkUrl = "https://github.com/janiruhansaga/Music.app/releases/download/v2.2.0/JH-Music-v2.2.0.apk"
        val ghSig = signManifest(priv, 49, "2.2.0", directGhApkUrl, validSha)
        val evaluatedGh = checker.evaluateCloudRelease(
            validCloud.copy(downloadUrl = directGhApkUrl, signature = ghSig),
        )
        assertNotNull(evaluatedGh)
        assertEquals(directGhApkUrl, evaluatedGh!!.downloadUrl)
        assertTrue(evaluatedGh.isSignatureVerified)

        // Untrusted GitHub repository release URL rejected
        val evilGhUrl = "https://github.com/attacker/Music.app/releases/download/v2.2.0/evil.apk"
        val evilGhSig = signManifest(priv, 49, "2.2.0", evilGhUrl, validSha)
        assertNull(checker.evaluateCloudRelease(validCloud.copy(downloadUrl = evilGhUrl, signature = evilGhSig)))
    }

    @Test
    fun fetchFromGitHubReleases_rejectsUnsignedCandidateAndOversizedResponse() {
        val (_, pubKey) = generateKeyPair()

        // 1. Valid-sized GitHub Releases JSON MUST still be rejected when signature enforcement is active
        val normalGhClient = mockHttpClient { req ->
            jsonResponse(req, """{"tag_name":"v2.3.0","body":"Unsigned GitHub release"}""")
        }
        val prodChecker = productionChecker(pubKey = pubKey, client = normalGhClient)
        try {
            prodChecker.fetchFromGitHubReleases("janiruhansaga", "Music.app")
            fail("Expected SecurityException rejecting unsigned GitHub release")
        } catch (_: SecurityException) {
            // expected
        }

        // 2. Oversized GitHub Releases response (> 256 KiB) MUST be rejected with IOException (even in dev mode!)
        val oversizedBody = """{"tag_name":"v2.3.0","body":"${"X".repeat(300 * 1024)}"}"""
        val oversizedClient = mockHttpClient { req ->
            jsonResponse(req, oversizedBody)
        }
        val devChecker = productionChecker(
            pubKey = "",
            client = oversizedClient,
            allowUnsignedDevUpdates = true,
            isDebug = true,
        )
        try {
            devChecker.fetchFromGitHubReleases("janiruhansaga", "Music.app")
            fail("Expected IOException rejecting oversized GitHub release response")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("exceed", ignoreCase = true))
        }
    }

    @Test
    fun fetchFromVersionJson_verifiesSignedManifestAndBlocksUntrustedRedirectOrTampering() {
        val (priv, pubKey) = generateKeyPair()
        val sig = signManifest(priv, 49, "2.2.0", validDownloadUrl, validSha)

        // 1. Valid Ed25519-signed version.json succeeds
        val validClient = mockHttpClient { req ->
            jsonResponse(
                req,
                """{"latestVersionCode":49,"latestVersionName":"2.2.0","releaseNotes":"Signed","downloadUrl":"$validDownloadUrl","sha256":"$validSha","signature":"$sig"}""",
            )
        }
        val checker = productionChecker(pubKey = pubKey, client = validClient)
        val info = checker.fetchFromVersionJson("https://janiruhansaga.com/version.json")
        assertTrue(info.isUpdateAvailable)
        assertTrue(info.isSignatureVerified)
        assertEquals(49, info.latestVersionCode)
        assertEquals(validSha, info.sha256)

        // 2. Redirect to untrusted host blocked
        val evilRedirectClient = mockHttpClient { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(302)
                .message("Found")
                .header("Location", "https://evil-attacker.example/version.json")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }
        val redirectChecker = productionChecker(pubKey = pubKey, client = evilRedirectClient)
        try {
            redirectChecker.fetchFromVersionJson("https://janiruhansaga.com/version.json")
            fail("Expected SecurityException on untrusted redirect")
        } catch (_: SecurityException) {
            // expected
        }

        // 3. Tampered versionCode in version.json rejected
        val tamperedClient = mockHttpClient { req ->
            jsonResponse(
                req,
                """{"latestVersionCode":55,"latestVersionName":"2.2.0","releaseNotes":"Tampered","downloadUrl":"$validDownloadUrl","sha256":"$validSha","signature":"$sig"}""",
            )
        }
        val tamperedChecker = productionChecker(pubKey = pubKey, client = tamperedClient)
        try {
            tamperedChecker.fetchFromVersionJson("https://janiruhansaga.com/version.json")
            fail("Expected SecurityException on tampered versionCode")
        } catch (_: SecurityException) {
            // expected
        }
    }

    @Test
    fun isolatedDevMode_permitsUnsignedOnlyWhenDebugAndNoPublicKey() {
        val client = mockHttpClient { req ->
            jsonResponse(req, """{"tag_name":"v2.3.0","body":"Dev test release"}""")
        }
        val devChecker = productionChecker(
            pubKey = "",
            client = client,
            allowUnsignedDevUpdates = true,
            isDebug = true,
        )
        assertTrue(devChecker.isUnsignedDevModeAllowed())
        val devInfo = devChecker.fetchFromGitHubReleases("janiruhansaga", "Music.app")
        assertTrue(devInfo.isUpdateAvailable)
        assertFalse(devInfo.isSignatureVerified)

        // Even in debug mode, configuring UPDATE_MANIFEST_PUBLIC_KEY disables unsigned mode immediately!
        val (_, pubKey) = generateKeyPair()
        val debugWithKey = productionChecker(
            pubKey = pubKey,
            client = client,
            allowUnsignedDevUpdates = true,
            isDebug = true,
        )
        assertFalse(debugWithKey.isUnsignedDevModeAllowed())
        try {
            debugWithKey.fetchFromGitHubReleases("janiruhansaga", "Music.app")
            fail("Configured public key must reject unsigned GitHub release even in debug builds")
        } catch (_: SecurityException) {
            // expected
        }
    }

    @Test
    fun checkForUpdate_securityRejectionNotOverwrittenByFallbackHttp404() = runTest {
        val (_, pubKey) = generateKeyPair()
        val client = mockHttpClient { req ->
            if (req.url.host.equals("janiruportfolo.vercel.app", ignoreCase = true)) {
                jsonResponse(req, "Not Found", code = 404)
            } else {
                jsonResponse(
                    req,
                    """{"latestVersionCode":49,"latestVersionName":"2.1.3","releaseNotes":"Unsigned","downloadUrl":"${AppUpdateChecker.OFFICIAL_UPDATE_URL}","sha256":"","signature":""}""",
                    code = 200,
                )
            }
        }
        val checker = productionChecker(
            pubKey = pubKey,
            client = client,
            currentCode = 48,
            currentName = "2.1.2",
        )

        val result = checker.checkForUpdate(
            feedInput = "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
        )

        assertTrue("Expected Error result, got $result", result is UpdateCheckResult.Error)
        val message = (result as UpdateCheckResult.Error).message
        assertTrue("Expected verification failure prefix: $message", message.startsWith("Update verification failed"))
        assertTrue(
            "Expected manifest verification detail rather than HTTP 404: $message",
            message.contains("SHA-256", ignoreCase = true) || message.contains("signature", ignoreCase = true),
        )
        assertFalse("Fallback HTTP 404 must not overwrite security error detail: $message", message.contains("HTTP 404"))
    }

    @Test
    fun checkForUpdate_succeedsWhenPrimarySignedManifestValidAndFallbackReturns404() = runTest {
        val (priv, pubKey) = generateKeyPair()
        val sig = signManifest(priv, 49, "2.1.3", AppUpdateChecker.OFFICIAL_UPDATE_URL, validSha)
        val client = mockHttpClient { req ->
            if (req.url.host.equals("janiruportfolo.vercel.app", ignoreCase = true)) {
                jsonResponse(req, "Not Found", code = 404)
            } else {
                jsonResponse(
                    req,
                    """{"latestVersionCode":49,"latestVersionName":"2.1.3","releaseNotes":"Signed v2.1.3","downloadUrl":"${AppUpdateChecker.OFFICIAL_UPDATE_URL}","sha256":"$validSha","signature":"$sig"}""",
                    code = 200,
                )
            }
        }
        val checker = productionChecker(
            pubKey = pubKey,
            client = client,
            currentCode = 48,
            currentName = "2.1.2",
        )

        val result = checker.checkForUpdate(
            feedInput = "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
        )

        assertTrue("Expected Available result, got $result", result is UpdateCheckResult.Available)
        val info = (result as UpdateCheckResult.Available).info
        assertEquals(49, info.latestVersionCode)
        assertEquals("2.1.3", info.latestVersionName)
        assertTrue(info.isSignatureVerified)
        assertEquals(validSha, info.sha256)
    }

    @Test
    fun checkForUpdate_allFeedsReturn404_reportsHttp404() = runTest {
        val (_, pubKey) = generateKeyPair()
        val client = mockHttpClient { req ->
            jsonResponse(req, "Not Found", code = 404)
        }
        val checker = productionChecker(
            pubKey = pubKey,
            client = client,
            currentCode = 48,
            currentName = "2.1.2",
        )

        val result = checker.checkForUpdate(
            feedInput = "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
        )

        assertTrue("Expected Error result, got $result", result is UpdateCheckResult.Error)
        val message = (result as UpdateCheckResult.Error).message
        assertTrue("Expected HTTP 404 error message: $message", message.contains("HTTP 404"))
        assertFalse("Should not report verification failure when all feeds 404: $message", message.startsWith("Update verification failed"))
    }
}
