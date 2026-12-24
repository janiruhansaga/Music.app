package com.example.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.chat.ChatMediaHelper
import com.example.util.CrashLogStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CrashLogAndStorageSecurityTest {

    @Test
    fun crashLogStore_redactsEmailsTokensJwtPassphrasesAndUidPaths() {
        val raw = """
            Error for janiruhansaga2025@gmail.com at users/AbCdEfGhIjKlMnOpQrStUvWxYz12
            Header: Authorization: Bearer eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturePayloadValue123
            Google OAuth: ya29.a0AfB_byC1234567890SecretToken
            URL: https://example.com/api?access_token=secret123&passphrase=myVaultPass!
            passphrase=SuperSecretVault99
        """.trimIndent()

        val redacted = CrashLogStore.redactSensitiveText(raw)
        assertFalse(redacted.contains("janiruhansaga2025@gmail.com"))
        assertFalse(redacted.contains("AbCdEfGhIjKlMnOpQrStUvWxYz12"))
        assertFalse(redacted.contains("ya29.a0AfB_byC1234567890SecretToken"))
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("myVaultPass!"))
        assertFalse(redacted.contains("SuperSecretVault99"))
        assertTrue(redacted.contains("[REDACTED_EMAIL]"))
        assertTrue(redacted.contains("[REDACTED_UID]"))
    }

    @Test
    fun chatMediaHelper_sweepOrphanedVoiceCacheDeletesTempFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recFile = File(context.cacheDir, "jh_voice_12345.m4a").apply { writeBytes(ByteArray(256) { 7 }) }
        val playFile = File(context.cacheDir, "jh_play_voice_67890.m4a").apply { writeBytes(ByteArray(256) { 9 }) }
        val unrelated = File(context.cacheDir, "keep_me.txt").apply { writeText("ok") }

        ChatMediaHelper.sweepOrphanedVoiceCache(context)

        assertFalse(recFile.exists())
        assertFalse(playFile.exists())
        assertTrue(unrelated.exists())
        unrelated.delete()
    }

    @Test
    fun secureStorageFactory_detectsRobolectricTestEnvironmentAndCreatesPrefs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(SecureStorageFactory.isRobolectricEnvironment())
        val prefs = SecureStorageFactory.createEncryptedPrefs(context, "test_security_prefs")
        prefs.edit().putString("k", "v").commit()
        assertTrue(prefs.getString("k", null) == "v")
    }
}
