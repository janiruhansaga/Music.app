package com.example.security

import com.example.chat.ChatMessageType
import com.example.chat.archive.ArchivedChatMessageEntity
import com.example.chat.archive.DriveBackupPassphraseRequiredException
import com.example.chat.archive.DriveBackupSizeLimitException
import com.example.chat.archive.DriveBackupWeakPassphraseException
import com.example.chat.archive.DriveBackupWrongPassphraseException
import com.example.chat.archive.GoogleDriveBackupCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoAndDowngradeTest {

    private fun sampleMessage(
        id: String,
        ownerUid: String = "uid_alice_123456",
        type: String = ChatMessageType.TEXT.wireValue,
        text: String = "Hello encrypted backup",
    ) = ArchivedChatMessageEntity(
        ownerUid = ownerUid,
        messageId = id,
        roomId = "room_1",
        senderId = ownerUid,
        senderName = "Alice",
        type = type,
        text = text,
        createdAtMs = 1_700_000_000_000L,
        updatedAtMs = 1_700_000_000_000L,
    )

    @Test
    fun encodeAndDecode_jhe2_roundTripSucceedsAndExcludesViewOnce() {
        val messages = listOf(
            sampleMessage("m1", text = "Keep this message"),
            sampleMessage("m2", type = ChatMessageType.ONE_TIME_PHOTO.wireValue, text = "Secret once"),
        )

        val encoded = GoogleDriveBackupCrypto.encodeBackup(
            messages = messages,
            passphrase = "MyStrongPassphrase!99",
            ownerUid = "uid_alice_123456",
        )

        assertEquals(1, encoded.messageCount)
        assertTrue(GoogleDriveBackupCrypto.isEncryptedPayloadBytes(encoded.bytes))
        assertTrue(GoogleDriveBackupCrypto.hasValidBackupHeader(encoded.bytes))
        assertEquals("JHE2", String(encoded.bytes.copyOfRange(0, 4), Charsets.US_ASCII))

        val (restored, wasEncrypted) = GoogleDriveBackupCrypto.decodeBackup(
            bytes = encoded.bytes,
            ownerUid = "uid_alice_123456",
            passphrase = "MyStrongPassphrase!99",
        )
        assertTrue(wasEncrypted)
        assertEquals(1, restored.size)
        assertEquals("m1", restored[0].messageId)
        assertEquals("Keep this message", restored[0].text)
    }

    @Test
    fun decode_jhe2_rejectsDifferentUidAadAndWrongPassphraseAndMissingPassphrase() {
        val encoded = GoogleDriveBackupCrypto.encodeBackup(
            messages = listOf(sampleMessage("m1")),
            passphrase = "CorrectPassphrase123",
            ownerUid = "uid_alice_123456",
        )

        // Missing passphrase -> DriveBackupPassphraseRequiredException
        try {
            GoogleDriveBackupCrypto.decodeBackup(encoded.bytes, ownerUid = "uid_alice_123456", passphrase = "")
            fail("Expected DriveBackupPassphraseRequiredException")
        } catch (_: DriveBackupPassphraseRequiredException) {
            // expected
        }

        // Wrong passphrase -> DriveBackupWrongPassphraseException
        try {
            GoogleDriveBackupCrypto.decodeBackup(encoded.bytes, ownerUid = "uid_alice_123456", passphrase = "WrongPassword999")
            fail("Expected DriveBackupWrongPassphraseException")
        } catch (_: DriveBackupWrongPassphraseException) {
            // expected
        }

        // Cross-account UID replay -> AAD mismatch rejects decryption
        try {
            GoogleDriveBackupCrypto.decodeBackup(encoded.bytes, ownerUid = "uid_bob_999999", passphrase = "CorrectPassphrase123")
            fail("Expected AAD rejection for mismatched ownerUid")
        } catch (_: DriveBackupWrongPassphraseException) {
            // expected
        }
    }

    @Test(expected = DriveBackupWeakPassphraseException::class)
    fun encode_rejectsPassphraseShorterThan8Chars() {
        GoogleDriveBackupCrypto.encodeBackup(
            messages = listOf(sampleMessage("m1")),
            passphrase = "short7!",
            ownerUid = "uid_alice_123456",
        )
    }

    @Test
    fun decode_legacyJhe1AndPlainJhb1_remainBackwardCompatible() {
        // 1. Plain JHB1 compatibility
        val plain = GoogleDriveBackupCrypto.encodeBackup(
            messages = listOf(sampleMessage("m_plain", text = "Legacy plain")),
            passphrase = null,
            ownerUid = "uid_alice_123456",
        )
        assertFalse(GoogleDriveBackupCrypto.isEncryptedPayloadBytes(plain.bytes))
        val (plainRestored, plainEncrypted) = GoogleDriveBackupCrypto.decodeBackup(plain.bytes, "uid_alice_123456")
        assertFalse(plainEncrypted)
        assertEquals(1, plainRestored.size)
        assertEquals("Legacy plain", plainRestored[0].text)

        // 2. Construct authentic legacy JHE1 payload (100k PBKDF2-HMAC-SHA256, no AAD)
        val rawGzip = plain.bytes.copyOfRange(4, plain.bytes.size)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val keyBytes = Pbkdf2Sha256.deriveKey(
            password = "LegacyPass123!".toCharArray(),
            salt = salt,
            iterations = Pbkdf2Sha256.LEGACY_V1_ITERATIONS,
            keyLengthBytes = 32,
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(rawGzip)
        val jhe1Bytes = ByteArrayOutputStream().apply {
            write("JHE1".toByteArray(Charsets.US_ASCII))
            write(salt)
            write(iv)
            write(encrypted)
        }.toByteArray()

        assertTrue(GoogleDriveBackupCrypto.isEncryptedPayloadBytes(jhe1Bytes))
        val (legacyRestored, wasEncrypted) = GoogleDriveBackupCrypto.decodeBackup(
            bytes = jhe1Bytes,
            ownerUid = "uid_alice_123456",
            passphrase = "LegacyPass123!",
        )
        assertTrue(wasEncrypted)
        assertEquals(1, legacyRestored.size)
        assertEquals("Legacy plain", legacyRestored[0].text)
    }

    @Test(expected = DriveBackupSizeLimitException::class)
    fun gzipDecompressBounded_blocksZipBombExceedingLimit() {
        val largeData = ByteArray(128 * 1024) { 'A'.code.toByte() }
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(largeData) }
        GoogleDriveBackupCrypto.gzipDecompressBounded(bos.toByteArray(), maxBytes = 64 * 1024)
    }
}
