package com.example.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.chat.ChatMessageType
import com.example.chat.archive.ArchivedChatMessageEntity
import com.example.chat.archive.DriveBackupEncryptionDowngradeException
import com.example.chat.archive.GoogleDriveBackupCrypto
import com.example.chat.archive.GoogleDriveChatBackupManager
import com.example.chat.archive.RemoteBackupDocData
import com.example.chat.archive.RemoteChatBackupStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreshDeviceBackupMetadataTest {

    private class FakeRemoteChatBackupStore : RemoteChatBackupStore {
        val archiveDocs = mutableMapOf<String, RemoteBackupDocData>()
        val metaDocs = mutableMapOf<String, RemoteBackupDocData>()
        var metadataFetchCount = 0
        var archiveFetchCount = 0
        var lastSavedArchiveFields: Map<String, Any>? = null
        var lastSavedMetaFields: Map<String, Any>? = null

        override suspend fun getMetadataDoc(ownerUid: String): RemoteBackupDocData {
            metadataFetchCount++
            return metaDocs[ownerUid] ?: RemoteBackupDocData(exists = false)
        }

        override suspend fun getArchiveDoc(ownerUid: String): RemoteBackupDocData {
            archiveFetchCount++
            return archiveDocs[ownerUid] ?: RemoteBackupDocData(exists = false)
        }

        override suspend fun saveArchiveDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean) {
            lastSavedArchiveFields = fields
            val existing = archiveDocs[ownerUid]
            archiveDocs[ownerUid] = RemoteBackupDocData(
                exists = true,
                userId = (fields["userId"] as? String) ?: existing?.userId ?: ownerUid,
                schemaVersion = (fields["schemaVersion"] as? Int) ?: existing?.schemaVersion,
                backupFormatVersion = (fields["backupFormatVersion"] as? String) ?: existing?.backupFormatVersion,
                payloadBase64 = (fields["payloadBase64"] as? String) ?: existing?.payloadBase64,
                sizeBytes = (fields["sizeBytes"] as? Long) ?: existing?.sizeBytes,
                itemCount = (fields["itemCount"] as? Int) ?: existing?.itemCount,
                photoGifCount = (fields["photoGifCount"] as? Int) ?: existing?.photoGifCount,
                voiceCount = (fields["voiceCount"] as? Int) ?: existing?.voiceCount,
                encrypted = (fields["encrypted"] as? Boolean) ?: existing?.encrypted,
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        override suspend fun saveMetadataDoc(ownerUid: String, fields: Map<String, Any>, exists: Boolean) {
            lastSavedMetaFields = fields
            val existing = metaDocs[ownerUid]
            metaDocs[ownerUid] = RemoteBackupDocData(
                exists = true,
                userId = (fields["userId"] as? String) ?: existing?.userId ?: ownerUid,
                schemaVersion = (fields["schemaVersion"] as? Int) ?: existing?.schemaVersion,
                backupFormatVersion = (fields["backupFormatVersion"] as? String) ?: existing?.backupFormatVersion,
                sizeBytes = (fields["sizeBytes"] as? Long) ?: existing?.sizeBytes,
                itemCount = (fields["itemCount"] as? Int) ?: existing?.itemCount,
                photoGifCount = (fields["photoGifCount"] as? Int) ?: existing?.photoGifCount,
                voiceCount = (fields["voiceCount"] as? Int) ?: existing?.voiceCount,
                encrypted = (fields["encrypted"] as? Boolean) ?: existing?.encrypted,
                integrityVerified = (fields["integrityVerified"] as? Boolean) ?: existing?.integrityVerified,
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        override suspend fun deleteArchiveDoc(ownerUid: String) {
            archiveDocs.remove(ownerUid)
        }

        override suspend fun deleteMetadataDoc(ownerUid: String) {
            metaDocs.remove(ownerUid)
        }

        override fun archivePath(ownerUid: String): String = "users/$ownerUid/backups/chat_archive"
        override fun metadataPath(ownerUid: String): String = "users/$ownerUid/backups/chat_archive_meta"
    }

    @Test
    fun freshDevice_inspectRemoteBackupReadsOnlyCloudMetadataWithoutDownloadingPayload() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_fresh_device_alice_${System.nanoTime()}"
        val store = FakeRemoteChatBackupStore()
        val backupTs = 1_760_000_000_000L

        store.metaDocs[uid] = RemoteBackupDocData(
            exists = true,
            userId = uid,
            schemaVersion = 2,
            backupFormatVersion = "JHE2",
            sizeBytes = 184_320L,
            itemCount = 42,
            photoGifCount = 7,
            voiceCount = 3,
            encrypted = true,
            integrityVerified = true,
            createdAtMs = backupTs - 10_000L,
            updatedAtMs = backupTs,
        )

        val manager = GoogleDriveChatBackupManager(
            appContext = context,
            remoteStore = store,
            currentUidProvider = { uid },
        )

        // Confirm local DataStore starts completely empty (simulating brand-new phone / reinstall)
        val initialCfg = manager.getConfig(uid)
        assertEquals(0, initialCfg.lastBackupMessageCount)
        assertEquals(0, initialCfg.lastBackupPhotoGifCount)
        assertEquals(0, initialCfg.lastBackupVoiceCount)

        val result = manager.inspectRemoteBackup(accessToken = uid, ownerUid = uid)
        assertTrue(result.isSuccess)
        val info = result.getOrNull()
        assertNotNull(info)
        info!!

        // Must NOT download full chat_archive payload just to inspect metadata!
        assertEquals(1, store.metadataFetchCount)
        assertEquals(0, store.archiveFetchCount)

        // Verify all cloud metadata fields are surfaced accurately before restoring
        assertEquals(42, info.messageCount)
        assertEquals(7, info.includedPhotoGifCount)
        assertEquals(3, info.includedVoiceCount)
        assertEquals(184_320L, info.sizeBytes)
        assertEquals(backupTs, info.updatedAtMs)
        assertTrue(info.encrypted)
        assertEquals(2, info.schemaVersion)
        assertEquals("JHE2", info.backupFormatVersion)
        assertTrue(info.hasMediaCountsMetadata)
        assertTrue(info.integrityVerified)
        assertEquals(uid, info.ownerUid)

        // Local DataStore cache is now synced from cloud metadata
        val refreshedCfg = manager.getConfig(uid)
        assertEquals(42, refreshedCfg.lastBackupMessageCount)
        assertEquals(7, refreshedCfg.lastBackupPhotoGifCount)
        assertEquals(3, refreshedCfg.lastBackupVoiceCount)
        assertTrue(refreshedCfg.lastBackupEncrypted)
    }

    @Test
    fun inspectRemoteBackup_ignoresStaleLocalDataStoreAndUsesCloudCounts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_stale_local_${System.nanoTime()}"
        val store = FakeRemoteChatBackupStore()

        val manager = GoogleDriveChatBackupManager(
            appContext = context,
            remoteStore = store,
            currentUidProvider = { uid },
        )

        // First upload seeds local DataStore with 1 message, 1 photo, 1 voice
        val initialMsgs = listOf(
            ArchivedChatMessageEntity(
                ownerUid = uid,
                messageId = "p1",
                roomId = "r1",
                senderId = uid,
                senderName = "Alice",
                type = ChatMessageType.PHOTO.wireValue,
                mediaBase64 = "aGVsbG8=",
                createdAtMs = 1_700_000_000_000L,
                updatedAtMs = 1_700_000_000_000L,
            ),
            ArchivedChatMessageEntity(
                ownerUid = uid,
                messageId = "v1",
                roomId = "r1",
                senderId = uid,
                senderName = "Alice",
                type = ChatMessageType.VOICE.wireValue,
                mediaBase64 = "dm9pY2U=",
                createdAtMs = 1_700_000_001_000L,
                updatedAtMs = 1_700_000_001_000L,
            ),
        )
        val uploadRes = manager.uploadBackup(uid, uid, initialMsgs, passphrase = "StrongPassword!1")
        assertTrue(uploadRes.isSuccess)
        assertEquals(1, store.metaDocs[uid]?.photoGifCount)
        assertEquals(1, store.metaDocs[uid]?.voiceCount)
        assertEquals("JHE2", store.metaDocs[uid]?.backupFormatVersion)

        // Simulate another device updating cloud metadata to 15 messages, 5 photos, 4 voice notes
        store.metaDocs[uid] = store.metaDocs[uid]!!.copy(
            itemCount = 15,
            photoGifCount = 5,
            voiceCount = 4,
            sizeBytes = 92_000L,
        )
        store.archiveFetchCount = 0

        val inspectRes = manager.inspectRemoteBackup(uid, uid)
        assertTrue(inspectRes.isSuccess)
        val remote = inspectRes.getOrThrow()!!
        assertEquals(0, store.archiveFetchCount)
        assertEquals(15, remote.messageCount)
        assertEquals(5, remote.includedPhotoGifCount)
        assertEquals(4, remote.includedVoiceCount)
    }

    @Test
    fun inspectRemoteBackup_handlesLegacyArchiveWithoutMetadataDocGracefully() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_legacy_backup_${System.nanoTime()}"
        val store = FakeRemoteChatBackupStore()

        // Build an authentic legacy JHE1 backup with NO chat_archive_meta doc and NO photoGifCount/voiceCount fields
        val plain = GoogleDriveBackupCrypto.encodeBackup(
            messages = listOf(
                ArchivedChatMessageEntity(
                    ownerUid = uid,
                    messageId = "m_leg_1",
                    roomId = "r1",
                    senderId = uid,
                    senderName = "Alice",
                    type = ChatMessageType.TEXT.wireValue,
                    text = "Legacy message",
                    createdAtMs = 1_700_000_000_000L,
                    updatedAtMs = 1_700_000_000_000L,
                ),
            ),
            passphrase = null,
            ownerUid = uid,
        )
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
        val jhe1Bytes = ByteArrayOutputStream().apply {
            write("JHE1".toByteArray(Charsets.US_ASCII))
            write(salt)
            write(iv)
            write(cipher.doFinal(rawGzip))
        }.toByteArray()

        store.archiveDocs[uid] = RemoteBackupDocData(
            exists = true,
            userId = uid,
            schemaVersion = null, // older record missing schemaVersion, photoGifCount, voiceCount, backupFormatVersion
            backupFormatVersion = null,
            payloadBase64 = Base64.getEncoder().encodeToString(jhe1Bytes),
            sizeBytes = jhe1Bytes.size.toLong(),
            itemCount = 1,
            photoGifCount = null,
            voiceCount = null,
            encrypted = true,
            updatedAtMs = 1_710_000_000_000L,
        )

        val manager = GoogleDriveChatBackupManager(
            appContext = context,
            remoteStore = store,
            currentUidProvider = { uid },
        )

        val res = manager.inspectRemoteBackup(uid, uid)
        assertTrue(res.isSuccess)
        val info = res.getOrThrow()!!
        assertEquals(1, store.metadataFetchCount)
        assertEquals(1, store.archiveFetchCount)
        assertEquals(1, info.messageCount)
        assertEquals(0, info.includedPhotoGifCount)
        assertEquals(0, info.includedVoiceCount)
        assertFalse(info.hasMediaCountsMetadata)
        assertTrue(info.encrypted)
        assertTrue(info.integrityVerified)
        assertEquals("JHE1", info.backupFormatVersion)
        assertEquals(1, info.schemaVersion)
    }

    @Test
    fun inspectAndUpload_enforcesUidIsolationAndAntiDowngrade() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val aliceUid = "uid_alice_iso_${System.nanoTime()}"
        val bobUid = "uid_bob_iso_${System.nanoTime()}"
        val store = FakeRemoteChatBackupStore()

        store.metaDocs[aliceUid] = RemoteBackupDocData(
            exists = true,
            userId = bobUid, // tampered owner field
            schemaVersion = 2,
            sizeBytes = 1024L,
            itemCount = 5,
            photoGifCount = 1,
            voiceCount = 1,
            encrypted = true,
            integrityVerified = true,
        )

        val managerAsAlice = GoogleDriveChatBackupManager(
            appContext = context,
            remoteStore = store,
            currentUidProvider = { aliceUid },
        )

        // Mismatched document owner rejected
        val mismatchDoc = managerAsAlice.inspectRemoteBackup(aliceUid, aliceUid)
        assertTrue(mismatchDoc.isFailure)
        assertTrue(mismatchDoc.exceptionOrNull() is SecurityException)

        // Cross-account access rejected
        val crossAccount = managerAsAlice.inspectRemoteBackup(aliceUid, bobUid)
        assertTrue(crossAccount.isFailure)

        // Anti-downgrade guard blocks overwriting encrypted remote metadata with plaintext
        store.metaDocs[aliceUid] = store.metaDocs[aliceUid]!!.copy(userId = aliceUid, encrypted = true)
        val downgradeRes = managerAsAlice.uploadBackup(
            accessToken = aliceUid,
            ownerUid = aliceUid,
            messages = listOf(
                ArchivedChatMessageEntity(
                    ownerUid = aliceUid,
                    messageId = "m1",
                    roomId = "r1",
                    senderId = aliceUid,
                    senderName = "Alice",
                    type = ChatMessageType.TEXT.wireValue,
                    text = "Attempted plaintext overwrite",
                    createdAtMs = 1_700_000_000_000L,
                    updatedAtMs = 1_700_000_000_000L,
                ),
            ),
            passphrase = null,
        )
        assertTrue(downgradeRes.isFailure)
        assertTrue(downgradeRes.exceptionOrNull() is DriveBackupEncryptionDowngradeException)
    }
}
