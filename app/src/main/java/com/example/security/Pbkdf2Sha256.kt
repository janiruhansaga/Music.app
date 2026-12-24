package com.example.security

import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor

/**
 * RFC 2898 PBKDF2-HMAC-SHA256 key derivation with a guaranteed standards-compliant fallback.
 *
 * Uses the platform JCA `PBKDF2WithHmacSHA256` provider when available (API 26+ and JVM),
 * and falls back to an exact RFC 2898 PBKDF2-HMAC-SHA256 implementation over `HmacSHA256`
 * on older Android API levels (API 24-25) so key derivation NEVER downgrades to raw SHA-256.
 */
object Pbkdf2Sha256 {

    const val DEFAULT_ITERATIONS = 120_000
    const val LEGACY_V1_ITERATIONS = 100_000
    const val KEY_LENGTH_256_BITS = 256
    const val KEY_LENGTH_32_BYTES = 32

    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS,
        keyLengthBytes: Int = KEY_LENGTH_32_BYTES,
    ): ByteArray {
        require(salt.isNotEmpty()) { "Salt must not be empty." }
        require(iterations >= 1) { "Iterations must be >= 1." }
        require(keyLengthBytes >= 1) { "Key length must be >= 1." }

        val spec = PBEKeySpec(password, salt, iterations, keyLengthBytes * 8)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            skf.generateSecret(spec).encoded
        } catch (_: Exception) {
            deriveWithHmacSha256(
                passwordBytes = String(password).toByteArray(Charsets.UTF_8),
                salt = salt,
                iterations = iterations,
                keyLengthBytes = keyLengthBytes,
            )
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * Exact RFC 2898 Section 5.2 PBKDF2 implementation using HmacSHA256.
     * Byte-for-byte identical to JCA `PBKDF2WithHmacSHA256`.
     */
    internal fun deriveWithHmacSha256(
        passwordBytes: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(passwordBytes, "HmacSHA256")
        mac.init(keySpec)

        val hLen = mac.macLength
        val blockCount = (keyLengthBytes + hLen - 1) / hLen
        val output = ByteArray(blockCount * hLen)
        val saltBlock = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltBlock, 0, salt.size)

        try {
            for (blockIndex in 1..blockCount) {
                saltBlock[salt.size] = (blockIndex ushr 24).toByte()
                saltBlock[salt.size + 1] = (blockIndex ushr 16).toByte()
                saltBlock[salt.size + 2] = (blockIndex ushr 8).toByte()
                saltBlock[salt.size + 3] = blockIndex.toByte()

                var u = mac.doFinal(saltBlock)
                val t = u.copyOf()
                for (i in 1 until iterations) {
                    u = mac.doFinal(u)
                    for (j in t.indices) {
                        t[j] = t[j] xor u[j]
                    }
                }
                System.arraycopy(t, 0, output, (blockIndex - 1) * hLen, hLen)
            }
        } finally {
            passwordBytes.fill(0)
        }

        return output.copyOf(keyLengthBytes)
    }
}
