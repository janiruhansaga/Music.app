package com.example.security

import androidx.test.core.app.ApplicationProvider
import com.example.chat.ChatLockManager
import com.example.chat.PasscodeVerifyResult
import com.example.chat.archive.ChatFieldCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatLockSecurityTest {

    @Test
    fun chatLock_enforcesPerUidIsolationDefaultHiddenPreviewAndCurrentPinOnChange() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val aliceLock = ChatLockManager(context, ownerUid = "uid_alice_lock_test")
        val bobLock = ChatLockManager(context, ownerUid = "uid_bob_lock_test")

        // Privacy by default: hideNotificationPreview defaults to true
        assertTrue(aliceLock.shouldHideNotificationPreview())
        assertTrue(bobLock.shouldHideNotificationPreview())

        // Alice sets passcode
        assertTrue(aliceLock.savePasscode("1234", enableBiometric = false).isSuccess)
        assertTrue(aliceLock.verifyPasscode("1234"))

        // Bob is isolated and does not inherit Alice's passcode
        assertFalse(bobLock.verifyPasscode("1234"))

        // Direct savePasscode cannot silently overwrite an existing passcode
        assertTrue(aliceLock.savePasscode("9999", enableBiometric = false).isFailure)

        // changePasscode rejects wrong current PIN
        assertTrue(aliceLock.changePasscode("0000", "5678", enableBiometric = false).isFailure)
        assertTrue(aliceLock.verifyPasscode("1234"))

        // changePasscode succeeds with correct current PIN
        assertTrue(aliceLock.changePasscode("1234", "5678", enableBiometric = false).isSuccess)
        assertTrue(aliceLock.verifyPasscode("5678"))
        assertFalse(aliceLock.verifyPasscode("1234"))
    }

    @Test
    fun chatLock_enforcesPersistentBruteForceLockout() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val lock = ChatLockManager(context, ownerUid = "uid_lockout_test")
        assertTrue(lock.savePasscode("4321", enableBiometric = false).isSuccess)

        val baseTime = 1_700_000_000_000L
        repeat(4) { attempt ->
            val res = lock.verifyPasscodeDetailed("9999", nowMs = baseTime + attempt * 1000L)
            assertTrue("Attempt ${attempt + 1} should be Invalid", res is PasscodeVerifyResult.Invalid)
        }

        // 5th failed attempt triggers 30s lockout
        val fifth = lock.verifyPasscodeDetailed("9999", nowMs = baseTime + 5_000L)
        assertTrue("5th failed attempt must trigger lockout", fifth is PasscodeVerifyResult.LockedOut)
        assertEquals(30, (fifth as PasscodeVerifyResult.LockedOut).remainingSeconds)

        // Even the correct PIN is rejected while locked out
        val duringLockout = lock.verifyPasscodeDetailed("4321", nowMs = baseTime + 10_000L)
        assertTrue(duringLockout is PasscodeVerifyResult.LockedOut)

        // After 31s lockout expires, correct PIN succeeds
        val afterLockout = lock.verifyPasscodeDetailed("4321", nowMs = baseTime + 36_000L)
        assertTrue(afterLockout is PasscodeVerifyResult.Success)
    }

    @Test
    fun chatFieldCipher_encryptsPerUidAndRejectsCrossUidDecryption() {
        val plaintext = "Confidential chat message 🎵"
        val cipherText = ChatFieldCipher.encrypt("uid_alice_field", plaintext)
        assertTrue(ChatFieldCipher.isEncryptedValue(cipherText))
        assertNotEquals(plaintext, cipherText)

        // Same UID decrypts cleanly
        assertEquals(plaintext, ChatFieldCipher.decrypt("uid_alice_field", cipherText))

        // Different UID cannot decrypt (key + AAD bound)
        assertEquals("", ChatFieldCipher.decrypt("uid_bob_field", cipherText))

        // Legacy unencrypted rows remain readable for seamless migration
        assertEquals("legacy plaintext row", ChatFieldCipher.decrypt("uid_alice_field", "legacy plaintext row"))
    }
}
