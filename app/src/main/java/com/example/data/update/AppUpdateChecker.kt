package com.example.data.update

import androidx.compose.runtime.Immutable
import com.example.BuildConfig
import com.example.data.cloud.CloudAppRelease
import com.example.security.SecureEndpointVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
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
 * Policy-safe In-App Update Checker for JH Music.
 * Automatically checks:
 * 1. Live Firebase Firestore release broadcast (`/app_config/latest_release`)
 * 2. Primary repository manifest (`update/version.json`)
 * 3. GitHub Releases API (`api.github.com/repos/janiruhansaga/Music.app/releases/latest`)
 * 4. Website fallback manifest (`https://janiruhansaga.com/version.json`)
 *
 * Opens the verified download URL safely in the device browser via `Intent.ACTION_VIEW`
 * (no `REQUEST_INSTALL_PACKAGES` required).
 */
@Singleton
class AppUpdateChecker @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    fun evaluateCloudRelease(cloudRelease: CloudAppRelease?): AppUpdateInfo? {
        if (cloudRelease == null) return null
        val versionName = cloudRelease.latestVersionName.trim()
        val rawUrl = cloudRelease.downloadUrl.trim().ifBlank { OFFICIAL_UPDATE_URL }
        if (versionName.isBlank() && cloudRelease.latestVersionCode <= 0) return null
        if (!SecureEndpointVault.isSafeHttpsUrl(rawUrl)) return null
        val downloadUrl = normalizeDestinationUrl(rawUrl)

        val isNewer = cloudRelease.latestVersionCode > BuildConfig.VERSION_CODE ||
            (versionName.isNotBlank() && compareSemVer(versionName, BuildConfig.VERSION_NAME) > 0)

        return AppUpdateInfo(
            latestVersionCode = cloudRelease.latestVersionCode,
            latestVersionName = versionName.ifBlank { BuildConfig.VERSION_NAME },
            releaseNotes = cloudRelease.releaseNotes.ifBlank { "New JH Music update available." },
            downloadUrl = downloadUrl,
            isUpdateAvailable = isNewer,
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
        var best: AppUpdateInfo? = null
        for (info in candidates) {
            if (!info.isUpdateAvailable || info.downloadUrl.isBlank()) continue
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
            var anySourceSucceeded = false
            val validUpdates = mutableListOf<AppUpdateInfo>()

            // 1. Evaluate live Firestore Cloud Broadcast as ONE candidate (do NOT return early,
            // so a stale Firestore broadcast can never mask a newer update in update/version.json)
            val cloudInfo = evaluateCloudRelease(cloudRelease)
            if (cloudInfo != null) {
                anySourceSucceeded = true
                if (cloudInfo.isUpdateAvailable && cloudInfo.downloadUrl.isNotBlank()) {
                    val directUrl = resolveDirectDownloadUrlBlocking(cloudInfo.downloadUrl)
                    validUpdates += cloudInfo.copy(downloadUrl = directUrl)
                }
            }

            val candidates = buildList {
                val primary = feedInput.trim().ifBlank { SecureEndpointVault.updateFeedUrl }
                if (primary.isNotBlank()) add(primary)
                if ("janiruhansaga/Music.app" !in this) add("janiruhansaga/Music.app")
                DEFAULT_FALLBACK_SOURCES.forEach { src ->
                    if (src !in this) add(src)
                }
            }

            var sawNetworkOffline = false
            var sawSslError = false
            var sawHttp404 = false
            var lastErrorDetail: String? = null

            // 2. Query all remote update feeds in parallel and pick strictly the SINGLE highest version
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
                            lastErrorDetail = err.message
                        }
                        else -> {
                            val msg = err?.message.orEmpty()
                            if (msg.contains("HTTP 404")) sawHttp404 = true
                            if (msg.isNotBlank()) lastErrorDetail = msg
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
                UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            } else {
                val friendlyError = when {
                    sawHttp404 ->
                        "Update feed not reachable (HTTP 404). Make sure the GitHub repo is public or broadcast an update in Cloud Settings."
                    sawSslError ->
                        "Secure connection failed while checking updates (${lastErrorDetail ?: "TLS error"})."
                    sawNetworkOffline ->
                        "No internet connection. Please check your network and try again."
                    else ->
                        "Unable to check for updates right now. Please try again later."
                }
                UpdateCheckResult.Error(friendlyError)
            }
        }

