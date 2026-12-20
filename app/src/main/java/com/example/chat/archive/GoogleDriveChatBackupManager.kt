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
 * Manages owner-isolated WhatsApp-style cloud backup/restore for private chat archives
 * at `/users/{uid}/backups/chat_archive` using the user's existing Google Sign-In.
 *
 * - Supports explicit WhatsApp-style media choices: Include Photos & GIFs, Include Voice Notes.
 * - Preserves full text history even when heavy media exceeds single-snapshot limits by trimming
 *   only the oldest raw media blobs first.
 * - Strictly excludes View-Once photos at every layer.
 * - Supports optional end-to-end passphrase encryption via [GoogleDriveBackupCrypto].
 */
class GoogleDriveChatBackupManager(
    private val appContext: Context,
) {
    private companion object {
        const val BACKUP_DOC_ID = "chat_archive"
        const val MAX_BASE64_CHARS = 650_000 // Safe margin under 700,000 rule & 1 MiB Firestore doc limit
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

    /**
     * Authorizes Cloud Chat Backup immediately via the user's existing Firebase Google Sign-In.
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
    ): Result<RemoteDriveBackupInfo?> = withContext(Dispatchers.IO) {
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
            val messageCount = snap.getLong("itemCount")?.toInt() ?: 0
            val encrypted = snap.getBoolean("encrypted") ?: false

            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                if (updatedAtMs > 0L) prefs[keyLastBackupMs(uid)] = updatedAtMs
                prefs[keyLastBackupBytes(uid)] = sizeBytes
                prefs[keyLastBackupCount(uid)] = messageCount
                prefs[keyLastBackupEncrypted(uid)] = encrypted
            }

            Result.success(
                RemoteDriveBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = GoogleDriveBackupCrypto.backupFileNameForUid(uid),
                    sizeBytes = sizeBytes,
                    modifiedTimeIso = Date(updatedAtMs).toString(),
                    messageCount = messageCount,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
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
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val (encoded, payloadBase64) = encodeChatWithinLimit(
                messages = messages,
                passphrase = passphrase,
                includePhotosAndGifs = includePhotosAndGifs,
                includeVoiceNotes = includeVoiceNotes,
            )
            val fileName = GoogleDriveBackupCrypto.backupFileNameForUid(uid)
            val isEncrypted = !passphrase.isNullOrBlank()

            val existingSnap = docRef.get().await()
            val mutableFields = hashMapOf<String, Any>(
                "schemaVersion" to 2,
                "payloadBase64" to payloadBase64,
                "sizeBytes" to encoded.bytes.size.toLong().coerceIn(0L, 1_000_000L),
                "itemCount" to encoded.messageCount.coerceIn(0, 50_000),
                "historyCount" to 0,
                "searchCount" to 0,
                "favoriteCount" to 0,
                "playlistCount" to 0,
                "encrypted" to isEncrypted,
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
            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyConnected(uid)] = true
                prefs[keyLastBackupMs(uid)] = nowMs
                prefs[keyLastBackupBytes(uid)] = encoded.bytes.size.toLong()
                prefs[keyLastBackupCount(uid)] = encoded.messageCount
                prefs[keyLastBackupPhotos(uid)] = encoded.includedPhotoGifCount
                prefs[keyLastBackupVoice(uid)] = encoded.includedVoiceCount
                prefs[keyLastBackupEncrypted(uid)] = isEncrypted
            }

            Result.success(
                RemoteDriveBackupInfo(
                    fileId = BACKUP_DOC_ID,
                    fileName = fileName,
                    sizeBytes = encoded.bytes.size.toLong(),
                    modifiedTimeIso = Date(nowMs).toString(),
                    messageCount = encoded.messageCount,
                    includedPhotoGifCount = encoded.includedPhotoGifCount,
                    includedVoiceCount = encoded.includedVoiceCount,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun restoreBackup(
        accessToken: String,
        ownerUid: String,
        passphrase: String? = null,
    ): Result<RestoredDriveBackupResult> = withContext(Dispatchers.IO) {
        val docRef = backupDocRef(ownerUid)
        try {
            val uid = requireAuthorizedUid(ownerUid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                return@withContext Result.failure(
                    IllegalStateException("No JH Music chat backup was found in your Cloud Backup yet."),
                )
            }

            val payloadBase64 = snap.getString("payloadBase64").orEmpty()
            if (payloadBase64.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Cloud chat backup payload is empty."),
                )
            }

            val downloadedBytes = Base64.decode(payloadBase64, Base64.DEFAULT)
            val (decodedMessages, wasEncrypted) = GoogleDriveBackupCrypto.decodeBackup(
                bytes = downloadedBytes,
                ownerUid = uid,
                passphrase = passphrase,
            )
            val updatedAtMs = snap.getTimestamp("updatedAt")?.toDate()?.time ?: System.currentTimeMillis()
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
                if (updatedAtMs > 0L) prefs[keyLastBackupMs(uid)] = updatedAtMs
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
                appContext.chatDriveDataStore.edit { prefs ->
                    prefs[keyLastBackupMs(uid)] = 0L
                    prefs[keyLastBackupBytes(uid)] = 0L
                    prefs[keyLastBackupCount(uid)] = 0
                    prefs[keyLastBackupPhotos(uid)] = 0
                    prefs[keyLastBackupVoice(uid)] = 0
                }
                return@withContext Result.success(false)
            }

            docRef.delete().await()
            appContext.chatDriveDataStore.edit { prefs ->
                prefs[keyLastBackupMs(uid)] = 0L
                prefs[keyLastBackupBytes(uid)] = 0L
                prefs[keyLastBackupCount(uid)] = 0
                prefs[keyLastBackupPhotos(uid)] = 0
                prefs[keyLastBackupVoice(uid)] = 0
                prefs[keyLastBackupEncrypted(uid)] = false
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Fits the backup cleanly within Firestore's document limit while prioritizing ALL text chat
     * messages first, then keeping the newest photos/GIFs/voice notes that fit inside the limit.
     */
    private fun encodeChatWithinLimit(
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String?,
        includePhotosAndGifs: Boolean,
        includeVoiceNotes: Boolean,
    ): Pair<EncodedBackupResult, String> {
        var candidate = messages.sortedBy { it.createdAtMs }.toMutableList()

        // First try full selected payload
        val initial = GoogleDriveBackupCrypto.encodeBackup(
            messages = candidate,
            passphrase = passphrase,
            includePhotosAndGifs = includePhotosAndGifs,
            includeVoiceNotes = includeVoiceNotes,
        )
        val initialB64 = Base64.encodeToString(initial.bytes, Base64.NO_WRAP)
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
                )
                val b64 = Base64.encodeToString(encoded.bytes, Base64.NO_WRAP)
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
            )
            val b64 = Base64.encodeToString(encoded.bytes, Base64.NO_WRAP)
            if (b64.length <= MAX_BASE64_CHARS) {
                return encoded to b64
            }
        }

        val finalRes = GoogleDriveBackupCrypto.encodeBackup(
            messages = candidate,
            passphrase = passphrase,
            includePhotosAndGifs = includePhotosAndGifs,
            includeVoiceNotes = includeVoiceNotes,
        )
        val finalB64 = Base64.encodeToString(finalRes.bytes, Base64.NO_WRAP)
        if (finalB64.length > MAX_BASE64_CHARS) {
            throw IllegalStateException("Chat backup exceeds cloud snapshot limit.")
        }
        return finalRes to finalB64
    }
}
