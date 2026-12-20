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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
 * Local per-user archived chat message stored on-device and eligible for backup to the user's
 * personal cloud backup.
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

    fun toChatMessage(): ChatMessage = ChatMessage(
        id = messageId,
        roomId = roomId,
        senderId = senderId,
        senderName = senderName,
        senderTag = senderTag,
        memberUids = memberUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        publicCommunity = publicCommunity,
        type = type,
        text = text,
        replyToMessageId = replyToMessageId,
        replyToSenderName = replyToSenderName,
        replyToText = replyToText,
        mentionedUids = mentionedUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        mediaBase64 = mediaBase64,
        mediaUrl = mediaUrl,
        mediaDurationMs = mediaDurationMs,
        oneTime = false,
        consumed = false,
        viewedBy = emptyList(),
        archivedBy = listOf(ownerUid),
        reactions = parsedReactions(),
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs)),
    )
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
}

@Database(
    entities = [ArchivedChatMessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class ChatArchiveDatabase : RoomDatabase() {
    abstract fun chatArchiveDao(): ChatArchiveDao

    companion object {
        @Volatile
        private var instance: ChatArchiveDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archived_chat_messages ADD COLUMN mediaUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE archived_chat_messages ADD COLUMN reactionsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): ChatArchiveDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChatArchiveDatabase::class.java,
                    "jhmusic_chat_archive.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

/**
 * Repository facade over [ChatArchiveDao] enforcing strict View-Once exclusion at every boundary.
 */
class ChatArchiveStore(context: Context) {
    private val dao: ChatArchiveDao = ChatArchiveDatabase.getInstance(context).chatArchiveDao()

    fun observeRoomMessages(ownerUid: String, roomId: String): Flow<List<ChatMessage>> {
        return dao.observeMessagesForRoom(ownerUid, roomId).map { list ->
            list
                .filter { it.type != ChatMessageType.ONE_TIME_PHOTO.wireValue }
                .map { it.toChatMessage() }
        }
    }

    fun observeArchivedCount(ownerUid: String): Flow<Int> = dao.observeArchivedCount(ownerUid)

    fun observeArchiveStats(ownerUid: String): Flow<ChatArchiveStats> {
        return dao.observeAllExportableMessages(ownerUid).map { list ->
            var textCount = 0
            var photoAndGifCount = 0
            var voiceCount = 0
            var textBytes = 0L
            var photoGifBytes = 0L
            var voiceBytes = 0L

            list.forEach { entity ->
                val baseMetaBytes = (entity.text.length + entity.senderName.length + entity.replyToText.length + 140).toLong()
                when (ChatMessageType.fromWire(entity.type)) {
                    ChatMessageType.TEXT -> {
                        textCount++
                        textBytes += baseMetaBytes
                    }
                    ChatMessageType.PHOTO, ChatMessageType.GIF -> {
                        photoAndGifCount++
                        textBytes += baseMetaBytes
                        // Base64 -> approximate gzipped payload contribution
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
        dao.updateReactions(ownerUid, messageId, encoded)
    }

    /**
     * Persists non-View-Once messages to the local device archive.
     * View-Once photos (`oneTime == true` or `type == "one_time_photo"`) are NEVER saved.
     * Returns the list of messages that were safely persisted.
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
            )
        }
        dao.upsertMessages(entities)
        return eligible
    }

    suspend fun getAllExportableMessages(ownerUid: String): List<ArchivedChatMessageEntity> {
        if (ownerUid.isBlank()) return emptyList()
        return dao.getAllExportableMessages(ownerUid).filter { entity ->
            entity.type != ChatMessageType.ONE_TIME_PHOTO.wireValue
        }
    }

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
            .map { it.copy(ownerUid = ownerUid) }
        if (sanitized.isEmpty()) return 0
        dao.upsertMessages(sanitized)
        return sanitized.size
    }
}
