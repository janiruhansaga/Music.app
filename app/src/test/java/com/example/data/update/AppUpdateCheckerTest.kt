package com.example.data.update

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    private val checker = AppUpdateChecker(OkHttpClient())

    @Test
    fun pickHighestUpdate_selectsOnlySingleLatestVersionAcrossStaleAndFreshSources() {
        val staleFirestore = AppUpdateInfo(
            latestVersionCode = 39,
            latestVersionName = "1.9.4",
            releaseNotes = "Old Firestore broadcast",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )
        val websiteManifest = AppUpdateInfo(
            latestVersionCode = 42,
            latestVersionName = "1.9.7",
            releaseNotes = "Website manifest",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )
        val githubLatest = AppUpdateInfo(
            latestVersionCode = 44,
            latestVersionName = "1.9.9",
            releaseNotes = "Latest release",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )

        val picked = checker.pickHighestUpdate(
            listOf(staleFirestore, websiteManifest, githubLatest),
        )

        assertEquals(44, picked?.latestVersionCode)
        assertEquals("1.9.9", picked?.latestVersionName)
        assertEquals("Latest release", picked?.releaseNotes)
    }

    @Test
    fun pickHighestUpdate_ignoresUnavailableOrBlankDownloadCandidates() {
        val unavailableNewer = AppUpdateInfo(
            latestVersionCode = 99,
            latestVersionName = "3.0.0",
            releaseNotes = "Not available",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = false,
        )
        val blankUrlNewer = AppUpdateInfo(
            latestVersionCode = 98,
            latestVersionName = "2.9.0",
            releaseNotes = "Missing url",
            downloadUrl = "",
            isUpdateAvailable = true,
        )
        val validLatest = AppUpdateInfo(
            latestVersionCode = 44,
            latestVersionName = "1.9.9",
            releaseNotes = "Valid latest",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )

        val picked = checker.pickHighestUpdate(
            listOf(unavailableNewer, blankUrlNewer, validLatest),
        )
        assertEquals(validLatest, picked)
        assertNull(checker.pickHighestUpdate(listOf(unavailableNewer, blankUrlNewer)))
    }

    @Test
    fun isNewerVersion_gatesDismissedAndOlderReleasesWhileAllowingStrictlyNewer() {
        // Never dismissed (baseline 0 / empty) -> should show latest
        assertTrue(checker.isNewerVersion(44, "1.9.9", 0, ""))

        // Dismissed 1.9.9 (44) -> older and identical versions must not re-prompt
        assertFalse(checker.isNewerVersion(40, "1.9.5", 44, "1.9.9"))
        assertFalse(checker.isNewerVersion(44, "1.9.9", 44, "1.9.9"))

        // Strictly newer versionName or higher versionCode for same versionName -> should prompt
        assertTrue(checker.isNewerVersion(45, "1.9.9", 44, "1.9.9"))
        assertTrue(checker.isNewerVersion(45, "2.0.0", 44, "1.9.9"))
    }

    @Test
    fun isHigherVersion_prefersHigherSemVerOverSyntheticFallbackCode() {
        val staleGitHubTag = AppUpdateInfo(
            latestVersionCode = 45,
            latestVersionName = "1.9.5",
            releaseNotes = "Old tag with synthetic code",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )
        val actualLatest = AppUpdateInfo(
            latestVersionCode = 44,
            latestVersionName = "1.9.9",
            releaseNotes = "Actual latest",
            downloadUrl = AppUpdateChecker.OFFICIAL_UPDATE_URL,
            isUpdateAvailable = true,
        )

        assertTrue(checker.isHigherVersion(actualLatest, staleGitHubTag))
        assertFalse(checker.isHigherVersion(staleGitHubTag, actualLatest))
        assertEquals(actualLatest, checker.pickHighestUpdate(listOf(staleGitHubTag, actualLatest)))
    }
}
