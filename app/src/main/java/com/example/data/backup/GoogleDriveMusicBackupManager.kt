package com.example.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.chat.archive.DriveAuthOutcome
import com.example.security.SecureEndpointVault
import com.example.security.SecureNetworkConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

private val Context.musicDriveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jh_music_drive_backup_prefs",
)

enum class DriveBackupFrequency(
    val key: String,
    val label: String,
    val intervalMs: Long,
) {
    DAILY("daily", "Daily", 24L * 60L * 60L * 1000L),
    WEEKLY("weekly", "Weekly", 7L * 24L * 60L * 60L * 1000L),
    MONTHLY("monthly", "Monthly", 30L * 24L * 60L * 60L * 1000L),
    MANUAL_ONLY("manual", "Only when I tap Back Up", Long.MAX_VALUE),
    OFF("off", "Off", Long.MAX_VALUE),
    ;

    val isAutomatic: Boolean
        get() = this == DAILY || this == WEEKLY || this == MONTHLY

    companion object {
        fun fromKey(raw: String?): DriveBackupFrequency =
            entries.firstOrNull { it.key == raw } ?: DAILY
    }
}

data class MusicDriveBackupConfig(
    val driveConnected: Boolean = false,
    val frequency: DriveBackupFrequency = DriveBackupFrequency.DAILY,
    val wifiOnly: Boolean = true,
    val includeSearchHistory: Boolean = true,
    val includePlaylistsAndFavorites: Boolean = true,
    val lastBackupEpochMs: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupHistoryCount: Int = 0,
    val lastBackupSearchCount: Int = 0,
    val lastBackupFavoriteCount: Int = 0,
    val lastBackupPlaylistCount: Int = 0,
    val hasCompletedInitialRestoreCheck: Boolean = false,
)

data class RemoteMusicBackupInfo(
    val fileId: String,
    val fileName: String,
    val sizeBytes: Long,
    val modifiedTimeIso: String,
)

data class RestoredMusicBackupSummary(
    val historyRestored: Int,
    val searchesRestored: Int,
    val favoritesRestored: Int,
    val playlistsRestored: Int,
    val sessionsRestored: Int,
    val fileSizeBytes: Long = 0L,
) {
    val totalItems: Int
        get() = historyRestored + searchesRestored + favoritesRestored + playlistsRestored + sessionsRestored
}

@Serializable
data class BackupTrackDto(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val isFavorite: Boolean = false,
    val addedAt: Long = 0L,
)

@Serializable
data class BackupHistoryEntryDto(
    val track: BackupTrackDto,
    val playedAt: Long,
)

@Serializable
data class BackupSearchDto(
    val query: String,
    val searchedAt: Long,
)

@Serializable
data class BackupListeningSessionDto(
    val songId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val listenedMs: Long,
    val playedAt: Long,
)

@Serializable
data class BackupPlaylistDto(
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val isPublic: Boolean = false,
    val createdAt: Long = 0L,
    val tracks: List<BackupTrackDto> = emptyList(),
)

@Serializable
data class MusicDriveBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val historyEntries: List<BackupHistoryEntryDto> = emptyList(),
    val favoriteTracks: List<BackupTrackDto> = emptyList(),
    val searchHistory: List<BackupSearchDto> = emptyList(),
    val listeningSessions: List<BackupListeningSessionDto> = emptyList(),
    val playlists: List<BackupPlaylistDto> = emptyList(),
) {
    fun hasAnyData(): Boolean =
        historyEntries.isNotEmpty() ||
            favoriteTracks.isNotEmpty() ||
            searchHistory.isNotEmpty() ||
            listeningSessions.isNotEmpty() ||
            playlists.isNotEmpty()
}

/**
 * Manages WhatsApp-style automatic & on-demand Google Drive backup/restore for
 * YouTube-style listening history, search history, JH Wrapped listening sessions,
 * favorites, and custom playlists inside the user's hidden Drive `appDataFolder`.
 *
 * Uses Play Services `AuthorizationClient` (`https://www.googleapis.com/auth/drive.appdata`)
 * and hardened OkHttp Google Drive v3 API calls with zero broad storage permissions.
 */
