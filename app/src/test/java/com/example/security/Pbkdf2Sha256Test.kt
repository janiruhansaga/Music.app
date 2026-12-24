package com.example.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Pbkdf2Sha256Test {

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun deriveWithHmacSha256_matchesRfcTestVectors() {
        // Standard PBKDF2-HMAC-SHA256 test vector: password="password", salt="salt", c=1, dkLen=32
        val dk1 = Pbkdf2Sha256.deriveWithHmacSha256(
            passwordBytes = "password".toByteArray(Charsets.UTF_8),
            salt = "salt".toByteArray(Charsets.UTF_8),
            iterations = 1,
            keyLengthBytes = 32,
        )
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            dk1.toHex(),
        )

        // c=2, dkLen=32
        val dk2 = Pbkdf2Sha256.deriveWithHmacSha256(
            passwordBytes = "password".toByteArray(Charsets.UTF_8),
            salt = "salt".toByteArray(Charsets.UTF_8),
            iterations = 2,
            keyLengthBytes = 32,
        )
        assertEquals(
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            dk2.toHex(),
        )

        // c=4096, dkLen=32
        val dk4096 = Pbkdf2Sha256.deriveWithHmacSha256(
            passwordBytes = "password".toByteArray(Charsets.UTF_8),
            salt = "salt".toByteArray(Charsets.UTF_8),
            iterations = 4096,
            keyLengthBytes = 32,
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            dk4096.toHex(),
        )
    }

    @Test
    fun deriveKey_matchesPureHmacFallbackByteForByte() {
        val salt = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val jcaResult = Pbkdf2Sha256.deriveKey(
            password = "StrongBackupPass!2026".toCharArray(),
            salt = salt,
            iterations = 1_000,
            keyLengthBytes = 32,
        )
        val fallbackResult = Pbkdf2Sha256.deriveWithHmacSha256(
            passwordBytes = "StrongBackupPass!2026".toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = 1_000,
            keyLengthBytes = 32,
        )
        assertArrayEquals(jcaResult, fallbackResult)
    }
}
