package com.example.chat.archive

import com.example.chat.ChatMessageType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DriveBackupPassphraseRequiredException :
    Exception("This cloud backup is encrypted. Enter your backup passphrase to restore.")

class DriveBackupWrongPassphraseException :
    Exception("Incorrect backup passphrase. Please check and try again.")

@Serializable
data class DriveBackupMessageDto(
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
)

@Serializable
data class DriveBackupPayload(
    val formatVersion: Int = 2,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val includedPhotosAndGifs: Boolean = true,
    val includedVoiceNotes: Boolean = true,
    val messages: List<DriveBackupMessageDto> = emptyList(),
)

data class EncodedBackupResult(
    val bytes: ByteArray,
    val messageCount: Int,
    val includedPhotoGifCount: Int,
    val includedVoiceCount: Int,
)

/**
 * Compresses and optionally AES-256-GCM encrypts chat archives for storage inside the user's
 * personal cloud backup.
 *
 * Supports WhatsApp-style selective media inclusion (Photos & GIFs, Voice Notes).
 * SECURITY INVARIANT: View-Once (`one_time_photo`) messages are stripped during both encoding
 * and decoding so they can never enter or leave cloud backups.
 */
object GoogleDriveBackupCrypto {

    private val MAGIC_PLAIN_GZIP = byteArrayOf('J'.code.toByte(), 'H'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    private val MAGIC_ENC_GCM = byteArrayOf('J'.code.toByte(), 'H'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 100_000

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encodeBackup(
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String? = null,
        includePhotosAndGifs: Boolean = true,
        includeVoiceNotes: Boolean = true,
    ): EncodedBackupResult {
        var photoGifIncluded = 0
        var voiceIncluded = 0

        val safeDtos = messages
            .filter { entity ->
                entity.messageId.isNotBlank() &&
                    entity.roomId.isNotBlank() &&
                    !entity.type.equals(ChatMessageType.ONE_TIME_PHOTO.wireValue, ignoreCase = true)
            }
            .map { entity ->
                val parsedType = ChatMessageType.fromWire(entity.type)
                val keepMedia = when (parsedType) {
                    ChatMessageType.PHOTO, ChatMessageType.GIF -> includePhotosAndGifs
                    ChatMessageType.VOICE -> includeVoiceNotes
                    ChatMessageType.TEXT -> false
                    ChatMessageType.ONE_TIME_PHOTO -> false
                }
                val finalMediaBase64 = if (keepMedia) entity.mediaBase64 else ""
                val finalMediaUrl = if (keepMedia) entity.mediaUrl else ""
                if (keepMedia) {
                    when (parsedType) {
                        ChatMessageType.PHOTO, ChatMessageType.GIF -> {
                            if (finalMediaBase64.isNotBlank() || finalMediaUrl.isNotBlank()) {
                                photoGifIncluded++
                            }
                        }
                        ChatMessageType.VOICE -> {
                            if (finalMediaBase64.isNotBlank()) {
                                voiceIncluded++
                            }
                        }
                        else -> Unit
                    }
                }
                DriveBackupMessageDto(
                    messageId = entity.messageId,
                    roomId = entity.roomId,
                    senderId = entity.senderId,
                    senderName = entity.senderName,
                    senderTag = entity.senderTag,
                    memberUidsCsv = entity.memberUidsCsv,
                    publicCommunity = entity.publicCommunity,
                    type = entity.type,
                    text = entity.text,
                    replyToMessageId = entity.replyToMessageId,
                    replyToSenderName = entity.replyToSenderName,
                    replyToText = entity.replyToText,
                    mentionedUidsCsv = entity.mentionedUidsCsv,
                    mediaBase64 = finalMediaBase64,
                    mediaUrl = finalMediaUrl,
                    mediaDurationMs = entity.mediaDurationMs,
                    reactionsJson = entity.reactionsJson,
                    createdAtMs = entity.createdAtMs,
                    updatedAtMs = entity.updatedAtMs,
                )
            }

        val payload = DriveBackupPayload(
            formatVersion = 2,
            exportedAtMs = System.currentTimeMillis(),
            includedPhotosAndGifs = includePhotosAndGifs,
            includedVoiceNotes = includeVoiceNotes,
            messages = safeDtos,
        )
        val rawJsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val gzipBytes = gzipCompress(rawJsonBytes)

        val cleanPass = passphrase?.trim().orEmpty()
        val finalBytes = if (cleanPass.isNotEmpty()) {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
            val key = deriveAes256Key(cleanPass, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encrypted = cipher.doFinal(gzipBytes)

            ByteArrayOutputStream(MAGIC_ENC_GCM.size + salt.size + iv.size + encrypted.size).use { out ->
                out.write(MAGIC_ENC_GCM)
                out.write(salt)
                out.write(iv)
                out.write(encrypted)
                out.toByteArray()
            }
        } else {
            ByteArrayOutputStream(MAGIC_PLAIN_GZIP.size + gzipBytes.size).use { out ->
                out.write(MAGIC_PLAIN_GZIP)
                out.write(gzipBytes)
                out.toByteArray()
            }
        }

        return EncodedBackupResult(
            bytes = finalBytes,
            messageCount = safeDtos.size,
            includedPhotoGifCount = photoGifIncluded,
            includedVoiceCount = voiceIncluded,
        )
    }

    fun decodeBackup(
        bytes: ByteArray,
        ownerUid: String,
        passphrase: String? = null,
    ): Pair<List<ArchivedChatMessageEntity>, Boolean> {
        require(bytes.size > 4) { "Cloud backup file is empty or corrupted." }
        val header = bytes.copyOfRange(0, 4)

        val (gzipBytes, wasEncrypted) = when {
            header.contentEquals(MAGIC_ENC_GCM) -> {
                val cleanPass = passphrase?.trim().orEmpty()
                if (cleanPass.isEmpty()) throw DriveBackupPassphraseRequiredException()
                require(bytes.size > 4 + SALT_BYTES + IV_BYTES) { "Encrypted backup file is truncated." }

                val salt = bytes.copyOfRange(4, 4 + SALT_BYTES)
                val iv = bytes.copyOfRange(4 + SALT_BYTES, 4 + SALT_BYTES + IV_BYTES)
                val ciphertext = bytes.copyOfRange(4 + SALT_BYTES + IV_BYTES, bytes.size)

                val key = deriveAes256Key(cleanPass, salt)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                val decrypted = try {
                    cipher.doFinal(ciphertext)
                } catch (_: AEADBadTagException) {
                    throw DriveBackupWrongPassphraseException()
                } catch (_: Exception) {
                    throw DriveBackupWrongPassphraseException()
                }
                decrypted to true
            }

            header.contentEquals(MAGIC_PLAIN_GZIP) -> {
                bytes.copyOfRange(4, bytes.size) to false
            }

            else -> throw IllegalArgumentException("Unrecognized JH Music backup format.")
        }

        val jsonText = gzipDecompress(gzipBytes).toString(Charsets.UTF_8)
        val payload = json.decodeFromString<DriveBackupPayload>(jsonText)

        // Defense-in-depth: never restore View-Once photos even if tampered
        val entities = payload.messages
            .filter { dto ->
                dto.messageId.isNotBlank() &&
                    dto.roomId.isNotBlank() &&
                    !dto.type.equals(ChatMessageType.ONE_TIME_PHOTO.wireValue, ignoreCase = true)
            }
            .map { dto ->
                ArchivedChatMessageEntity(
                    ownerUid = ownerUid,
                    messageId = dto.messageId,
                    roomId = dto.roomId,
                    senderId = dto.senderId,
                    senderName = dto.senderName,
                    senderTag = dto.senderTag,
                    memberUidsCsv = dto.memberUidsCsv,
                    publicCommunity = dto.publicCommunity,
                    type = dto.type,
                    text = dto.text,
                    replyToMessageId = dto.replyToMessageId,
                    replyToSenderName = dto.replyToSenderName,
                    replyToText = dto.replyToText,
                    mentionedUidsCsv = dto.mentionedUidsCsv,
                    mediaBase64 = dto.mediaBase64,
                    mediaUrl = dto.mediaUrl,
                    mediaDurationMs = dto.mediaDurationMs,
                    reactionsJson = dto.reactionsJson,
                    createdAtMs = dto.createdAtMs,
                    updatedAtMs = dto.updatedAtMs,
                )
            }

        return entities to wasEncrypted
    }

    fun backupFileNameForUid(uid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
        val hexPrefix = digest.take(8).joinToString("") { "%02x".format(it) }
        return "jh_music_chat_backup_${hexPrefix}.jhb"
    }

    private fun deriveAes256Key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val raw = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (_: Exception) {
            val digest = MessageDigest.getInstance("SHA-256")
            var current = salt + passphrase.toByteArray(Charsets.UTF_8)
            repeat(10_000) { current = digest.digest(current) }
            current
        } finally {
            spec.clearPassword()
        }
        return SecretKeySpec(raw, "AES")
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun gzipDecompress(compressed: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
    }
}
