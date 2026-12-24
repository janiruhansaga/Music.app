package com.example.chat.archive

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Date

data class ChatArchiveStats(
    val totalMessages: Int = 0,
    val textCount: Int = 0,
    val photoAndGifCount: Int = 0,
    val voiceCount: Int = 0,
    val textBytesEstimate: Long = 0L,
    val photosAndGifsBytesEstimate: Long = 0L,
    val voiceBytesEstimate: Long = 0L,
) {
    fun estimatedSizeBytes(includePhotosAndGifs: Boolean, includeVoiceNotes: Boolean): Long {
        var total = textBytesEstimate
        if (includePhotosAndGifs) total += photosAndGifsBytesEstimate
        if (includeVoiceNotes) total += voiceBytesEstimate
        return total
    }
}

private val archiveJson = Json { ignoreUnknownKeys = true }

/**
 * Local per-user archived chat message stored on-device inside an account-isolated database
 * (`jhmusic_chat_archive_<uidHash>.db`) with sensitive message/media fields encrypted at rest
 * via Android Keystore AES-256-GCM ([ChatFieldCipher]).
 *
 * SECURITY INVARIANT: View-Once (`oneTime == true` / `type == "one_time_photo"`) messages are
 * strictly excluded from this table and from all cloud backup payloads.
 */
@Entity(
    tableName = "archived_chat_messages",
    primaryKeys = ["ownerUid", "messageId"],
    indices = [
        Index(value = ["ownerUid", "roomId", "createdAtMs"]),
    ],
)
data class ArchivedChatMessageEntity(
    val ownerUid: String,
    val messageId: String,
    val roomId: String,
    val senderId: String,
    val senderName: String,
    val senderTag: String = "",
    val memberUidsCsv: String = "",
    val publicCommunity: Boolean = false,
    val type: String = "text",
    val text: String = "",
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToText: String = "",
    val mentionedUidsCsv: String = "",
    val mediaBase64: String = "",
    val mediaUrl: String = "",
    val mediaDurationMs: Int = 0,
    val reactionsJson: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    fun parsedReactions(): Map<String, String> {
        if (reactionsJson.isBlank()) return emptyMap()
        return runCatching {
            archiveJson.decodeFromString<Map<String, String>>(reactionsJson)
        }.getOrDefault(emptyMap())
    }

    fun encryptSensitiveFields(): ArchivedChatMessageEntity = copy(
        senderName = ChatFieldCipher.encrypt(ownerUid, senderName),
        text = ChatFieldCipher.encrypt(ownerUid, text),
        replyToSenderName = ChatFieldCipher.encrypt(ownerUid, replyToSenderName),
        replyToText = ChatFieldCipher.encrypt(ownerUid, replyToText),
        mediaBase64 = ChatFieldCipher.encrypt(ownerUid, mediaBase64),
        mediaUrl = ChatFieldCipher.encrypt(ownerUid, mediaUrl),
    )

    fun decryptSensitiveFields(): ArchivedChatMessageEntity = copy(
        senderName = ChatFieldCipher.decrypt(ownerUid, senderName),
        text = ChatFieldCipher.decrypt(ownerUid, text),
        replyToSenderName = ChatFieldCipher.decrypt(ownerUid, replyToSenderName),
        replyToText = ChatFieldCipher.decrypt(ownerUid, replyToText),
        mediaBase64 = ChatFieldCipher.decrypt(ownerUid, mediaBase64),
        mediaUrl = ChatFieldCipher.decrypt(ownerUid, mediaUrl),
    )

    fun toChatMessage(): ChatMessage {
        val plain = decryptSensitiveFields()
        return ChatMessage(
            id = plain.messageId,
            roomId = plain.roomId,
            senderId = plain.senderId,
            senderName = plain.senderName,
            senderTag = plain.senderTag,
            memberUids = plain.memberUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            publicCommunity = plain.publicCommunity,
            type = plain.type,
            text = plain.text,
            replyToMessageId = plain.replyToMessageId,
            replyToSenderName = plain.replyToSenderName,
            replyToText = plain.replyToText,
            mentionedUids = plain.mentionedUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            mediaBase64 = plain.mediaBase64,
            mediaUrl = plain.mediaUrl,
            mediaDurationMs = plain.mediaDurationMs,
            oneTime = false,
            consumed = false,
            viewedBy = emptyList(),
            archivedBy = listOf(plain.ownerUid),
            reactions = plain.parsedReactions(),
            createdAt = Timestamp(Date(plain.createdAtMs)),
            updatedAt = Timestamp(Date(plain.updatedAtMs)),
        )
    }
}

