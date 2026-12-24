package com.example.chat.archive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.chat.ChatMessageType
import com.example.data.cloud.OperationType
import com.example.data.cloud.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Date

private val Context.chatDriveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jh_chat_drive_backup_prefs",
)

data class ChatDriveBackupConfig(
    val driveConnected: Boolean = false,
    val autoBackupEnabled: Boolean = true,
    val autoCleanRelayEnabled: Boolean = true,
    val includePhotosAndGifs: Boolean = true,
    val includeVoiceNotes: Boolean = true,
    val lastBackupEpochMs: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupMessageCount: Int = 0,
    val lastBackupPhotoGifCount: Int = 0,
    val lastBackupVoiceCount: Int = 0,
    val lastBackupEncrypted: Boolean = false,
)

data class RemoteDriveBackupInfo(
    val fileId: String,
    val fileName: String,
    val sizeBytes: Long,
    val modifiedTimeIso: String,
    val messageCount: Int = 0,
    val includedPhotoGifCount: Int = 0,
    val includedVoiceCount: Int = 0,
    val ownerUid: String = "",
    val updatedAtMs: Long = 0L,
    val encrypted: Boolean = false,
    val schemaVersion: Int = 2,
    val backupFormatVersion: String = "",
    val hasMediaCountsMetadata: Boolean = true,
    val integrityVerified: Boolean = true,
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

internal data class RemoteBackupDocData(
    val exists: Boolean,
    val userId: String = "",
    val schemaVersion: Int? = null,
    val backupFormatVersion: String? = null,
    val payloadBase64: String? = null,
    val sizeBytes: Long? = null,
    val itemCount: Int? = null,
    val photoGifCount: Int? = null,
    val voiceCount: Int? = null,
    val encrypted: Boolean? = null,
    val integrityVerified: Boolean? = null,
    val createdAtMs: Long? = null,
    val updatedAtMs: Long? = null,
)

internal interface RemoteChatBackupStore {
    suspend fun getMetadataDoc(ownerUid: String): RemoteBackupDocData
    suspend fun getArchiveDoc(ownerUid: String): RemoteBackupDocData
    suspend fun saveArchiveDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean)
    suspend fun saveMetadataDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean)
    suspend fun deleteArchiveDoc(ownerUid: String)
    suspend fun deleteMetadataDoc(ownerUid: String)
    fun archivePath(ownerUid: String): String
    fun metadataPath(ownerUid: String): String
}

private class FirestoreRemoteChatBackupStore(
    private val appContext: Context,
) : RemoteChatBackupStore {

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id),
        )
    }

    private fun docRef(ownerUid: String, docId: String): DocumentReference =
        firestore.collection("users")
            .document(ownerUid)
            .collection("backups")
            .document(docId)

    private fun DocumentSnapshot.toRemoteBackupDocData(): RemoteBackupDocData {
        if (!exists()) return RemoteBackupDocData(exists = false)
        return RemoteBackupDocData(
            exists = true,
            userId = getString("userId").orEmpty(),
            schemaVersion = getLong("schemaVersion")?.toInt(),
            backupFormatVersion = getString("backupFormatVersion"),
            payloadBase64 = getString("payloadBase64"),
            sizeBytes = getLong("sizeBytes"),
            itemCount = getLong("itemCount")?.toInt(),
            photoGifCount = getLong("photoGifCount")?.toInt(),
            voiceCount = getLong("voiceCount")?.toInt(),
            encrypted = getBoolean("encrypted"),
            integrityVerified = getBoolean("integrityVerified"),
            createdAtMs = getTimestamp("createdAt")?.toDate()?.time,
            updatedAtMs = getTimestamp("updatedAt")?.toDate()?.time,
        )
    }

    override suspend fun getMetadataDoc(ownerUid: String): RemoteBackupDocData =
        docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_META_DOC_ID).get().await().toRemoteBackupDocData()

    override suspend fun getArchiveDoc(ownerUid: String): RemoteBackupDocData =
        docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_DOC_ID).get().await().toRemoteBackupDocData()

    override suspend fun saveArchiveDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean) {
        val ref = docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_DOC_ID)
        if (exists) ref.update(fields).await() else ref.set(fields).await()
    }

    override suspend fun saveMetadataDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean) {
        val ref = docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_META_DOC_ID)
        if (exists) ref.update(fields).await() else ref.set(fields).await()
    }

    override suspend fun deleteArchiveDoc(ownerUid: String) {
        docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_DOC_ID).delete().await()
    }

    override suspend fun deleteMetadataDoc(ownerUid: String) {
        docRef(ownerUid, GoogleDriveChatBackupManager.BACKUP_META_DOC_ID).delete().await()
    }

    override fun archivePath(ownerUid: String): String =
        "users/$ownerUid/backups/${GoogleDriveChatBackupManager.BACKUP_DOC_ID}"

    override fun metadataPath(ownerUid: String): String =
        "users/$ownerUid/backups/${GoogleDriveChatBackupManager.BACKUP_META_DOC_ID}"
}

