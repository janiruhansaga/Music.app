package com.example.chat.archive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.SecureEndpointVault
import com.example.security.SecureNetworkConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private val Context.chatDriveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jh_chat_drive_backup_prefs",
)

data class ChatDriveBackupConfig(
    val driveConnected: Boolean = false,
    val autoBackupEnabled: Boolean = true,
    val autoCleanRelayEnabled: Boolean = true,
    val lastBackupEpochMs: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupMessageCount: Int = 0,
    val lastBackupEncrypted: Boolean = false,
)

data class RemoteDriveBackupInfo(
    val fileId: String,
    val fileName: String,
    val sizeBytes: Long,
    val modifiedTimeIso: String,
)

data class RestoredDriveBackupResult(
    val messages: List<ArchivedChatMessageEntity>,
    val fileSizeBytes: Long,
    val wasEncrypted: Boolean,
)

sealed interface DriveAuthOutcome {
    data class Authorized(val accessToken: String) : DriveAuthOutcome
    data class NeedsUserConsent(val pendingIntent: PendingIntent) : DriveAuthOutcome
    data class Failed(val message: String) : DriveAuthOutcome
}

/**
 * Manages real OAuth2 authorization (`https://www.googleapis.com/auth/drive.appdata`) and
 * Google Drive REST v3 backup/restore inside each user's private hidden `appDataFolder`.
 *
 * - Uses the user's own Google Drive storage quota (0 permanent Firebase cost for private chats).
 * - Hidden from other apps and from visible Drive folders; inaccessible to the app developer.
 * - Strictly excludes View-Once photos at every layer.
 */
