package com.example.data.update

import androidx.compose.runtime.Immutable
import com.example.BuildConfig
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
 * Policy-safe In-App Update Checker.
 * Supports:
 * 1. Any custom website `version.json` URL (e.g. `https://yoursite.com/jh-music/version.json`)
 * 2. GitHub raw `version.json` URL
 * 3. GitHub repository shorthand `owner/repo` or GitHub URL (automatically checks GitHub Releases API `/releases/latest`)
 *
 * Opens the update URL safely in the device browser via `Intent.ACTION_VIEW` (no `REQUEST_INSTALL_PACKAGES` required).
 */
@Singleton
class AppUpdateChecker @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    suspend fun checkForUpdate(feedInput: String = BuildConfig.UPDATE_FEED_URL): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanInput = feedInput.trim().ifBlank { BuildConfig.UPDATE_FEED_URL.trim() }
        if (cleanInput.isBlank()) {
            return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
        }

        runCatching {
            val githubRepo = extractGitHubRepo(cleanInput)
            val info = if (githubRepo != null && !cleanInput.endsWith(".json", ignoreCase = true)) {
                fetchFromGitHubReleases(githubRepo.first, githubRepo.second)
            } else {
                val url = if (cleanInput.startsWith("http://") || cleanInput.startsWith("https://")) {
                    cleanInput
                } else {
                    "https://$cleanInput"
                }
                fetchFromVersionJson(url)
            }

            if (info.isUpdateAvailable && info.downloadUrl.isNotBlank()) {
                UpdateCheckResult.Available(info)
            } else {
                UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }
        }.getOrElse {
            UpdateCheckResult.Error("Unable to check for updates right now. Please try again later.")
        }
    }

    private fun fetchFromVersionJson(url: String): AppUpdateInfo {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Update server returned HTTP ${response.code}")
            }
            val json = JSONObject(response.body?.string().orEmpty())
            val latestCode = json.optInt("latestVersionCode", BuildConfig.VERSION_CODE)
            val latestName = json.optString("latestVersionName", BuildConfig.VERSION_NAME)
            val notes = json.optString("releaseNotes", "Bug fixes and improvements.")
            val downloadUrl = json.optString("downloadUrl", "")

            val isNewer = latestCode > BuildConfig.VERSION_CODE ||
                compareSemVer(latestName, BuildConfig.VERSION_NAME) > 0

            return AppUpdateInfo(
                latestVersionCode = latestCode,
                latestVersionName = latestName,
                releaseNotes = notes,
                downloadUrl = downloadUrl,
                isUpdateAvailable = isNewer,
            )
        }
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
            val tagName = json.optString("tag_name").removePrefix("v").removePrefix("V").ifBlank { BuildConfig.VERSION_NAME }
            val notes = json.optString("body").ifBlank { "New JH Music release available." }
            val htmlUrl = json.optString("html_url")

            // Prefer direct .apk asset URL if attached to the release, otherwise open the release page
            var downloadUrl = htmlUrl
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
}