@Singleton
class GoogleDriveMusicBackupManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {
    private companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val MAX_BACKUP_PAYLOAD_BYTES = 15 * 1024 * 1024 // 15 MB safety guard
        val DRIVE_FILES_API: String get() = SecureEndpointVault.driveFilesEndpoint
        val DRIVE_UPLOAD_API: String get() = SecureEndpointVault.driveUploadEndpoint
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient: OkHttpClient = SecureNetworkConfig.applyHardening(
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS),
    ).build()

    private fun keyConnected(uid: String) = booleanPreferencesKey("music_drive_connected_$uid")
    private fun keyFrequency(uid: String) = stringPreferencesKey("music_drive_freq_$uid")
    private fun keyWifiOnly(uid: String) = booleanPreferencesKey("music_drive_wifi_only_$uid")
    private fun keyIncludeSearch(uid: String) = booleanPreferencesKey("music_drive_inc_search_$uid")
    private fun keyIncludeLib(uid: String) = booleanPreferencesKey("music_drive_inc_lib_$uid")
    private fun keyLastBackupMs(uid: String) = longPreferencesKey("music_drive_last_ms_$uid")
    private fun keyLastBackupBytes(uid: String) = longPreferencesKey("music_drive_last_bytes_$uid")
    private fun keyLastHistoryCount(uid: String) = intPreferencesKey("music_drive_last_hist_$uid")
    private fun keyLastSearchCount(uid: String) = intPreferencesKey("music_drive_last_search_$uid")
    private fun keyLastFavCount(uid: String) = intPreferencesKey("music_drive_last_fav_$uid")
    private fun keyLastPlaylistCount(uid: String) = intPreferencesKey("music_drive_last_pl_$uid")
    private fun keyInitialRestoreDone(uid: String) = booleanPreferencesKey("music_drive_restore_checked_$uid")

    fun observeConfig(uid: String): Flow<MusicDriveBackupConfig> {
        return appContext.musicDriveDataStore.data.map { prefs ->
            MusicDriveBackupConfig(
                driveConnected = prefs[keyConnected(uid)] ?: false,
                frequency = DriveBackupFrequency.fromKey(prefs[keyFrequency(uid)]),
                wifiOnly = prefs[keyWifiOnly(uid)] ?: true,
                includeSearchHistory = prefs[keyIncludeSearch(uid)] ?: true,
                includePlaylistsAndFavorites = prefs[keyIncludeLib(uid)] ?: true,
                lastBackupEpochMs = prefs[keyLastBackupMs(uid)] ?: 0L,
                lastBackupSizeBytes = prefs[keyLastBackupBytes(uid)] ?: 0L,
                lastBackupHistoryCount = prefs[keyLastHistoryCount(uid)] ?: 0,
                lastBackupSearchCount = prefs[keyLastSearchCount(uid)] ?: 0,
                lastBackupFavoriteCount = prefs[keyLastFavCount(uid)] ?: 0,
                lastBackupPlaylistCount = prefs[keyLastPlaylistCount(uid)] ?: 0,
                hasCompletedInitialRestoreCheck = prefs[keyInitialRestoreDone(uid)] ?: false,
            )
        }
    }

    suspend fun getConfig(uid: String): MusicDriveBackupConfig = observeConfig(uid).first()

    suspend fun setFrequency(uid: String, frequency: DriveBackupFrequency) {
        appContext.musicDriveDataStore.edit { it[keyFrequency(uid)] = frequency.key }
    }

    suspend fun setWifiOnly(uid: String, wifiOnly: Boolean) {
        appContext.musicDriveDataStore.edit { it[keyWifiOnly(uid)] = wifiOnly }
    }

    suspend fun setIncludeSearchHistory(uid: String, enabled: Boolean) {
        appContext.musicDriveDataStore.edit { it[keyIncludeSearch(uid)] = enabled }
    }

    suspend fun setIncludePlaylistsAndFavorites(uid: String, enabled: Boolean) {
        appContext.musicDriveDataStore.edit { it[keyIncludeLib(uid)] = enabled }
    }

    suspend fun markDriveConnected(uid: String, connected: Boolean) {
        appContext.musicDriveDataStore.edit { it[keyConnected(uid)] = connected }
    }

    suspend fun markInitialRestoreChecked(uid: String) {
        appContext.musicDriveDataStore.edit { it[keyInitialRestoreDone(uid)] = true }
    }

    /**
     * Evaluates WhatsApp-style auto-backup schedule + Wi-Fi network constraints.
     */
    fun isEligibleForAutoBackupNow(
        config: MusicDriveBackupConfig,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!config.driveConnected) return false
        if (!config.frequency.isAutomatic) return false
        if (config.lastBackupEpochMs > 0L && (nowMs - config.lastBackupEpochMs) < config.frequency.intervalMs) {
            return false
        }
        return isNetworkEligibleForBackup(wifiOnly = config.wifiOnly)
    }

    fun isNetworkEligibleForBackup(wifiOnly: Boolean): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return false
        return if (wifiOnly) {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } else {
            true
        }
    }

    suspend fun requestDriveAuthorization(): DriveAuthOutcome {
        return try {
            val authRequest = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(appContext)
                .authorize(authRequest)
                .await()

            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    DriveAuthOutcome.NeedsUserConsent(pendingIntent)
                } else {
                    DriveAuthOutcome.Failed("Google Drive permission dialog could not be opened.")
                }
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    DriveAuthOutcome.Authorized(token)
                } else {
                    DriveAuthOutcome.Failed("Google Drive did not return an access token. Please try again.")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DriveAuthOutcome.Failed(
                e.localizedMessage ?: "Could not connect to Google Drive. Check Google Play Services.",
            )
        }
    }

    fun extractAccessTokenFromConsentResult(data: Intent?): Result<String> {
        if (data == null) {
            return Result.failure(IllegalStateException("Google Drive permission was cancelled."))
        }
        return try {
            val result = Identity.getAuthorizationClient(appContext)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                Result.success(token)
            } else {
                Result.failure(IllegalStateException("Google Drive authorization did not return a token."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inspectRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<RemoteMusicBackupInfo?> = withContext(Dispatchers.IO) {
        try {
            val found = findBackupFileLocked(accessToken, ownerUid)
            markDriveConnected(ownerUid, true)
            Result.success(found)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadMusicBackup(
        accessToken: String,
        ownerUid: String,
        payload: MusicDriveBackupPayload,
    ): Result<RemoteMusicBackupInfo> = withContext(Dispatchers.IO) {
        try {
            val rawJsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val gzippedBytes = compressGzip(rawJsonBytes)
            val fileName = backupFileNameForUid(ownerUid)
            val existing = findBackupFileLocked(accessToken, ownerUid)

            val uploadedInfo = if (existing != null) {
                patchExistingFile(accessToken, existing.fileId, fileName, gzippedBytes)
            } else {
                createMultipartFile(accessToken, fileName, gzippedBytes)
            }

            appContext.musicDriveDataStore.edit { prefs ->
                prefs[keyConnected(ownerUid)] = true
                prefs[keyLastBackupMs(ownerUid)] = System.currentTimeMillis()
                prefs[keyLastBackupBytes(ownerUid)] = gzippedBytes.size.toLong()
                prefs[keyLastHistoryCount(ownerUid)] = payload.historyEntries.size
                prefs[keyLastSearchCount(ownerUid)] = payload.searchHistory.size
                prefs[keyLastFavCount(ownerUid)] = payload.favoriteTracks.size
                prefs[keyLastPlaylistCount(ownerUid)] = payload.playlists.size
            }

            Result.success(uploadedInfo.copy(sizeBytes = gzippedBytes.size.toLong()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadMusicBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<Pair<MusicDriveBackupPayload, Long>> = withContext(Dispatchers.IO) {
        try {
            val remote = findBackupFileLocked(accessToken, ownerUid)
                ?: return@withContext Result.failure(
                    IllegalStateException("No JH Music history backup was found in your Google Drive yet."),
                )

            val safeId = URLEncoder.encode(remote.fileId, "UTF-8")
            val request = Request.Builder()
                .url("$DRIVE_FILES_API/$safeId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val downloadedBytes = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Google Drive download failed (HTTP ${response.code}).")
                }
                response.body?.bytes()
                    ?: throw IllegalStateException("Google Drive returned an empty backup file.")
            }

            val jsonStr = decompressGzipOrPlain(downloadedBytes)
            val payload = json.decodeFromString<MusicDriveBackupPayload>(jsonStr)

            appContext.musicDriveDataStore.edit { prefs ->
                prefs[keyConnected(ownerUid)] = true
                prefs[keyLastBackupBytes(ownerUid)] = downloadedBytes.size.toLong()
                prefs[keyLastHistoryCount(ownerUid)] = payload.historyEntries.size
                prefs[keyLastSearchCount(ownerUid)] = payload.searchHistory.size
                prefs[keyLastFavCount(ownerUid)] = payload.favoriteTracks.size
                prefs[keyLastPlaylistCount(ownerUid)] = payload.playlists.size
                if ((prefs[keyLastBackupMs(ownerUid)] ?: 0L) == 0L && payload.exportedAtMs > 0L) {
                    prefs[keyLastBackupMs(ownerUid)] = payload.exportedAtMs
                }
            }

            Result.success(payload to downloadedBytes.size.toLong())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val existing = findBackupFileLocked(accessToken, ownerUid)
            if (existing == null) {
                clearBackupStats(ownerUid)
                return@withContext Result.success(false)
            }

            val safeId = URLEncoder.encode(existing.fileId, "UTF-8")
            val request = Request.Builder()
                .url("$DRIVE_FILES_API/$safeId")
                .header("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful && response.code != 404) {
                    throw IllegalStateException("Could not delete Drive backup (HTTP ${response.code}).")
                }
            }

            clearBackupStats(ownerUid)
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun clearBackupStats(ownerUid: String) {
        appContext.musicDriveDataStore.edit { prefs ->
            prefs[keyLastBackupMs(ownerUid)] = 0L
            prefs[keyLastBackupBytes(ownerUid)] = 0L
            prefs[keyLastHistoryCount(ownerUid)] = 0
            prefs[keyLastSearchCount(ownerUid)] = 0
            prefs[keyLastFavCount(ownerUid)] = 0
            prefs[keyLastPlaylistCount(ownerUid)] = 0
        }
    }

    private fun backupFileNameForUid(ownerUid: String): String {
        val safeUid = ownerUid.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
        return "jh_music_history_backup_${safeUid}.json.gz"
    }

    private fun findBackupFileLocked(
        accessToken: String,
        ownerUid: String,
    ): RemoteMusicBackupInfo? {
        val fileName = backupFileNameForUid(ownerUid)
        val q = URLEncoder.encode("name='$fileName' and trashed=false", "UTF-8")
        val fields = URLEncoder.encode("files(id,name,modifiedTime,size)", "UTF-8")
        val url = "$DRIVE_FILES_API?spaces=appDataFolder&q=$q&fields=$fields&pageSize=1"

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        return httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    parseDriveError(bodyStr, "Google Drive lookup failed (HTTP ${response.code})."),
                )
            }
            val root = JSONObject(bodyStr)
            val files = root.optJSONArray("files") ?: return@use null
            if (files.length() == 0) return@use null
            val first = files.getJSONObject(0)
            RemoteMusicBackupInfo(
                fileId = first.optString("id"),
                fileName = first.optString("name", fileName),
                sizeBytes = first.optString("size", "0").toLongOrNull() ?: 0L,
                modifiedTimeIso = first.optString("modifiedTime"),
            )
        }
    }

    private fun createMultipartFile(
        accessToken: String,
        fileName: String,
        payloadBytes: ByteArray,
    ): RemoteMusicBackupInfo {
        val metadataJson = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray().put("appDataFolder"))
        }.toString()

        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(payloadBytes.toRequestBody("application/gzip".toMediaType()))
            .build()

        val fields = URLEncoder.encode("id,name,modifiedTime,size", "UTF-8")
        val request = Request.Builder()
            .url("$DRIVE_UPLOAD_API?uploadType=multipart&fields=$fields")
            .header("Authorization", "Bearer $accessToken")
            .post(multipartBody)
            .build()

        return httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    parseDriveError(bodyStr, "Google Drive backup upload failed (HTTP ${response.code})."),
                )
            }
            val obj = JSONObject(bodyStr)
            RemoteMusicBackupInfo(
                fileId = obj.optString("id"),
                fileName = obj.optString("name", fileName),
                sizeBytes = obj.optString("size", payloadBytes.size.toString()).toLongOrNull()
                    ?: payloadBytes.size.toLong(),
                modifiedTimeIso = obj.optString("modifiedTime"),
            )
        }
    }

    private fun patchExistingFile(
        accessToken: String,
        fileId: String,
        fileName: String,
        payloadBytes: ByteArray,
    ): RemoteMusicBackupInfo {
        val safeId = URLEncoder.encode(fileId, "UTF-8")
        val fields = URLEncoder.encode("id,name,modifiedTime,size", "UTF-8")
        val request = Request.Builder()
            .url("$DRIVE_UPLOAD_API/$safeId?uploadType=media&fields=$fields")
            .header("Authorization", "Bearer $accessToken")
            .patch(payloadBytes.toRequestBody("application/gzip".toMediaType()))
            .build()

        return httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    parseDriveError(bodyStr, "Google Drive backup update failed (HTTP ${response.code})."),
                )
            }
            val obj = JSONObject(bodyStr)
            RemoteMusicBackupInfo(
                fileId = obj.optString("id", fileId),
                fileName = obj.optString("name", fileName),
                sizeBytes = obj.optString("size", payloadBytes.size.toString()).toLongOrNull()
                    ?: payloadBytes.size.toLong(),
                modifiedTimeIso = obj.optString("modifiedTime"),
            )
        }
    }

    private fun compressGzip(rawBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip -> gzip.write(rawBytes) }
        return out.toByteArray()
    }

    private fun decompressGzipOrPlain(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            val out = ByteArrayOutputStream()
            GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = gzip.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > MAX_BACKUP_PAYLOAD_BYTES) {
                        throw IllegalStateException("Backup file exceeds maximum safe size.")
                    }
                    out.write(buffer, 0, read)
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun parseDriveError(bodyStr: String, fallback: String): String {
        return runCatching {
            val errObj = JSONObject(bodyStr).optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
            if (msg.isNotBlank()) "Google Drive: $msg" else fallback
        }.getOrDefault(fallback)
    }
}

fun formatDriveBackupBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.1f KB", kb.coerceAtLeast(0.1))
    val mb = kb / 1024.0
    return String.format("%.2f MB", mb)
}

fun formatDriveBackupTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Never"
    return runCatching {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))
    }.getOrDefault("Recently")
}
