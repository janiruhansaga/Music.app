package com.example.data.update

import androidx.compose.runtime.Immutable
import com.example.BuildConfig
import com.example.data.cloud.CloudAppRelease
import com.example.security.SafeUrlValidator
import com.example.security.SecureEndpointVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException

@Immutable
data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val isUpdateAvailable: Boolean,
    val isSignatureVerified: Boolean = false,
    val sha256: String = "",
)

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data object NotConfigured : UpdateCheckResult
    data class Available(val info: AppUpdateInfo) : UpdateCheckResult
    data class UpToDate(val currentVersionName: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Policy-safe In-App Update Checker for JH Music with fail-closed Ed25519 manifest enforcement.
 *
 * Security invariants:
 * - Production builds (`!isDebugBuild`) ALWAYS fail closed when `UPDATE_MANIFEST_PUBLIC_KEY` is
 *   missing or when any candidate (Firestore broadcast, JSON manifest, or GitHub Releases) lacks
 *   a valid Ed25519 signature over `"$versionCode\n$versionName\n$downloadUrl\n$sha256"` and a
 *   valid 64-hex SHA-256 digest.
 * - Whenever `UPDATE_MANIFEST_PUBLIC_KEY` is configured (even in debug builds), unsigned
 *   candidates from every source (including GitHub Releases and Firestore) are strictly rejected.
 * - All update feed HTTP requests enforce strict HTTPS allowlisting, manual redirect validation
 *   (max 5 hops), and strict response body byte limits (`MAX_MANIFEST_BYTES`,
 *   `MAX_GITHUB_RELEASE_BYTES`).
 * - Unsigned updates are permitted ONLY via an explicitly isolated debug/testing override when
 *   `isDebugBuild == true` AND `UPDATE_MANIFEST_PUBLIC_KEY` is blank.
 */
@Singleton
class AppUpdateChecker internal constructor(
    private val okHttpClient: OkHttpClient,
    private val manifestPublicKeyProvider: () -> String,
    private val isDebugBuildProvider: () -> Boolean,
    private val allowUnsignedDevUpdates: Boolean,
    private val currentVersionCodeProvider: () -> Int,
    private val currentVersionNameProvider: () -> String,
    private val enforcePublicDnsOnRedirects: Boolean = true,
) {
    @Inject
    constructor(okHttpClient: OkHttpClient) : this(
        okHttpClient = okHttpClient,
        manifestPublicKeyProvider = { SecureEndpointVault.updateManifestPublicKey },
        isDebugBuildProvider = { BuildConfig.DEBUG },
        allowUnsignedDevUpdates = false,
        currentVersionCodeProvider = { BuildConfig.VERSION_CODE },
        currentVersionNameProvider = { BuildConfig.VERSION_NAME },
        enforcePublicDnsOnRedirects = true,
    )

    internal fun isUnsignedDevModeAllowed(): Boolean {
        // Production builds NEVER allow unsigned updates under any circumstance.
        if (!isDebugBuildProvider()) return false
        // If a public key is configured, signature enforcement is unconditional even in debug builds.
        if (manifestPublicKeyProvider().trim().isNotEmpty()) return false
        return allowUnsignedDevUpdates
    }

    internal fun isSignatureRequired(): Boolean = !isUnsignedDevModeAllowed()

    fun evaluateCloudRelease(cloudRelease: CloudAppRelease?): AppUpdateInfo? {
        if (cloudRelease == null) return null
        val versionName = cloudRelease.latestVersionName.trim()
        val rawUrl = cloudRelease.downloadUrl.trim()
        if (versionName.isBlank() || cloudRelease.latestVersionCode <= 0) return null
        if (!SafeUrlValidator.isAllowedUpdateDownloadUrl(rawUrl)) return null

        val currentCode = currentVersionCodeProvider()
        val currentName = currentVersionNameProvider()
        val verification = UpdateManifestVerifier.verify(
            versionCode = cloudRelease.latestVersionCode,
            versionName = versionName,
            downloadUrl = rawUrl,
            sha256 = cloudRelease.sha256,
            signatureBase64 = cloudRelease.signature,
            configuredPublicKeyBase64 = manifestPublicKeyProvider(),
            currentVersionCode = currentCode,
            requireUpgrade = false,
            allowUnsignedInDev = isUnsignedDevModeAllowed(),
        )
        if (verification is UpdateManifestVerifier.VerificationResult.Rejected) {
            return null
        }

        val downloadUrl = normalizeDestinationUrl(rawUrl)
        if (downloadUrl.isBlank()) return null

        val isNewer = cloudRelease.latestVersionCode > currentCode ||
            compareSemVer(versionName, currentName) > 0

        return AppUpdateInfo(
            latestVersionCode = cloudRelease.latestVersionCode,
            latestVersionName = versionName,
            releaseNotes = cloudRelease.releaseNotes.ifBlank { "New JH Music update available." },
            downloadUrl = downloadUrl,
            isUpdateAvailable = isNewer,
            isSignatureVerified = verification is UpdateManifestVerifier.VerificationResult.VerifiedSigned,
            sha256 = cloudRelease.sha256.trim().lowercase(),
        )
    }

    fun isNewerVersion(
        candidateCode: Int,
        candidateName: String,
        baselineCode: Int,
        baselineName: String,
    ): Boolean {
        val semVerCmp = if (candidateName.isNotBlank() && baselineName.isNotBlank()) {
            compareSemVer(candidateName, baselineName)
        } else {
            0
        }
        return when {
            semVerCmp > 0 -> true
            semVerCmp < 0 -> false
            else -> candidateCode > baselineCode
        }
    }

    fun isHigherVersion(candidate: AppUpdateInfo, baseline: AppUpdateInfo): Boolean {
        return isNewerVersion(
            candidateCode = candidate.latestVersionCode,
            candidateName = candidate.latestVersionName,
            baselineCode = baseline.latestVersionCode,
            baselineName = baseline.latestVersionName,
        )
    }

    fun pickHighestUpdate(candidates: List<AppUpdateInfo>): AppUpdateInfo? {
        val requireSigned = isSignatureRequired()
        val hasPublicKey = manifestPublicKeyProvider().trim().isNotEmpty()
        // Fail closed when signature verification is required and no public key is configured.
        if (requireSigned && !hasPublicKey) return null

        var best: AppUpdateInfo? = null
        for (info in candidates) {
            if (!info.isUpdateAvailable || info.downloadUrl.isBlank()) continue
            if (!SafeUrlValidator.isAllowedUpdateDownloadUrl(info.downloadUrl)) continue
            if (requireSigned) {
                if (!info.isSignatureVerified) continue
                if (!UpdateManifestVerifier.isValidSha256(info.sha256)) continue
            }
            val currentBest = best
            if (currentBest == null || isHigherVersion(info, currentBest)) {
                best = info
            }
        }
        return best
    }

    suspend fun checkForUpdate(
        feedInput: String = SecureEndpointVault.updateFeedUrl,
        cloudRelease: CloudAppRelease? = null,
    ): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            // Fail closed immediately if signature enforcement is required and public key is missing.
            if (isSignatureRequired() && manifestPublicKeyProvider().trim().isEmpty()) {
                return@withContext UpdateCheckResult.Error(
                    "Update verification key is not configured for this build.",
                )
            }

            var anySourceSucceeded = false
            val validUpdates = mutableListOf<AppUpdateInfo>()

            // 1. Evaluate live Firestore Cloud Broadcast (strictly verified against manifest policy)
            val cloudInfo = evaluateCloudRelease(cloudRelease)
            if (cloudInfo != null) {
                anySourceSucceeded = true
                if (cloudInfo.isUpdateAvailable && cloudInfo.downloadUrl.isNotBlank()) {
                    validUpdates += cloudInfo
                }
            }

            val candidates = buildList {
                val primary = feedInput.trim().ifBlank { SecureEndpointVault.updateFeedUrl }
                if (primary.isNotBlank()) add(primary)
                DEFAULT_FALLBACK_SOURCES.forEach { src ->
                    if (src !in this) add(src)
                }
                // Only query unsigned GitHub Releases API in explicitly isolated dev/testing mode
                if (isUnsignedDevModeAllowed() && "janiruhansaga/Music.app" !in this) {
                    add("janiruhansaga/Music.app")
                }
            }

            var sawNetworkOffline = false
            var sawSslError = false
            var sawHttp404 = false
            var sawSecurityRejection = false
            var lastSecurityErrorDetail: String? = null
            var lastSslErrorDetail: String? = null

            // 2. Query remote update feeds in parallel and pick strictly the SINGLE highest verified version
            val results = coroutineScope {
                candidates.map { source ->
                    async {
                        withTimeoutOrNull(8_000L) {
                            runCatching { fetchFromSource(source) }
                        } ?: Result.failure(SocketTimeoutException("Timed out checking $source"))
                    }
                }.awaitAll()
            }

            for (attempt in results) {
                val info = attempt.getOrNull()
                if (info == null) {
                    val err = attempt.exceptionOrNull()
                    when (err) {
                        is UnknownHostException, is ConnectException, is SocketTimeoutException -> {
                            sawNetworkOffline = true
                        }
                        is SSLException -> {
                            sawSslError = true
                            val detail = err.message.orEmpty()
                            if (detail.isNotBlank()) lastSslErrorDetail = detail
                        }
                        is SecurityException -> {
                            sawSecurityRejection = true
                            val detail = err.message.orEmpty()
                            if (detail.isNotBlank()) lastSecurityErrorDetail = detail
                        }
                        else -> {
                            val msg = err?.message.orEmpty()
                            if (msg.contains("HTTP 404")) sawHttp404 = true
                        }
                    }
                    continue
                }

                anySourceSucceeded = true
                if (info.isUpdateAvailable && info.downloadUrl.isNotBlank()) {
                    validUpdates += info
                }
            }

            val newestUpdate = pickHighestUpdate(validUpdates)
            if (newestUpdate != null) {
                return@withContext UpdateCheckResult.Available(newestUpdate)
            }

            if (anySourceSucceeded) {
                UpdateCheckResult.UpToDate(currentVersionNameProvider())
            } else {
                val friendlyError = when {
                    sawSecurityRejection ->
                        "Update verification failed (${lastSecurityErrorDetail ?: "invalid manifest signature"})."
                    sawHttp404 ->
                        "Update feed not reachable (HTTP 404). Make sure the GitHub repo is public or broadcast an update in Cloud Settings."
                    sawSslError ->
                        "Secure connection failed while checking updates (${lastSslErrorDetail ?: "TLS error"})."
                    sawNetworkOffline ->
                        "No internet connection. Please check your network and try again."
                    else ->
                        "Unable to check for updates right now. Please try again later."
                }
                UpdateCheckResult.Error(friendlyError)
            }
        }

    internal fun fetchFromSource(cleanInput: String): AppUpdateInfo {
        val githubRepo = extractGitHubRepo(cleanInput)
        return if (githubRepo != null && !cleanInput.endsWith(".json", ignoreCase = true)) {
            if (!githubRepo.first.equals("janiruhansaga", ignoreCase = true) ||
                !githubRepo.second.equals("Music.app", ignoreCase = true)
            ) {
                throw SecurityException("Rejected untrusted GitHub update repository.")
            }
            fetchFromGitHubReleases(githubRepo.first, githubRepo.second)
        } else {
            val normalized = if (cleanInput.startsWith("https://", ignoreCase = true)) {
                cleanInput
            } else if (cleanInput.startsWith("http://", ignoreCase = true)) {
                throw SecurityException("Cleartext HTTP update feeds are blocked. Use HTTPS.")
            } else {
                "https://$cleanInput"
            }
            if (!SafeUrlValidator.isAllowedUpdateFeedUrl(normalized)) {
                throw SecurityException("Rejected untrusted update feed URL.")
            }
            fetchFromVersionJson(normalized)
        }
    }

    internal fun fetchFromVersionJson(url: String): AppUpdateInfo {
        val separator = if (url.contains("?")) "&" else "?"
        val cacheBustedUrl = "${url}${separator}t=${System.currentTimeMillis()}"
        val bodyStr = SafeUrlValidator.fetchAllowlistedUpdateFeed(
            baseClient = okHttpClient,
            initialRawUrl = cacheBustedUrl,
            headers = mapOf(
                "Accept" to "application/json",
                "Cache-Control" to "no-cache, no-store",
                "Pragma" to "no-cache",
            ),
            maxBodyBytes = MAX_MANIFEST_BYTES,
            enforcePublicDns = enforcePublicDnsOnRedirects,
        )

        val json = JSONObject(bodyStr)
        val currentCode = currentVersionCodeProvider()
        val currentName = currentVersionNameProvider()
        val latestCode = json.optInt("latestVersionCode", 0)
        val latestName = json.optString("latestVersionName", "").trim()
        val notes = json.optString("releaseNotes", "Bug fixes and improvements.")
        val rawDownloadUrl = json.optString("downloadUrl", "").trim()
        val sha256 = json.optString("sha256", "").trim()
        val signature = json.optString("signature", "").trim()

        val verification = UpdateManifestVerifier.verify(
            versionCode = latestCode,
            versionName = latestName,
            downloadUrl = rawDownloadUrl,
            sha256 = sha256,
            signatureBase64 = signature,
            configuredPublicKeyBase64 = manifestPublicKeyProvider(),
            currentVersionCode = currentCode,
            requireUpgrade = false,
            allowUnsignedInDev = isUnsignedDevModeAllowed(),
        )
        if (verification is UpdateManifestVerifier.VerificationResult.Rejected) {
            throw SecurityException(verification.reason)
        }

        val isNewer = latestCode > currentCode || compareSemVer(latestName, currentName) > 0
        val resolvedUrl = if (!isNewer) {
            ""
        } else {
            normalizeDestinationUrl(rawDownloadUrl)
        }

        return AppUpdateInfo(
            latestVersionCode = latestCode,
            latestVersionName = latestName,
            releaseNotes = notes,
            downloadUrl = resolvedUrl,
            isUpdateAvailable = isNewer && resolvedUrl.isNotBlank(),
            isSignatureVerified = verification is UpdateManifestVerifier.VerificationResult.VerifiedSigned,
            sha256 = sha256.lowercase(),
        )
    }

    suspend fun resolveDirectDownloadUrl(rawUrl: String): String = withContext(Dispatchers.IO) {
        normalizeDestinationUrl(rawUrl)
    }

    private fun normalizeDestinationUrl(rawUrl: String): String =
        resolveOfficialDestinationUrl(rawUrl)

    internal fun fetchFromGitHubReleases(owner: String, repo: String): AppUpdateInfo {
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val bodyStr = SafeUrlValidator.fetchAllowlistedUpdateFeed(
            baseClient = okHttpClient,
            initialRawUrl = apiUrl,
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "JH-Music-Android/${currentVersionNameProvider()}",
            ),
            maxBodyBytes = MAX_GITHUB_RELEASE_BYTES,
            enforcePublicDns = enforcePublicDnsOnRedirects,
        )

        val json = JSONObject(bodyStr)
        val currentCode = currentVersionCodeProvider()
        val currentName = currentVersionNameProvider()
        val tagName = json.optString("tag_name")
            .removePrefix("v")
            .removePrefix("V")
            .trim()
            .ifBlank { currentName }
        val notes = json.optString("body").ifBlank { "New JH Music release available." }
        val isNewer = compareSemVer(tagName, currentName) > 0
        val candidateCode = if (isNewer) currentCode + 1 else currentCode
        val assets = json.optJSONArray("assets")
        var apkAssetUrl = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name")
                val candidateUrl = asset.optString("browser_download_url").trim()
                if (assetName.endsWith(".apk", ignoreCase = true) &&
                    SafeUrlValidator.isAllowedUpdateDownloadUrl(candidateUrl)
                ) {
                    apkAssetUrl = candidateUrl
                    break
                }
            }
        }
        val downloadUrl = apkAssetUrl.ifBlank { DIRECT_GITHUB_APK_URL }

        // GitHub Releases API responses do not carry an authenticated Ed25519 manifest signature.
        // Passing through UpdateManifestVerifier guarantees unsigned GitHub release candidates are
        // ALWAYS rejected in production and whenever UPDATE_MANIFEST_PUBLIC_KEY is configured.
        val verification = UpdateManifestVerifier.verify(
            versionCode = candidateCode,
            versionName = tagName,
            downloadUrl = downloadUrl,
            sha256 = "",
            signatureBase64 = "",
            configuredPublicKeyBase64 = manifestPublicKeyProvider(),
            currentVersionCode = currentCode,
            requireUpgrade = false,
            allowUnsignedInDev = isUnsignedDevModeAllowed(),
        )
        if (verification is UpdateManifestVerifier.VerificationResult.Rejected) {
            throw SecurityException(verification.reason)
        }

        return AppUpdateInfo(
            latestVersionCode = candidateCode,
            latestVersionName = tagName,
            releaseNotes = notes,
            downloadUrl = downloadUrl,
            isUpdateAvailable = isNewer,
            isSignatureVerified = false,
            sha256 = "",
        )
    }

    private fun extractGitHubRepo(input: String): Pair<String, String>? {
        if (input.contains("raw.githubusercontent.com", ignoreCase = true)) return null
        val urlMatch = Regex("""github\.com/([^/\s]+)/([^/\s?#]+)""").find(input)
        if (urlMatch != null) {
            return urlMatch.groupValues[1] to urlMatch.groupValues[2].removeSuffix(".git")
        }
        val shorthand = Regex("""^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$""").matchEntire(input)
        if (shorthand != null) {
            return shorthand.groupValues[1] to shorthand.groupValues[2]
        }
        return null
    }

    private fun compareSemVer(a: String, b: String): Int {
        val partsA = a.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val partsB = b.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    companion object {
        const val OFFICIAL_UPDATE_URL = "https://janiruportfolo.vercel.app/download"
        const val DIRECT_GITHUB_APK_URL =
            "https://github.com/janiruhansaga/Music.app/releases/latest/download/JH-Music-latest.apk"
        const val DEFAULT_APK_DOWNLOAD_URL = OFFICIAL_UPDATE_URL
        internal const val MAX_MANIFEST_BYTES = 128 * 1024
        internal const val MAX_GITHUB_RELEASE_BYTES = 256 * 1024
        private val DEFAULT_FALLBACK_SOURCES = listOf(
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/master/update/version.json",
            "https://janiruportfolo.vercel.app/version.json",
        )

        /**
         * Resolves any allowlisted download URL and automatically migrates retired
         * `janiruhansaga.com` links to the new official download page (`OFFICIAL_UPDATE_URL`).
         */
        fun resolveOfficialDestinationUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank() || !SafeUrlValidator.isAllowedUpdateDownloadUrl(trimmed)) {
                return ""
            }
            val host = SafeUrlValidator.parseCanonicalHttpsUrl(trimmed)?.host?.lowercase().orEmpty()
            if (host == "janiruhansaga.com" || host == "www.janiruhansaga.com") {
                return OFFICIAL_UPDATE_URL
            }
            return trimmed
        }
    }
}