/**
 * Manages owner-isolated account-based cloud backup & restore for private chat archives
 * at `/users/{uid}/backups/chat_archive` with a dedicated lightweight metadata record at
 * `/users/{uid}/backups/chat_archive_meta` bound to the authenticated Firebase UID.
 *
 * Security & durability invariants:
 * - Strictly bound to authenticated Firebase UID (verified both client-side and in Firestore rules).
 * - Fresh-device metadata inspection reads ONLY `/users/{uid}/backups/chat_archive_meta` without
 *   downloading the full encrypted backup payload, falling back gracefully to older `chat_archive`
 *   documents created before metadata separation existed.
 * - Never relies on local DataStore preferences to populate remote backup counts.
 * - Anti-downgrade guard (client + server-side Firestore rules): refuses to overwrite an encrypted
 *   remote backup with plaintext.
 * - Preserves cloud backups across uninstall, device change, clear data, and sign-out.
 * - Tracks per-(UID, timestamp) Restore Available prompt dismissal so users are never nagged
 *   repeatedly while keeping Manual Restore available anytime.
 * - Strictly excludes View-Once photos at every layer.
 */
class GoogleDriveChatBackupManager internal constructor(
    private val appContext: Context,
    private val remoteStore: RemoteChatBackupStore,
    private val currentUidProvider: () -> String?,
) {
    constructor(appContext: Context) : this(
        appContext = appContext,
        remoteStore = FirestoreRemoteChatBackupStore(appContext),
        currentUidProvider = { Firebase.auth.currentUser?.uid },
    )

    internal companion object {
        const val BACKUP_DOC_ID = "chat_archive"
        const val BACKUP_META_DOC_ID = "chat_archive_meta"
        const val MAX_BASE64_CHARS = 650_000 // Safe margin under 700,000 rule & 1 MiB Firestore doc limit
    }

    private fun requireAuthorizedUid(expectedOwnerUid: String): String {
        val currentUid = currentUidProvider()
        if (currentUid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google first to use Cloud Backup.")
        }
        if (currentUid != expectedOwnerUid) {
            throw IllegalStateException("Signed-in Google account does not match backup owner.")
        }
        return currentUid
    }

    private fun keyConnected(uid: String) = booleanPreferencesKey("drive_connected_$uid")
    private fun keyAutoBackup(uid: String) = booleanPreferencesKey("drive_auto_backup_$uid")
    private fun keyAutoCleanRelay(uid: String) = booleanPreferencesKey("drive_auto_clean_relay_$uid")
    private fun keyIncludePhotos(uid: String) = booleanPreferencesKey("drive_include_photos_$uid")
    private fun keyIncludeVoice(uid: String) = booleanPreferencesKey("drive_include_voice_$uid")
    private fun keyLastBackupMs(uid: String) = longPreferencesKey("drive_last_backup_ms_$uid")
    private fun keyLastBackupBytes(uid: String) = longPreferencesKey("drive_last_backup_bytes_$uid")
    private fun keyLastBackupCount(uid: String) = intPreferencesKey("drive_last_backup_count_$uid")
    private fun keyLastBackupPhotos(uid: String) = intPreferencesKey("drive_last_backup_photos_$uid")
    private fun keyLastBackupVoice(uid: String) = intPreferencesKey("drive_last_backup_voice_$uid")
    private fun keyLastBackupEncrypted(uid: String) = booleanPreferencesKey("drive_last_backup_enc_$uid")
    private fun keyDismissedRestoreTs(uid: String) = longPreferencesKey("drive_dismissed_restore_ts_$uid")

    fun observeConfig(uid: String): Flow<ChatDriveBackupConfig> {
        return appContext.chatDriveDataStore.data.map { prefs ->
            ChatDriveBackupConfig(
                driveConnected = prefs[keyConnected(uid)] ?: false,
                autoBackupEnabled = prefs[keyAutoBackup(uid)] ?: true,
                autoCleanRelayEnabled = prefs[keyAutoCleanRelay(uid)] ?: true,
                includePhotosAndGifs = prefs[keyIncludePhotos(uid)] ?: true,
                includeVoiceNotes = prefs[keyIncludeVoice(uid)] ?: true,
                lastBackupEpochMs = prefs[keyLastBackupMs(uid)] ?: 0L,
                lastBackupSizeBytes = prefs[keyLastBackupBytes(uid)] ?: 0L,
                lastBackupMessageCount = prefs[keyLastBackupCount(uid)] ?: 0,
                lastBackupPhotoGifCount = prefs[keyLastBackupPhotos(uid)] ?: 0,
                lastBackupVoiceCount = prefs[keyLastBackupVoice(uid)] ?: 0,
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

    suspend fun setIncludePhotosAndGifs(uid: String, enabled: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyIncludePhotos(uid)] = enabled }
    }

    suspend fun setIncludeVoiceNotes(uid: String, enabled: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyIncludeVoice(uid)] = enabled }
    }

    suspend fun markDriveConnected(uid: String, connected: Boolean) {
        appContext.chatDriveDataStore.edit { it[keyConnected(uid)] = connected }
    }

    suspend fun wasRestorePromptDismissed(uid: String, backupTimestampMs: Long): Boolean {
        if (uid.isBlank() || backupTimestampMs <= 0L) return false
        val dismissedTs = appContext.chatDriveDataStore.data.first()[keyDismissedRestoreTs(uid)] ?: 0L
        return dismissedTs == backupTimestampMs
    }

    suspend fun markRestorePromptDismissed(uid: String, backupTimestampMs: Long) {
        if (uid.isBlank() || backupTimestampMs <= 0L) return
        appContext.chatDriveDataStore.edit { it[keyDismissedRestoreTs(uid)] = backupTimestampMs }
    }

    suspend fun clearRestorePromptDismissal(uid: String) {
        if (uid.isBlank()) return
        appContext.chatDriveDataStore.edit { it.remove(keyDismissedRestoreTs(uid)) }
    }

    /**
     * Authorizes Cloud Chat Backup immediately via the user's existing Firebase Google Sign-In.
     */
    suspend fun requestDriveAuthorization(): DriveAuthOutcome {
        val uid = currentUidProvider()
        return if (!uid.isNullOrBlank()) {
            DriveAuthOutcome.Authorized(uid)
        } else {
            DriveAuthOutcome.Failed("Please sign in with Google first to connect Cloud Backup.")
        }
    }

    fun extractAccessTokenFromConsentResult(data: Intent?): Result<String> {
        val uid = currentUidProvider()
        return if (!uid.isNullOrBlank()) {
            Result.success(uid)
        } else {
            Result.failure(IllegalStateException("Please sign in with Google first."))
        }
    }

    /**
     * Inspects cloud-stored backup metadata without downloading the full backup payload.
     *
     * 1. Reads lightweight `/users/{uid}/backups/chat_archive_meta` first (< 400 bytes, no payload).
     * 2. Falls back gracefully to legacy `/users/{uid}/backups/chat_archive` only for older backups
     *    created prior to metadata document separation.
     * 3. Always sources message, photo/GIF, voice, timestamp, size, encryption, and version fields
     *    directly from cloud metadata — never from local DataStore values.
     */
    suspend fun inspectRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<RemoteDriveBackupInfo?> = withContext(Dispatchers.IO) {
        var activePath = remoteStore.metadataPath(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val meta = remoteStore.getMetadataDoc(uid)
            markDriveConnected(uid, true)

            if (meta.exists) {
                if (meta.userId.isNotBlank() && meta.userId != uid) {
                    return@withContext Result.failure(
                        SecurityException("Backup ownership verification failed."),
                    )
                }

                val sizeBytes = (meta.sizeBytes ?: 0L).coerceAtLeast(0L)
                val updatedAtMs = meta.updatedAtMs
                    ?: meta.createdAtMs
                    ?: 0L
                val messageCount = (meta.itemCount ?: 0).coerceAtLeast(0)
                val hasMediaCounts = meta.photoGifCount != null || meta.voiceCount != null
                val photoCount = (meta.photoGifCount ?: 0).coerceAtLeast(0)
                val voiceCount = (meta.voiceCount ?: 0).coerceAtLeast(0)
                val encrypted = meta.encrypted ?: false
                val schemaVersion = (meta.schemaVersion ?: 2).coerceAtLeast(1)
                val formatVersion = meta.backupFormatVersion.orEmpty().trim()
                    .ifBlank { if (encrypted) "JHE2" else "JHB1" }
                val integrityVerified = meta.integrityVerified ?: (sizeBytes > 0L)

                appContext.chatDriveDataStore.edit { prefs ->
                    prefs[keyConnected(uid)] = true
                    if (updatedAtMs > 0L) prefs[keyLastBackupMs(uid)] = updatedAtMs
                    prefs[keyLastBackupBytes(uid)] = sizeBytes
                    prefs[keyLastBackupCount(uid)] = messageCount
                    prefs[keyLastBackupPhotos(uid)] = photoCount
                    prefs[keyLastBackupVoice(uid)] = voiceCount
                    prefs[keyLastBackupEncrypted(uid)] = encrypted
                }

                return@withContext Result.success(
                    RemoteDriveBackupInfo(
                        fileId = BACKUP_DOC_ID,
                        fileName = GoogleDriveBackupCrypto.backupFileNameForUid(uid),
                        sizeBytes = sizeBytes,
                        modifiedTimeIso = if (updatedAtMs > 0L) Date(updatedAtMs).toString() else "",
                        messageCount = messageCount,
                        includedPhotoGifCount = photoCount,
                        includedVoiceCount = voiceCount,
                        ownerUid = uid,
                        updatedAtMs = updatedAtMs,
                        encrypted = encrypted,
                        schemaVersion = schemaVersion,
                        backupFormatVersion = formatVersion,
                        hasMediaCountsMetadata = hasMediaCounts,
                        integrityVerified = integrityVerified,
                    ),
                )
            }

            // Legacy fallback for older backup records written before chat_archive_meta existed
            activePath = remoteStore.archivePath(ownerUid)
            val snap = remoteStore.getArchiveDoc(uid)
            if (!snap.exists) {
                return@withContext Result.success(null)
            }

            if (snap.userId.isNotBlank() && snap.userId != uid) {
                return@withContext Result.failure(
                    SecurityException("Backup ownership verification failed."),
                )
            }

            val payloadBase64 = snap.payloadBase64.orEmpty()
            val payloadBytes = runCatching {
                if (payloadBase64.isNotBlank()) decodeBase64Flexible(payloadBase64) else ByteArray(0)
            }.getOrDefault(ByteArray(0))
            val detectedFormat = GoogleDriveBackupCrypto.detectBackupFormatVersion(payloadBytes)
            val integrityVerified = payloadBytes.size > 4 && detectedFormat.isNotEmpty()
            val payloadEncrypted = GoogleDriveBackupCrypto.isEncryptedPayloadBytes(payloadBytes)

            val sizeBytes = (snap.sizeBytes ?: payloadBytes.size.toLong()).coerceAtLeast(0L)
            val updatedAtMs = snap.updatedAtMs
                ?: snap.createdAtMs
                ?: 0L
            val messageCount = (snap.itemCount ?: 0).coerceAtLeast(0)
            val encrypted = (snap.encrypted ?: false) || payloadEncrypted
            val schemaVersion = (snap.schemaVersion ?: if (detectedFormat == "JHE1") 1 else 2).coerceAtLeast(1)
            val formatVersion = snap.backupFormatVersion.orEmpty().trim().ifBlank { detectedFormat }
            val hasMediaCounts = snap.photoGifCount != null || snap.voiceCount != null
            val photoCount = (snap.photoGifCount ?: 0).coerceAtLeast(0)
            val voiceCount = (snap.voiceCount ?: 0).coerceAtLeast(0)

            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                if (updatedAtMs > 0L) prefs[keyLastBackupMs(uid)] = updatedAtMs
                prefs[keyLastBackupBytes(uid)] = sizeBytes
                prefs[keyLastBackupCount(uid)] = messageCount
                prefs[keyLastBackupPhotos(uid)] = photoCount
                prefs[keyLastBackupVoice(uid)] = voiceCount
                prefs[keyLastBackupEncrypted(uid)] = encrypted
            }

            Result.success(
                RemoteDriveBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = GoogleDriveBackupCrypto.backupFileNameForUid(uid),
                    sizeBytes = sizeBytes,
                    modifiedTimeIso = if (updatedAtMs > 0L) Date(updatedAtMs).toString() else "",
                    messageCount = messageCount,
                    includedPhotoGifCount = photoCount,
                    includedVoiceCount = voiceCount,
                    ownerUid = uid,
                    updatedAtMs = updatedAtMs,
                    encrypted = encrypted,
                    schemaVersion = schemaVersion,
                    backupFormatVersion = formatVersion,
                    hasMediaCountsMetadata = hasMediaCounts,
                    integrityVerified = integrityVerified,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, activePath)
            Result.failure(e)
        }
    }

    suspend fun uploadBackup(
        accessToken: String,
        ownerUid: String,
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String? = null,
        includePhotosAndGifs: Boolean = true,
        includeVoiceNotes: Boolean = true,
    ): Result<RemoteDriveBackupInfo> = withContext(Dispatchers.IO) {
        val archivePath = remoteStore.archivePath(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val existingArchive = remoteStore.getArchiveDoc(uid)
            val existingMeta = remoteStore.getMetadataDoc(uid)

            val cleanPass = passphrase?.trim()?.takeIf { it.isNotEmpty() }
            val isEncrypted = cleanPass != null

            // CRITICAL ANTI-DOWNGRADE GUARD (reinforced server-side in firestore.rules):
            // Never silently overwrite an existing encrypted remote backup with plaintext!
            if (!isEncrypted && (existingArchive.exists || existingMeta.exists)) {
                val remoteFlagEncrypted = existingArchive.encrypted == true || existingMeta.encrypted == true
                val existingPayloadB64 = existingArchive.payloadBase64.orEmpty()
                val remoteHeaderEncrypted = runCatching {
                    if (existingPayloadB64.isNotBlank()) {
                        GoogleDriveBackupCrypto.isEncryptedPayloadBytes(
                            decodeBase64Flexible(existingPayloadB64),
                        )
                    } else {
                        false
                    }
                }.getOrDefault(false)

                if (remoteFlagEncrypted || remoteHeaderEncrypted) {
                    return@withContext Result.failure(DriveBackupEncryptionDowngradeException())
                }
            }

            val (encoded, payloadBase64) = encodeChatWithinLimit(
                messages = messages,
                passphrase = cleanPass,
                includePhotosAndGifs = includePhotosAndGifs,
                includeVoiceNotes = includeVoiceNotes,
                ownerUid = uid,
            )
            val fileName = GoogleDriveBackupCrypto.backupFileNameForUid(uid)
            val formatVersion = GoogleDriveBackupCrypto.detectBackupFormatVersion(encoded.bytes)
                .ifBlank { if (isEncrypted) "JHE2" else "JHB1" }
            val sizeBytes = encoded.bytes.size.toLong().coerceIn(0L, 1_000_000L)
            val itemCount = encoded.messageCount.coerceIn(0, 50_000)
            val photoCount = encoded.includedPhotoGifCount.coerceIn(0, 50_000)
            val voiceCount = encoded.includedVoiceCount.coerceIn(0, 50_000)

            val mutableArchiveFields = hashMapOf<String, Any>(
                "schemaVersion" to 2,
                "backupFormatVersion" to formatVersion,
                "payloadBase64" to payloadBase64,
                "sizeBytes" to sizeBytes,
                "itemCount" to itemCount,
                "historyCount" to 0,
                "searchCount" to 0,
                "favoriteCount" to 0,
                "playlistCount" to 0,
                "photoGifCount" to photoCount,
                "voiceCount" to voiceCount,
                "encrypted" to isEncrypted,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            if (existingArchive.exists) {
                remoteStore.saveArchiveDoc(uid, mutableArchiveFields, exists = true)
            } else {
                val createArchiveFields = HashMap<String, Any>(mutableArchiveFields).apply {
                    put("userId", uid)
                    put("backupType", BACKUP_DOC_ID)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                remoteStore.saveArchiveDoc(uid, createArchiveFields, exists = false)
            }

            // Persist lightweight cloud metadata doc so fresh devices inspect metadata without downloading payload
            val mutableMetaFields = hashMapOf<String, Any>(
                "schemaVersion" to 2,
                "backupFormatVersion" to formatVersion,
                "sizeBytes" to sizeBytes,
                "itemCount" to itemCount,
                "photoGifCount" to photoCount,
                "voiceCount" to voiceCount,
                "encrypted" to isEncrypted,
                "integrityVerified" to true,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (existingMeta.exists) {
                remoteStore.saveMetadataDoc(uid, mutableMetaFields, exists = true)
            } else {
                val createMetaFields = HashMap<String, Any>(mutableMetaFields).apply {
                    put("userId", uid)
                    put("backupType", BACKUP_META_DOC_ID)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                remoteStore.saveMetadataDoc(uid, createMetaFields, exists = false)
            }

            val nowMs = System.currentTimeMillis()
            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                prefs[keyLastBackupMs(uid)] = nowMs
                prefs[keyLastBackupBytes(uid)] = sizeBytes
                prefs[keyLastBackupCount(uid)] = itemCount
                prefs[keyLastBackupPhotos(uid)] = photoCount
                prefs[keyLastBackupVoice(uid)] = voiceCount
                prefs[keyLastBackupEncrypted(uid)] = isEncrypted
            }

            Result.success(
                RemoteDriveBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    modifiedTimeIso = Date(nowMs).toString(),
                    messageCount = itemCount,
                    includedPhotoGifCount = photoCount,
                    includedVoiceCount = voiceCount,
                    ownerUid = uid,
                    updatedAtMs = nowMs,
                    encrypted = isEncrypted,
                    schemaVersion = 2,
                    backupFormatVersion = formatVersion,
                    hasMediaCountsMetadata = true,
                    integrityVerified = true,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, archivePath)
            Result.failure(e)
        }
    }

    suspend fun restoreBackup(
        accessToken: String,
        ownerUid: String,
        passphrase: String? = null,
    ): Result<RestoredDriveBackupResult> = withContext(Dispatchers.IO) {
        val archivePath = remoteStore.archivePath(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val snap = remoteStore.getArchiveDoc(uid)
            if (!snap.exists) {
                return@withContext Result.failure(
                    IllegalStateException("No JH Music chat backup was found in your Cloud Backup yet."),
                )
            }

            if (snap.userId.isNotBlank() && snap.userId != uid) {
                return@withContext Result.failure(
                    SecurityException("Cloud backup does not belong to the signed-in account."),
                )
            }

            val payloadBase64 = snap.payloadBase64.orEmpty()
            if (payloadBase64.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Cloud chat backup payload is empty."),
                )
            }

            val downloadedBytes = decodeBase64Flexible(payloadBase64)
            val (decodedMessages, wasEncrypted) = GoogleDriveBackupCrypto.decodeBackup(
                bytes = downloadedBytes,
                ownerUid = uid,
                passphrase = passphrase,
            )
            val updatedAtMs = snap.updatedAtMs ?: System.currentTimeMillis()
            val restoredPhotoGifCount = decodedMessages.count {
                val t = ChatMessageType.fromWire(it.type)
                (t == ChatMessageType.PHOTO || t == ChatMessageType.GIF) &&
                    (it.mediaBase64.isNotBlank() || it.mediaUrl.isNotBlank())
            }
            val restoredVoiceCount = decodedMessages.count {
                ChatMessageType.fromWire(it.type) == ChatMessageType.VOICE && it.mediaBase64.isNotBlank()
            }

            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                if (updatedAtMs > 0L) {
                    prefs[keyLastBackupMs(uid)] = updatedAtMs
                    prefs[keyDismissedRestoreTs(uid)] = updatedAtMs
                }
                prefs[keyLastBackupBytes(uid)] = downloadedBytes.size.toLong()
                prefs[keyLastBackupCount(uid)] = decodedMessages.size
                prefs[keyLastBackupPhotos(uid)] = restoredPhotoGifCount
                prefs[keyLastBackupVoice(uid)] = restoredVoiceCount
                prefs[keyLastBackupEncrypted(uid)] = wasEncrypted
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
            handleFirestoreError(e, OperationType.GET, archivePath)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteBackup(
        accessToken: String,
        ownerUid: String,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val archivePath = remoteStore.archivePath(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val archiveSnap = remoteStore.getArchiveDoc(uid)
            val metaSnap = remoteStore.getMetadataDoc(uid)
            if (!archiveSnap.exists && !metaSnap.exists) {
                appContext.chatDriveDataStore.edit { prefs ->
                    prefs[keyLastBackupMs(uid)] = 0L
                    prefs[keyLastBackupBytes(uid)] = 0L
                    prefs[keyLastBackupCount(uid)] = 0
                    prefs[keyLastBackupPhotos(uid)] = 0
                    prefs[keyLastBackupVoice(uid)] = 0
                }
                return@withContext Result.success(false)
            }

            if (archiveSnap.exists) remoteStore.deleteArchiveDoc(uid)
            if (metaSnap.exists) remoteStore.deleteMetadataDoc(uid)
            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyLastBackupMs(uid)] = 0L
                prefs[keyLastBackupBytes(uid)] = 0L
                prefs[keyLastBackupCount(uid)] = 0
                prefs[keyLastBackupPhotos(uid)] = 0
                prefs[keyLastBackupVoice(uid)] = 0
                prefs[keyLastBackupEncrypted(uid)] = false
                prefs.remove(keyDismissedRestoreTs(uid))
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, archivePath)
            Result.failure(e)
        }
    }

    private fun encodeBase64NoWrap(bytes: ByteArray): String =
        runCatching { Base64.encodeToString(bytes, Base64.NO_WRAP) }
            .recoverCatching { java.util.Base64.getEncoder().encodeToString(bytes) }
            .getOrThrow()

    private fun decodeBase64Flexible(input: String): ByteArray =
        runCatching { Base64.decode(input, Base64.DEFAULT) }
            .recoverCatching { java.util.Base64.getDecoder().decode(input.replace("\\s".toRegex(), "")) }
            .getOrThrow()

    /**
     * Fits the backup cleanly within Firestore's document limit while prioritizing ALL text chat
     * messages first, then keeping the newest photos/GIFs/voice notes that fit inside the limit.
     */
    private fun encodeChatWithinLimit(
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String?,
        includePhotosAndGifs: Boolean,
        includeVoiceNotes: Boolean,
        ownerUid: String,
    ): Pair<EncodedBackupResult, String> {
        var candidate = messages.sortedBy { it.createdAtMs }.toMutableList()

        // First try full selected payload
        val initial = GoogleDriveBackupCrypto.encodeBackup(
            messages = candidate,
            passphrase = passphrase,
            includePhotosAndGifs = includePhotosAndGifs,
            includeVoiceNotes = includeVoiceNotes,
            ownerUid = ownerUid,
        )
        val initialB64 = encodeBase64NoWrap(initial.bytes)
        if (initialB64.length <= MAX_BASE64_CHARS) {
            return initial to initialB64
        }

        // Phase 1: Preserve ALL text messages; strip raw mediaBase64 from the oldest media items first
        val mediaIndices = candidate.indices.filter { idx -> candidate[idx].mediaBase64.isNotBlank() }
        if (mediaIndices.isNotEmpty()) {
            var strippedCount = 0
            val step = (mediaIndices.size / 4).coerceAtLeast(1)
            while (strippedCount < mediaIndices.size) {
                val endIdx = (strippedCount + step).coerceAtMost(mediaIndices.size)
                for (i in strippedCount until endIdx) {
                    val mIdx = mediaIndices[i]
                    candidate[mIdx] = candidate[mIdx].copy(mediaBase64 = "")
                }
                strippedCount = endIdx
                val encoded = GoogleDriveBackupCrypto.encodeBackup(
                    messages = candidate,
                    passphrase = passphrase,
                    includePhotosAndGifs = includePhotosAndGifs,
                    includeVoiceNotes = includeVoiceNotes,
                    ownerUid = ownerUid,
                )
                val b64 = encodeBase64NoWrap(encoded.bytes)
                if (b64.length <= MAX_BASE64_CHARS) {
                    return encoded to b64
                }
            }
        }

        // Phase 2: Fallback if even pure text exceeds 650 KB — keep newest messages
        for (attempt in 0 until 6) {
            if (candidate.size <= 1) break
            candidate = candidate.takeLast((candidate.size * 2 / 3).coerceAtLeast(1)).toMutableList()
            val encoded = GoogleDriveBackupCrypto.encodeBackup(
                messages = candidate,
                passphrase = passphrase,
                includePhotosAndGifs = includePhotosAndGifs,
                includeVoiceNotes = includeVoiceNotes,
                ownerUid = ownerUid,
            )
            val b64 = encodeBase64NoWrap(encoded.bytes)
            if (b64.length <= MAX_BASE64_CHARS) {
                return encoded to b64
            }
        }

        val finalRes = GoogleDriveBackupCrypto.encodeBackup(
            messages = candidate,
            passphrase = passphrase,
            includePhotosAndGifs = includePhotosAndGifs,
            includeVoiceNotes = includeVoiceNotes,
            ownerUid = ownerUid,
        )
        val finalB64 = encodeBase64NoWrap(finalRes.bytes)
        if (finalB64.length > MAX_BASE64_CHARS) {
            throw IllegalStateException("Chat backup exceeds cloud snapshot limit.")
        }
        return finalRes to finalB64
    }
}
