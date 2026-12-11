package com.example.data.update

import androidx.compose.runtime.Immutable
import com.example.BuildConfig
import com.example.security.SecureEndpointVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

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
 * Policy-safe, invisible In-App Update Checker for JH Music.
 * Automatically checks:
 * 1. Primary website manifest (`https://janiruhansaga.com/version.json`)
 * 2. Repository manifest (`raw.githubusercontent.com/janiruhansaga/Musuc/main|master/update/version.json`)
 * 3. GitHub Releases API (`api.github.com/repos/janiruhansaga/Musuc/releases/latest`)
 *
 * Opens the verified download URL safely in the device browser via `Intent.ACTION_VIEW`
 * (no `REQUEST_INSTALL_PACKAGES` required).
 */
@Singleton
class AppUpdateChecker @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    suspend fun checkForUpdate(feedInput: String = SecureEndpointVault.updateFeedUrl): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val candidates = buildList {
                // 1. Check the primary manifest (update/version.json) first so published updates appear immediately
                val primary = feedInput.trim().ifBlank { SecureEndpointVault.updateFeedUrl }
                if (primary.isNotBlank()) add(primary)
                // 2. Also check live GitHub Releases API (picks up any uploaded .apk filename automatically)
                if ("janiruhansaga/Music.app" !in this) add("janiruhansaga/Music.app")
                DEFAULT_FALLBACK_SOURCES.forEach { src ->
                    if (src !in this) add(src)
                }
            }

            var anySourceSucceeded = false
            var bestAvailable: AppUpdateInfo? = null

            for (source in candidates) {
                val info = runCatching { fetchFromSource(source) }.getOrNull() ?: continue
                anySourceSucceeded = true
                if (info.isUpdateAvailable && info.downloadUrl.isNotBlank()) {
                    if (bestAvailable == null ||
                        info.latestVersionCode > bestAvailable.latestVersionCode ||
                        compareSemVer(info.latestVersionName, bestAvailable.latestVersionName) > 0
                    ) {
                        bestAvailable = info
                    }
                    // Immediately return once a verified, downloadable update is found
                    return@withContext UpdateCheckResult.Available(bestAvailable)
                }
            }

            if (anySourceSucceeded) {
                UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            } else {
                UpdateCheckResult.Error("Unable to check for updates right now. Please try again later.")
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

            // Enforce HTTPS-only download links; if a direct .apk link isn't reachable yet (e.g., different
            // filename on GitHub Releases), gracefully fall back to the live GitHub Release asset or releases/latest
            // instead of silently suppressing the update popup.
            val resolvedUrl = if (!isNewer) {
                ""
            } else if (
                SecureEndpointVault.isSafeHttpsUrl(rawDownloadUrl) &&
                (!rawDownloadUrl.endsWith(".apk", ignoreCase = true) || isUrlReachable(rawDownloadUrl))
            ) {
                rawDownloadUrl
            } else {
                val releaseApk = runCatching {
                    fetchFromGitHubReleases("janiruhansaga", "Music.app").downloadUrl
                }.getOrNull()
                when {
                    !releaseApk.isNullOrBlank() && SecureEndpointVault.isSafeHttpsUrl(releaseApk) -> releaseApk
                    else -> DEFAULT_APK_DOWNLOAD_URL
                }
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

            // Prefer direct .apk asset URL, else fall back to website APK URL
            var downloadUrl = DEFAULT_APK_DOWNLOAD_URL
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val browserUrl = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && browserUrl.isNotBlank()) {
                        downloadUrl = browserUrl
                        break
                    }
                }
            }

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
        private const val DEFAULT_APK_DOWNLOAD_URL =
            "https://github.com/janiruhansaga/Music.app/releases/latest"
        private val DEFAULT_FALLBACK_SOURCES = listOf(
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json",
            "https://raw.githubusercontent.com/janiruhansaga/Music.app/master/update/version.json",
            "janiruhansaga/Music.app",
            "https://raw.githubusercontent.com/janiruhansaga/Musuc/main/update/version.json",
            "janiruhansaga/Musuc",
            "https://janiruhansaga.com/version.json",
        )
    }
}