class GoogleDriveChatBackupManager(
    private val appContext: Context,
) {
    private companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        val DRIVE_FILES_API: String get() = SecureEndpointVault.driveFilesEndpoint
        val DRIVE_UPLOAD_API: String get() = SecureEndpointVault.driveUploadEndpoint
    }

    private val httpClient: OkHttpClient = SecureNetworkConfig.applyHardening(
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS),
    ).build()

    private fun keyConnected(uid: String) = booleanPreferencesKey("drive_connected_$uid")
    private fun keyAutoBackup(uid: String) = booleanPreferencesKey("drive_auto_backup_$uid")
    private fun keyAutoCleanRelay(uid: String) = booleanPreferencesKey("drive_auto_clean_relay_$uid")
    private fun keyLastBackupMs(uid: String) = longPreferencesKey("drive_last_backup_ms_$uid")
    private fun keyLastBackupBytes(uid: String) = longPreferencesKey("drive_last_backup_bytes_$uid")
    private fun keyLastBackupCount(uid: String) = intPreferencesKey("drive_last_backup_count_$uid")
    private fun keyLastBackupEncrypted(uid: String) = booleanPreferencesKey("drive_last_backup_enc_$uid")

    fun observeConfig(uid: String): Flow<ChatDriveBackupConfig> {
        return appContext.chatDriveDataStore.data.map { prefs ->
            ChatDriveBackupConfig(
                driveConnected = prefs[keyConnected(uid)] ?: false,
                autoBackupEnabled = prefs[keyAutoBackup(uid)] ?: true,
                autoCleanRelayEnabled = prefs[keyAutoCleanRelay(uid)] ?: true,
                lastBackupEpochMs = prefs[keyLastBackupMs(uid)] ?: 0L,
                lastBackupSizeBytes = prefs[keyLastBackupBytes(uid)] ?: 0L,
                lastBackupMessageCount = prefs[keyLastBackupCount(uid)] ?: 0,
                lastBackupEncrypted = prefs[keyLastBackupEncrypted(uid)] ?: false,
            )
        }
    }

    suspend fun getConfig(uid: String): ChatDriveBackupConfig = observeConfig(uid).first()

    suspend fun setAutoBackupEnabled(uid: String, enabled: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyAutoBackup(uid)] = enabled }
    }

    suspend fun setAutoCleanRelayEnabled(uid: String, enabled: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyAutoCleanRelay(uid)] = enabled }
    }

    suspend fun markDriveConnected(uid: String, connected: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyConnected(uid)] = connected }
    }

    /**
     * Requests a Google Drive `drive.appdata` OAuth2 access token via Play Services AuthorizationClient.
     * - If the user already consented, returns [DriveAuthOutcome.Authorized] immediately with zero UI.
     * - Otherwise returns [DriveAuthOutcome.NeedsUserConsent] with a [PendingIntent] for Compose to launch.
     */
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

    /**
     * Parses the activity result returned after the user approves the Google Drive consent screen.
     */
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
    ): Result<RemoteDriveBackupInfo?> = withContext(Dispatchers.IO) {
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

    suspend fun uploadBackup(
        accessToken: String,
        ownerUid: String,
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String? = null,
    ): Result<RemoteDriveBackupInfo> = withContext(Dispatchers.IO) {
        try {
            val (encodedBytes, exportedCount) = GoogleDriveBackupCrypto.encodeBackup(
                messages = messages,
                passphrase = passphrase,
            )
            val fileName = GoogleDriveBackupCrypto.backupFileNameForUid(ownerUid)
            val existing = findBackupFileLocked(accessToken, ownerUid)

            val uploadedInfo = if (existing != null) {
                patchExistingFile(accessToken, existing.fileId, fileName, encodedBytes)
            } else {
                createMultipartFile(accessToken, fileName, encodedBytes)
            }

            val isEncrypted = !passphrase.isNullOrBlank()
            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(ownerUid)] = true
                prefs[keyLastBackupMs(ownerUid)] = System.currentTimeMillis()
                prefs[keyLastBackupBytes(ownerUid)] = encodedBytes.size.toLong()
                prefs[keyLastBackupCount(ownerUid)] = exportedCount
                prefs[keyLastBackupEncrypted(ownerUid)] = isEncrypted
            }

            Result.success(uploadedInfo.copy(sizeBytes = encodedBytes.size.toLong()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreBackup(
        accessToken: String,
        ownerUid: String,
        passphrase: String? = null,
    ): Result<RestoredDriveBackupResult> = withContext(Dispatchers.IO) {
        try {
            val remote = findBackupFileLocked(accessToken, ownerUid)
                ?: return@withContext Result.failure(
                    IllegalStateException("No JH Music chat backup was found in your Google Drive yet."),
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

            val (decodedMessages, wasEncrypted) = GoogleDriveBackupCrypto.decodeBackup(
                bytes = downloadedBytes,
                ownerUid = ownerUid,
                passphrase = passphrase,
            )

            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(ownerUid)] = true
                prefs[keyLastBackupBytes(ownerUid)] = downloadedBytes.size.toLong()
                prefs[keyLastBackupCount(ownerUid)] = decodedMessages.size
                prefs[keyLastBackupEncrypted(ownerUid)] = wasEncrypted
            }

            Result.success(
                RestoredDriveBackupResult(
                    messages = decodedMessages,
                    fileSizeBytes = downloadedBytes.size.toLong(),
                    wasEncrypted = wasEncrypted,
                ),
            )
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
                appContext.chatDriveDataStore.edit { prefs ->
                    prefs[keyLastBackupMs(ownerUid)] = 0L
                    prefs[keyLastBackupBytes(ownerUid)] = 0L
                    prefs[keyLastBackupCount(ownerUid)] = 0
                }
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

            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyLastBackupMs(ownerUid)] = 0L
                prefs[keyLastBackupBytes(ownerUid)] = 0L
                prefs[keyLastBackupCount(ownerUid)] = 0
                prefs[keyLastBackupEncrypted(ownerUid)] = false
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun findBackupFileLocked(
        accessToken: String,
        ownerUid: String,
    ): RemoteDriveBackupInfo? {
        val fileName = GoogleDriveBackupCrypto.backupFileNameForUid(ownerUid)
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
            RemoteDriveBackupInfo(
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
    ): RemoteDriveBackupInfo {
        val metadataJson = JSONObject().apply {
            put("name", fileName)
            put("parents", org.json.JSONArray().put("appDataFolder"))
        }.toString()

        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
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
            RemoteDriveBackupInfo(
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
    ): RemoteDriveBackupInfo {
        val safeId = URLEncoder.encode(fileId, "UTF-8")
        val fields = URLEncoder.encode("id,name,modifiedTime,size", "UTF-8")
        val request = Request.Builder()
            .url("$DRIVE_UPLOAD_API/$safeId?uploadType=media&fields=$fields")
            .header("Authorization", "Bearer $accessToken")
            .patch(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()

        return httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    parseDriveError(bodyStr, "Google Drive backup update failed (HTTP ${response.code})."),
                )
            }
            val obj = JSONObject(bodyStr)
            RemoteDriveBackupInfo(
                fileId = obj.optString("id", fileId),
                fileName = obj.optString("name", fileName),
                sizeBytes = obj.optString("size", payloadBytes.size.toString()).toLongOrNull()
                    ?: payloadBytes.size.toLong(),
                modifiedTimeIso = obj.optString("modifiedTime"),
            )
        }
    }

    private fun parseDriveError(bodyStr: String, fallback: String): String {
        return runCatching {
            val errObj = JSONObject(bodyStr).optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
            if (msg.isNotBlank()) "Google Drive: $msg" else fallback
        }.getOrDefault(fallback)
    }
}
