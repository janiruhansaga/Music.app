package com.example.chat.archive

import com.example.chat.ChatMessageType
import com.example.security.Pbkdf2Sha256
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
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class DriveBackupPassphraseRequiredException :
    Exception("This cloud backup is encrypted. Enter your backup passphrase to restore.")

class DriveBackupWrongPassphraseException :
    Exception("Incorrect backup passphrase. Please check and try again.")

class DriveBackupEncryptionDowngradeException :
    Exception(
        "Your existing cloud backup is end-to-end encrypted. Enter your backup passphrase to " +
            "update it without downgrading encryption.",
    )

class DriveBackupWeakPassphraseException :
    Exception("Backup passphrase must be at least 8 characters long.")

class DriveBackupSizeLimitException :
    Exception("Cloud backup archive exceeds the maximum safe decompression size.")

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
 * Security hardening:
 * - Format `JHE2`: PBKDF2-HMAC-SHA256 (120,000 iterations, RFC 2898) + AES-256-GCM with AAD
 *   binding format version, schema version, and authenticated Firebase UID.
 * - Backward-compatible decryption of legacy `JHE1` (100,000 iterations, no AAD) and `JHB1` backups.
 * - Bounded GZIP decompression (8 MiB max) preventing zip-bomb / OOM attacks.
 * - Minimum passphrase length (>= 8 chars) for encrypted backups.
 * - SECURITY INVARIANT: View-Once (`one_time_photo`) messages are stripped during both encoding
 *   and decoding so they can never enter or leave cloud backups.
 */
object GoogleDriveBackupCrypto {

    private val MAGIC_PLAIN_GZIP = byteArrayOf('J'.code.toByte(), 'H'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    private val MAGIC_ENC_GCM_V1 = byteArrayOf('J'.code.toByte(), 'H'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    private val MAGIC_ENC_GCM_V2 = byteArrayOf('J'.code.toByte(), 'H'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024 // 8 MiB zip-bomb guard

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun isEncryptedPayloadBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val header = bytes.copyOfRange(0, 4)
        return header.contentEquals(MAGIC_ENC_GCM_V2) || header.contentEquals(MAGIC_ENC_GCM_V1)
    }

    fun hasValidBackupHeader(bytes: ByteArray): Boolean {
        return detectBackupFormatVersion(bytes).isNotEmpty()
    }

    fun detectBackupFormatVersion(bytes: ByteArray): String {
        if (bytes.size < 4) return ""
        val header = bytes.copyOfRange(0, 4)
        return when {
            header.contentEquals(MAGIC_ENC_GCM_V2) -> "JHE2"
            header.contentEquals(MAGIC_ENC_GCM_V1) -> "JHE1"
            header.contentEquals(MAGIC_PLAIN_GZIP) -> "JHB1"
            else -> ""
        }
    }

    fun encodeBackup(
        messages: List<ArchivedChatMessageEntity>,
        passphrase: String? = null,
        includePhotosAndGifs: Boolean = true,
        includeVoiceNotes: Boolean = true,
        ownerUid: String = "",
    ): EncodedBackupResult {
        val cleanPass = passphrase?.trim().orEmpty()
        if (cleanPass.isNotEmpty() && cleanPass.length < MIN_PASSPHRASE_LENGTH) {
            throw DriveBackupWeakPassphraseException()
        }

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

        val finalBytes = if (cleanPass.isNotEmpty()) {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
            val key = deriveAes256Key(cleanPass, salt, Pbkdf2Sha256.DEFAULT_ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(v2Aad(ownerUid))
            val encrypted = cipher.doFinal(gzipBytes)

            ByteArrayOutputStream(MAGIC_ENC_GCM_V2.size + salt.size + iv.size + encrypted.size).use { out ->
                out.write(MAGIC_ENC_GCM_V2)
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
            header.contentEquals(MAGIC_ENC_GCM_V2) -> {
                val cleanPass = passphrase?.trim().orEmpty()
                if (cleanPass.isEmpty()) throw DriveBackupPassphraseRequiredException()
                require(bytes.size > 4 + SALT_BYTES + IV_BYTES) { "Encrypted backup file is truncated." }

                val salt = bytes.copyOfRange(4, 4 + SALT_BYTES)
                val iv = bytes.copyOfRange(4 + SALT_BYTES, 4 + SALT_BYTES + IV_BYTES)
                val ciphertext = bytes.copyOfRange(4 + SALT_BYTES + IV_BYTES, bytes.size)

                val key = deriveAes256Key(cleanPass, salt, Pbkdf2Sha256.DEFAULT_ITERATIONS)
                val decrypted = decryptGcm(key, iv, ciphertext, aad = v2Aad(ownerUid))
                decrypted to true
            }

            header.contentEquals(MAGIC_ENC_GCM_V1) -> {
                // Backward-compatible legacy JHE1 decryption (100,000 iterations, no AAD)
                val cleanPass = passphrase?.trim().orEmpty()
                if (cleanPass.isEmpty()) throw DriveBackupPassphraseRequiredException()
                require(bytes.size > 4 + SALT_BYTES + IV_BYTES) { "Encrypted backup file is truncated." }

                val salt = bytes.copyOfRange(4, 4 + SALT_BYTES)
                val iv = bytes.copyOfRange(4 + SALT_BYTES, 4 + SALT_BYTES + IV_BYTES)
                val ciphertext = bytes.copyOfRange(4 + SALT_BYTES + IV_BYTES, bytes.size)

                val key = deriveAes256Key(cleanPass, salt, Pbkdf2Sha256.LEGACY_V1_ITERATIONS)
                val decrypted = decryptGcm(key, iv, ciphertext, aad = null)
                decrypted to true
            }

            header.contentEquals(MAGIC_PLAIN_GZIP) -> {
                bytes.copyOfRange(4, bytes.size) to false
            }

            else -> throw IllegalArgumentException("Unrecognized JH Music backup format.")
        }

        val jsonText = gzipDecompressBounded(gzipBytes, MAX_DECOMPRESSED_BYTES).toString(Charsets.UTF_8)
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

    private fun v2Aad(ownerUid: String): ByteArray =
        "JHE2|schema=2|uid=${ownerUid.trim()}".toByteArray(Charsets.UTF_8)

    private fun decryptGcm(
        key: SecretKeySpec,
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return try {
            cipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            throw DriveBackupWrongPassphraseException()
        } catch (_: Exception) {
            throw DriveBackupWrongPassphraseException()
        }
    }

    private fun deriveAes256Key(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val raw = Pbkdf2Sha256.deriveKey(
            password = passphrase.toCharArray(),
            salt = salt,
            iterations = iterations,
            keyLengthBytes = Pbkdf2Sha256.KEY_LENGTH_32_BYTES,
        )
        return SecretKeySpec(raw, "AES")
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    internal fun gzipDecompressBounded(compressed: ByteArray, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var totalRead = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            while (true) {
                val read = gis.read(buffer)
                if (read < 0) break
                totalRead += read
                if (totalRead > maxBytes) {
                    throw DriveBackupSizeLimitException()
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }
}
