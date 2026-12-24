package com.example.chat.archive

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts sensitive archived chat fields at rest inside the per-UID Room database using
 * per-user Android Keystore AES-256-GCM keys with AAD bound to the owner's Firebase UID.
 *
 * Backward-compatible read path: legacy unencrypted rows (not prefixed with `ENC1:`) are
 * returned unchanged on read and transparently encrypted on the next write.
 */
object ChatFieldCipher {

    private const val PREFIX = "ENC1:"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS_PREFIX = "jh_chat_archive_field_key_"
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val testKeyCache = mutableMapOf<String, SecretKey>()

    fun encrypt(ownerUid: String, plaintext: String): String {
        if (plaintext.isEmpty() || ownerUid.isBlank()) return plaintext
        if (plaintext.startsWith(PREFIX)) return plaintext
        val key = getOrCreateKey(ownerUid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aadForUid(ownerUid))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(ownerUid: String, stored: String): String {
        if (stored.isEmpty() || !stored.startsWith(PREFIX)) return stored
        if (ownerUid.isBlank()) return ""
        return runCatching {
            val encoded = stored.removePrefix(PREFIX)
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) return@runCatching ""
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ciphertext = combined.copyOfRange(IV_BYTES, combined.size)
            val key = getOrCreateKey(ownerUid)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aadForUid(ownerUid))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun isEncryptedValue(value: String): Boolean = value.startsWith(PREFIX)

    private fun aadForUid(ownerUid: String): ByteArray =
        "JHChatField|v1|$ownerUid".toByteArray(Charsets.UTF_8)

    private fun keyAliasForUid(ownerUid: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(ownerUid.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return "$KEY_ALIAS_PREFIX$hash"
    }

    @Synchronized
    private fun getOrCreateKey(ownerUid: String): SecretKey {
        if (isRobolectricEnvironment()) {
            return testKeyCache.getOrPut(ownerUid) {
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest("robolectric_chat_key:$ownerUid".toByteArray(Charsets.UTF_8))
                SecretKeySpec(digest, "AES")
            }
        }

        val alias = keyAliasForUid(ownerUid)
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun isRobolectricEnvironment(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
}
