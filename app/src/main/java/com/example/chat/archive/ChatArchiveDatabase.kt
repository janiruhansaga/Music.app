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
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

/**
 * Local per-user archived chat message stored on-device and eligible for backup to the user's
 * personal Google Drive `appDataFolder`.
 *
 * SECURITY INVARIANT: View-Once (`oneTime == true` / `type == "one_time_photo"`) messages are
 * strictly excluded from this table and from all Google Drive backup payloads.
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
    val mediaDurationMs: Int = 0,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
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
        mediaDurationMs = mediaDurationMs,
        oneTime = false,
        consumed = false,
        viewedBy = emptyList(),
        archivedBy = listOf(ownerUid),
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
    suspend fun getAllExportableMessages(ownerUid: String): List<ArchivedChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<ArchivedChatMessageEntity>)

    @Query("DELETE FROM archived_chat_messages WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)
}

@Database(
    entities = [ArchivedChatMessageEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ChatArchiveDatabase : RoomDatabase() {
    abstract fun chatArchiveDao(): ChatArchiveDao

    companion object {
        @Volatile
        private var instance: ChatArchiveDatabase? = null

        fun getInstance(context: Context): ChatArchiveDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChatArchiveDatabase::class.java,
                    "jhmusic_chat_archive.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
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

    /**
     * Persists non-View-Once messages to the local device archive.
     * View-Once photos (`oneTime == true` or `type == "one_time_photo"`) are NEVER saved.
     * Returns the list of message IDs that were safely persisted.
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
                mediaDurationMs = msg.mediaDurationMs,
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