@Dao
interface ChatArchiveDao {
    @Query(
        "SELECT * FROM archived_chat_messages " +
            "WHERE ownerUid = :ownerUid AND roomId = :roomId " +
            "ORDER BY createdAtMs ASC",
    )
    fun observeMessagesForRoom(ownerUid: String, roomId: String): Flow<List<ArchivedChatMessageEntity>>

    @Query("SELECT COUNT(*) FROM archived_chat_messages WHERE ownerUid = :ownerUid")
    fun observeArchivedCount(ownerUid: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM archived_chat_messages WHERE ownerUid = :ownerUid")
    suspend fun getArchivedCount(ownerUid: String): Int

    @Query(
        "SELECT * FROM archived_chat_messages " +
            "WHERE ownerUid = :ownerUid AND type != 'one_time_photo' " +
            "ORDER BY createdAtMs ASC",
    )
    fun observeAllExportableMessages(ownerUid: String): Flow<List<ArchivedChatMessageEntity>>

    @Query(
        "SELECT * FROM archived_chat_messages " +
            "WHERE ownerUid = :ownerUid AND type != 'one_time_photo' " +
            "ORDER BY createdAtMs ASC",
    )
    suspend fun getAllExportableMessages(ownerUid: String): List<ArchivedChatMessageEntity>

    @Query(
        "UPDATE archived_chat_messages SET reactionsJson = :reactionsJson " +
            "WHERE ownerUid = :ownerUid AND messageId = :messageId",
    )
    suspend fun updateReactions(ownerUid: String, messageId: String, reactionsJson: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<ArchivedChatMessageEntity>)

    @Query("DELETE FROM archived_chat_messages WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)

    @Query("SELECT COUNT(*) FROM archived_chat_messages")
    suspend fun getTotalRowCount(): Int
}

@Database(
    entities = [ArchivedChatMessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class ChatArchiveDatabase : RoomDatabase() {
    abstract fun chatArchiveDao(): ChatArchiveDao

    companion object {
        private const val LEGACY_DB_NAME = "jhmusic_chat_archive.db"
        private val perUidInstances = HashMap<String, ChatArchiveDatabase>()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archived_chat_messages ADD COLUMN mediaUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE archived_chat_messages ADD COLUMN reactionsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        internal fun dbNameForUid(ownerUid: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(ownerUid.trim().toByteArray(Charsets.UTF_8))
                .take(10)
                .joinToString("") { "%02x".format(it) }
            return "jhmusic_chat_archive_$digest.db"
        }

        fun getInstanceForUid(context: Context, ownerUid: String): ChatArchiveDatabase {
            val cleanUid = ownerUid.trim()
            require(cleanUid.isNotEmpty()) { "ownerUid must not be blank for isolated chat archive." }
            return synchronized(this) {
                perUidInstances.getOrPut(cleanUid) {
                    Room.databaseBuilder(
                        context.applicationContext,
                        ChatArchiveDatabase::class.java,
                        dbNameForUid(cleanUid),
                    )
                        .addMigrations(MIGRATION_1_2)
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                }
            }
        }

        /**
         * Closes all open per-UID chat archive DB handles during sign-out or account switch
         * so no in-memory SQLite page cache remains live across accounts.
         */
        fun closeAllForAccountSwitch() {
            synchronized(this) {
                perUidInstances.values.forEach { db ->
                    runCatching { db.close() }
                }
                perUidInstances.clear()
            }
        }

        /**
         * One-time safe migration from legacy shared `jhmusic_chat_archive.db` into the user's
         * isolated, field-encrypted per-UID database without losing existing history.
         */
        internal suspend fun migrateLegacyRowsIfNeeded(context: Context, ownerUid: String) {
            val appCtx = context.applicationContext
            val legacyFile = appCtx.getDatabasePath(LEGACY_DB_NAME)
            if (!legacyFile.exists()) return

            withContext(Dispatchers.IO) {
                runCatching {
                    val legacyDb = Room.databaseBuilder(
                        appCtx,
                        ChatArchiveDatabase::class.java,
                        LEGACY_DB_NAME,
                    )
                        .addMigrations(MIGRATION_1_2)
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                    try {
                        val legacyDao = legacyDb.chatArchiveDao()
                        val rows = legacyDao.getAllExportableMessages(ownerUid)
                        if (rows.isNotEmpty()) {
                            val targetDao = getInstanceForUid(appCtx, ownerUid).chatArchiveDao()
                            val encrypted = rows
                                .filter { it.type != ChatMessageType.ONE_TIME_PHOTO.wireValue }
                                .map { it.copy(ownerUid = ownerUid).encryptSensitiveFields() }
                            if (encrypted.isNotEmpty()) {
                                targetDao.upsertMessages(encrypted)
                            }
                            legacyDao.deleteAllForOwner(ownerUid)
                        }
                        val remaining = legacyDao.getTotalRowCount()
                        legacyDb.close()
                        if (remaining == 0) {
                            appCtx.deleteDatabase(LEGACY_DB_NAME)
                        }
                    } finally {
                        runCatching { legacyDb.close() }
                    }
                }
            }
        }
    }
}

/**
 * Repository facade over per-UID [ChatArchiveDao] enforcing:
 * - Complete account isolation (`jhmusic_chat_archive_<uidHash>.db`)
 * - AES-256-GCM at-rest encryption of sensitive message/media columns via [ChatFieldCipher]
 * - Strict View-Once exclusion at every boundary
 * - Duplicate-safe restoration from cloud backups
 */
class ChatArchiveStore(
    private val appContext: Context,
    private val boundOwnerUid: String = "",
) {
    private fun daoFor(ownerUid: String): ChatArchiveDao {
        val effectiveUid = ownerUid.ifBlank { boundOwnerUid }
        return ChatArchiveDatabase.getInstanceForUid(appContext, effectiveUid).chatArchiveDao()
    }

    suspend fun ensureLegacyMigrated(ownerUid: String) {
        if (ownerUid.isBlank()) return
        ChatArchiveDatabase.migrateLegacyRowsIfNeeded(appContext, ownerUid)
    }

    fun observeRoomMessages(ownerUid: String, roomId: String): Flow<List<ChatMessage>> {
        return daoFor(ownerUid).observeMessagesForRoom(ownerUid, roomId).map { list ->
            list
                .filter { it.type != ChatMessageType.ONE_TIME_PHOTO.wireValue }
                .map { it.toChatMessage() }
        }
    }

    fun observeArchivedCount(ownerUid: String): Flow<Int> =
        daoFor(ownerUid).observeArchivedCount(ownerUid)

    suspend fun getArchivedCount(ownerUid: String): Int {
        if (ownerUid.isBlank()) return 0
        return daoFor(ownerUid).getArchivedCount(ownerUid)
    }

    fun observeArchiveStats(ownerUid: String): Flow<ChatArchiveStats> {
        return daoFor(ownerUid).observeAllExportableMessages(ownerUid).map { list ->
            var textCount = 0
            var photoAndGifCount = 0
            var voiceCount = 0
            var textBytes = 0L
            var photoGifBytes = 0L
            var voiceBytes = 0L

            list.forEach { rawEntity ->
                val entity = rawEntity.decryptSensitiveFields()
                val baseMetaBytes = (entity.text.length + entity.senderName.length + entity.replyToText.length + 140).toLong()
                when (ChatMessageType.fromWire(entity.type)) {
                    ChatMessageType.TEXT -> {
                        textCount++
                        textBytes += baseMetaBytes
                    }
                    ChatMessageType.PHOTO, ChatMessageType.GIF -> {
                        photoAndGifCount++
                        textBytes += baseMetaBytes
                        val rawMedia = ((entity.mediaBase64.length * 3L) / 4L) + entity.mediaUrl.length.toLong()
                        photoGifBytes += rawMedia
                    }
                    ChatMessageType.VOICE -> {
                        voiceCount++
                        textBytes += baseMetaBytes
                        val rawVoice = (entity.mediaBase64.length * 3L) / 4L
                        voiceBytes += rawVoice
                    }
                    ChatMessageType.ONE_TIME_PHOTO -> Unit
                }
            }

            ChatArchiveStats(
                totalMessages = list.size,
                textCount = textCount,
                photoAndGifCount = photoAndGifCount,
                voiceCount = voiceCount,
                textBytesEstimate = textBytes,
                photosAndGifsBytesEstimate = photoGifBytes,
                voiceBytesEstimate = voiceBytes,
            )
        }
    }

    suspend fun updateMessageReactions(
        ownerUid: String,
        messageId: String,
        reactions: Map<String, String>,
    ) {
        if (ownerUid.isBlank() || messageId.isBlank()) return
        val encoded = if (reactions.isEmpty()) "" else runCatching { archiveJson.encodeToString(reactions) }.getOrDefault("")
        daoFor(ownerUid).updateReactions(ownerUid, messageId, encoded)
    }

    /**
     * Persists non-View-Once messages encrypted at rest to the owner's isolated database.
     * View-Once photos (`oneTime == true` or `type == "one_time_photo"`) are NEVER saved.
     */
    suspend fun archiveNonOneTimeMessages(
        ownerUid: String,
        messages: List<ChatMessage>,
    ): List<ChatMessage> {
        if (ownerUid.isBlank() || messages.isEmpty()) return emptyList()

        val eligible = messages.filter { msg ->
            msg.id.isNotBlank() &&
                msg.roomId.isNotBlank() &&
                !msg.oneTime &&
                msg.parsedType != ChatMessageType.ONE_TIME_PHOTO &&
                !msg.type.equals(ChatMessageType.ONE_TIME_PHOTO.wireValue, ignoreCase = true)
        }
        if (eligible.isEmpty()) return emptyList()

        val nowMs = System.currentTimeMillis()
        val entities = eligible.map { msg ->
            val createdMs = msg.createdAt?.toDate()?.time ?: nowMs
            val updatedMs = msg.updatedAt?.toDate()?.time ?: createdMs
            val encodedReactions = if (msg.reactions.isEmpty()) {
                ""
            } else {
                runCatching { archiveJson.encodeToString(msg.reactions) }.getOrDefault("")
            }
            ArchivedChatMessageEntity(
                ownerUid = ownerUid,
                messageId = msg.id,
                roomId = msg.roomId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                senderTag = msg.senderTag,
                memberUidsCsv = msg.memberUids.joinToString(","),
                publicCommunity = msg.publicCommunity,
                type = msg.parsedType.wireValue,
                text = msg.text,
                replyToMessageId = msg.replyToMessageId,
                replyToSenderName = msg.replyToSenderName,
                replyToText = msg.replyToText,
                mentionedUidsCsv = msg.mentionedUids.joinToString(","),
                mediaBase64 = msg.mediaBase64,
                mediaUrl = msg.mediaUrl,
                mediaDurationMs = msg.mediaDurationMs,
                reactionsJson = encodedReactions,
                createdAtMs = createdMs,
                updatedAtMs = updatedMs,
            ).encryptSensitiveFields()
        }
        daoFor(ownerUid).upsertMessages(entities)
        return eligible
    }

    /**
     * Returns decrypted exportable messages ready for cloud backup encoding.
     */
    suspend fun getAllExportableMessages(ownerUid: String): List<ArchivedChatMessageEntity> {
        if (ownerUid.isBlank()) return emptyList()
        return daoFor(ownerUid).getAllExportableMessages(ownerUid)
            .filter { entity -> entity.type != ChatMessageType.ONE_TIME_PHOTO.wireValue }
            .map { it.decryptSensitiveFields() }
    }

    /**
     * Duplicate-safe import of restored cloud backup messages (encrypted before persisting).
     */
    suspend fun importRestoredMessages(
        ownerUid: String,
        restored: List<ArchivedChatMessageEntity>,
    ): Int {
        if (ownerUid.isBlank() || restored.isEmpty()) return 0
        val sanitized = restored
            .filter { entity ->
                entity.messageId.isNotBlank() &&
                    entity.roomId.isNotBlank() &&
                    entity.type != ChatMessageType.ONE_TIME_PHOTO.wireValue
            }
            .map { it.copy(ownerUid = ownerUid).decryptSensitiveFields().encryptSensitiveFields() }
        if (sanitized.isEmpty()) return 0
        daoFor(ownerUid).upsertMessages(sanitized)
        return sanitized.size
    }
}