    private fun fetchFromSource(cleanInput: String): AppUpdateInfo {
        val githubRepo = extractGitHubRepo(cleanInput)
        return if (githubRepo != null && !cleanInput.endsWith(".json", ignoreCase = true)) {
            fetchFromGitHubReleases(githubRepo.first, githubRepo.second)
        } else {
            val normalized = if (cleanInput.startsWith("https://", ignoreCase = true)) {
                cleanInput
            } else if (cleanInput.startsWith("http://", ignoreCase = true)) {
                throw SecurityException("Cleartext HTTP update feeds are blocked. Use HTTPS.")
            } else {
                "https://$cleanInput"
            }
            if (!SecureEndpointVault.isSafeHttpsUrl(normalized)) {
                throw SecurityException("Rejected unsafe update feed URL.")
            }
            fetchFromVersionJson(normalized)
        }
    }

    private fun fetchFromVersionJson(url: String): AppUpdateInfo {
        val separator = if (url.contains("?")) "&" else "?"
        val cacheBustedUrl = "${url}${separator}t=${System.currentTimeMillis()}"
        val request = Request.Builder()
            .url(cacheBustedUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Update server returned HTTP ${response.code}")
            }
            val json = JSONObject(response.body?.string().orEmpty())
            val latestCode = json.optInt("latestVersionCode", BuildConfig.VERSION_CODE)
            val latestName = json.optString("latestVersionName", BuildConfig.VERSION_NAME)
            val notes = json.optString("releaseNotes", "Bug fixes and improvements.")
            val rawDownloadUrl = json.optString("downloadUrl", "")
                .ifBlank { DEFAULT_APK_DOWNLOAD_URL }

            val isNewer = latestCode > BuildConfig.VERSION_CODE ||
                compareSemVer(latestName, BuildConfig.VERSION_NAME) > 0

            // Enforce HTTPS-only update destination URLs and never redirect users to GitHub.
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
            )
        }
    }

    suspend fun resolveDirectDownloadUrl(rawUrl: String): String = withContext(Dispatchers.IO) {
        normalizeDestinationUrl(rawUrl)
    }

    private fun resolveDirectDownloadUrlBlocking(rawUrl: String): String {
        return normalizeDestinationUrl(rawUrl)
    }

    private fun normalizeDestinationUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || !SecureEndpointVault.isSafeHttpsUrl(trimmed)) {
            return OFFICIAL_UPDATE_URL
        }
        // Prevent redirecting end-users to GitHub pages/releases; route them to the official website.
        if (isGitHubHostUrl(trimmed)) {
            return OFFICIAL_UPDATE_URL
        }
        return trimmed
    }

    private fun isGitHubHostUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("://github.com/") ||
            lower.contains("://www.github.com/") ||
            lower.contains("://raw.githubusercontent.com/") ||
            lower.contains("://objects.githubusercontent.com/") ||
            lower.contains("://api.github.com/")
    }

    private fun isUrlReachable(url: String): Boolean {
        return runCatching {
            val headRequest = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "JH-Music-Android/${BuildConfig.VERSION_NAME}")
                .build()
            val headCode = okHttpClient.newCall(headRequest).execute().use { it.code }
            if (headCode in 200..399) return@runCatching true
            if (headCode != 405) return@runCatching false

            val rangeRequest = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
                .header("User-Agent", "JH-Music-Android/${BuildConfig.VERSION_NAME}")
                .build()
            okHttpClient.newCall(rangeRequest).execute().use { resp ->
                resp.code in 200..399
            }
        }.getOrDefault(false)
    }

    private fun fetchFromGitHubReleases(owner: String, repo: String): AppUpdateInfo {
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "JH-Music-Android/${BuildConfig.VERSION_NAME}")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub Releases returned HTTP ${response.code}")
            }
            val json = JSONObject(response.body?.string().orEmpty())
            val tagName = json.optString("tag_name")
                .removePrefix("v")
                .removePrefix("V")
                .ifBlank { BuildConfig.VERSION_NAME }
            val notes = json.optString("body").ifBlank { "New JH Music release available." }

            // Always route update action to the official website instead of GitHub Releases
            val downloadUrl = OFFICIAL_UPDATE_URL

            val isNewer = compareSemVer(tagName, BuildConfig.VERSION_NAME) > 0
            return AppUpdateInfo(
                latestVersionCode = if (isNewer) BuildConfig.VERSION_CODE + 1 else BuildConfig.VERSION_CODE,
                latestVersionName = tagName,
                releaseNotes = notes,
                downloadUrl = downloadUrl,
                isUpdateAvailable = isNewer,
            )
        }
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
        const val OFFICIAL_UPDATE_URL = "https://janiruhansaga.com"
        const val DEFAULT_APK_DOWNLOAD_URL = OFFICIAL_UPDATE_URL
        private val DEFAULT_FALLBACK_SOURCES = listOf(
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/master/update/version.json",
            "https://janiruhansaga.com/version.json",
            "janiruhansaga/Music.app",
        )
    }
}
