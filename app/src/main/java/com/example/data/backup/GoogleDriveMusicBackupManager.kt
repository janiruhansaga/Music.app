package com.example.data.backup

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.chat.archive.DriveAuthOutcome
import com.example.data.cloud.OperationType
import com.example.data.cloud.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date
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
 * Manages WhatsApp-style automatic & on-demand Google Cloud backup/restore for
 * YouTube-style listening history, search history, JH Wrapped listening sessions,
 * favorites, and custom playlists.
 *
 * Uses the user's existing Google Sign-In (Firebase Auth) and strictly owner-isolated
 * Firestore document `/users/{uid}/backups/music_history` so every user gets instant
 * auto-backup and silent reinstall restore with zero blocked Google Drive OAuth screens.
 */
@Singleton
class GoogleDriveMusicBackupManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {
    private companion object {
        const val BACKUP_DOC_ID = "music_history"
        const val BACKUP_FILE_NAME = "jh_music_history_backup.json.gz"
        const val MAX_BACKUP_PAYLOAD_BYTES = 15 * 1024 * 1024 // 15 MB decompression safety guard
        const val MAX_BASE64_CHARS = 650_000 // Safe margin under 700,000 rule & 1 MiB Firestore doc limit
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id),
        )
    }

    private fun backupDocRef(ownerUid: String): DocumentReference =
        firestore.collection("users")
            .document(ownerUid)
            .collection("backups")
            .document(BACKUP_DOC_ID)

    private fun requireAuthorizedUid(expectedOwnerUid: String): String {
        val currentUid = Firebase.auth.currentUser?.uid
        if (currentUid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google first to use Cloud Backup.")
        }
        if (currentUid != expectedOwnerUid) {
            throw IllegalStateException("Signed-in Google account does not match backup owner.")
        }
        return currentUid
    }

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

    /**
     * Authorizes Cloud Backup instantly via the user's existing Firebase Google Sign-In.
     * No external Google Drive OAuth verification popup is ever shown.
     */
    suspend fun requestDriveAuthorization(): DriveAuthOutcome {
        val uid = Firebase.auth.currentUser?.uid
        return if (!uid.isNullOrBlank()) {
            DriveAuthOutcome.Authorized(uid)
        } else {
            DriveAuthOutcome.Failed("Please sign in with Google first to connect Cloud Backup.")
        }
    }

    fun extractAccessTokenFromConsentResult(data: Intent?): Result<String> {
        val uid = Firebase.auth.currentUser?.uid
        return if (!uid.isNullOrBlank()) {
            Result.success(uid)
        } else {
            Result.failure(IllegalStateException("Please sign in with Google first."))
        }
    }

    suspend fun inspectRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<RemoteMusicBackupInfo?> = withContext(Dispatchers.IO) {
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val snap = docRef.get().await()
            markDriveConnected(uid, true)

            if (!snap.exists()) {
                return@withContext Result.success(null)
            }

            val sizeBytes = snap.getLong("sizeBytes") ?: 0L
            val updatedAtMs = snap.getTimestamp("updatedAt")?.toDate()?.time ?: System.currentTimeMillis()
            val historyCount = snap.getLong("historyCount")?.toInt() ?: 0
            val searchCount = snap.getLong("searchCount")?.toInt() ?: 0
            val favoriteCount = snap.getLong("favoriteCount")?.toInt() ?: 0
            val playlistCount = snap.getLong("playlistCount")?.toInt() ?: 0

            appContext.musicDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                if (updatedAtMs > 0L) prefs[keyLastBackupMs(uid)] = updatedAtMs
                prefs[keyLastBackupBytes(uid)] = sizeBytes
                prefs[keyLastHistoryCount(uid)] = historyCount
                prefs[keyLastSearchCount(uid)] = searchCount
                prefs[keyLastFavCount(uid)] = favoriteCount
                prefs[keyLastPlaylistCount(uid)] = playlistCount
            }

            Result.success(
                RemoteMusicBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = BACKUP_FILE_NAME,
                    sizeBytes = sizeBytes,
                    modifiedTimeIso = Date(updatedAtMs).toString(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun uploadMusicBackup(
        accessToken: String,
        ownerUid: String,
        payload: MusicDriveBackupPayload,
    ): Result<RemoteMusicBackupInfo> = withContext(Dispatchers.IO) {
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val encoded = encodePayloadWithinLimit(payload)
            val trimmedPayload = encoded.payload
            val compressedSizeBytes = encoded.compressedSizeBytes
            val totalItems = (
                trimmedPayload.historyEntries.size +
                    trimmedPayload.searchHistory.size +
                    trimmedPayload.favoriteTracks.size +
                    trimmedPayload.playlists.size +
                    trimmedPayload.listeningSessions.size
                ).coerceIn(0, 50_000)

            val existingSnap = docRef.get().await()
            val mutableFields = hashMapOf<String, Any>(
                "schemaVersion" to trimmedPayload.schemaVersion.coerceIn(1, 10),
                "payloadBase64" to encoded.payloadBase64,
                "sizeBytes" to compressedSizeBytes.coerceIn(0L, 1_000_000L),
                "itemCount" to totalItems,
                "historyCount" to trimmedPayload.historyEntries.size.coerceIn(0, 50_000),
                "searchCount" to trimmedPayload.searchHistory.size.coerceIn(0, 50_000),
                "favoriteCount" to trimmedPayload.favoriteTracks.size.coerceIn(0, 50_000),
                "playlistCount" to trimmedPayload.playlists.size.coerceIn(0, 50_000),
                "encrypted" to false,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            if (existingSnap.exists()) {
                docRef.update(mutableFields).await()
            } else {
                val createFields = HashMap<String, Any>(mutableFields).apply {
                    put("userId", uid)
                    put("backupType", BACKUP_DOC_ID)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createFields).await()
            }

            val nowMs = System.currentTimeMillis()
            appContext.musicDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                prefs[keyLastBackupMs(uid)] = nowMs
                prefs[keyLastBackupBytes(uid)] = compressedSizeBytes
                prefs[keyLastHistoryCount(uid)] = trimmedPayload.historyEntries.size
                prefs[keyLastSearchCount(uid)] = trimmedPayload.searchHistory.size
                prefs[keyLastFavCount(uid)] = trimmedPayload.favoriteTracks.size
                prefs[keyLastPlaylistCount(uid)] = trimmedPayload.playlists.size
            }

            Result.success(
                RemoteMusicBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = BACKUP_FILE_NAME,
                    sizeBytes = compressedSizeBytes,
                    modifiedTimeIso = Date(nowMs).toString(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun downloadMusicBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<Pair<MusicDriveBackupPayload, Long>> = withContext(Dispatchers.IO) {
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                return@withContext Result.failure(
                    IllegalStateException("No JH Music history backup was found in your Google Cloud yet."),
                )
            }

            val payloadBase64 = snap.getString("payloadBase64").orEmpty()
            if (payloadBase64.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Cloud backup payload is empty."),
                )
            }

            val downloadedBytes = Base64.decode(payloadBase64, Base64.DEFAULT)
            val jsonStr = decompressGzipOrPlain(downloadedBytes)
            val payload = json.decodeFromString<MusicDriveBackupPayload>(jsonStr)
            val updatedAtMs = snap.getTimestamp("updatedAt")?.toDate()?.time ?: payload.exportedAtMs

            appContext.musicDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                prefs[keyLastBackupBytes(uid)] = downloadedBytes.size.toLong()
                prefs[keyLastHistoryCount(uid)] = payload.historyEntries.size
                prefs[keyLastSearchCount(uid)] = payload.searchHistory.size
                prefs[keyLastFavCount(uid)] = payload.favoriteTracks.size
                prefs[keyLastPlaylistCount(uid)] = payload.playlists.size
                if (updatedAtMs > 0L) {
                    prefs[keyLastBackupMs(uid)] = updatedAtMs
                }
            }

            Result.success(payload to downloadedBytes.size.toLong())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                clearBackupStats(uid)
                return@withContext Result.success(false)
            }

            docRef.delete().await()
            clearBackupStats(uid)
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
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

    private data class EncodedBackup(
        val payload: MusicDriveBackupPayload,
        val payloadBase64: String,
        val compressedSizeBytes: Long,
    )

    private fun encodePayloadWithinLimit(initial: MusicDriveBackupPayload): EncodedBackup {
        var candidate = initial
        repeat(6) {
            val rawJsonBytes = json.encodeToString(candidate).toByteArray(Charsets.UTF_8)
            val gzippedBytes = compressGzip(rawJsonBytes)
            val base64 = Base64.encodeToString(gzippedBytes, Base64.NO_WRAP)
            if (base64.length <= MAX_BASE64_CHARS) {
                return EncodedBackup(
                    payload = candidate,
                    payloadBase64 = base64,
                    compressedSizeBytes = gzippedBytes.size.toLong(),
                )
            }
            candidate = candidate.copy(
                listeningSessions = candidate.listeningSessions.take((candidate.listeningSessions.size / 2).coerceAtLeast(50)),
                historyEntries = candidate.historyEntries.take((candidate.historyEntries.size * 3 / 4).coerceAtLeast(100)),
                searchHistory = candidate.searchHistory.take((candidate.searchHistory.size * 3 / 4).coerceAtLeast(50)),
            )
        }
        val finalRaw = json.encodeToString(candidate).toByteArray(Charsets.UTF_8)
        val finalGzip = compressGzip(finalRaw)
        val finalBase64 = Base64.encodeToString(finalGzip, Base64.NO_WRAP)
        if (finalBase64.length > MAX_BASE64_CHARS) {
            throw IllegalStateException("Backup payload is too large for a single cloud snapshot.")
        }
        return EncodedBackup(
            payload = candidate,
            payloadBase64 = finalBase64,
            compressedSizeBytes = finalGzip.size.toLong(),
        )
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
