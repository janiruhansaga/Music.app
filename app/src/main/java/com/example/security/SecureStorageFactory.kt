package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

class SecureStorageUnavailableException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/**
 * Factory for Android Keystore-backed [EncryptedSharedPreferences] using AES-256-GCM master keys,
 * AES-256-SIV key encryption, and AES-256-GCM value encryption.
 *
 * Security policy (Fail-Closed):
 * - Attempts one automatic recovery if a hardware Keystore entry becomes corrupted (e.g., after
 *   OS lock-screen reset) by deleting the unreadable ciphertext file and recreating an encrypted store.
 * - NEVER silently downgrades to plaintext SharedPreferences on real Android devices; throws
 *   [SecureStorageUnavailableException] if Keystore encryption cannot be initialized.
 * - Plaintext fallback is permitted ONLY under Robolectric JVM unit tests (`Build.FINGERPRINT == "robolectric"`).
 */
object SecureStorageFactory {

    @Volatile
    var isHardwareBackedEncryptionActive: Boolean = false
        private set

    fun createEncryptedPrefs(
        context: Context,
        fileName: String,
    ): SharedPreferences {
        val appContext = context.applicationContext
        return try {
            buildEncryptedPrefs(appContext, fileName).also {
                isHardwareBackedEncryptionActive = true
            }
        } catch (_: Exception) {
            // Keystore entry or encrypted XML was corrupted (e.g., after OS restore/lock reset).
            // Wipe the unreadable encrypted file and recreate a fresh Keystore-backed store.
            runCatching {
                appContext.deleteSharedPreferences(fileName)
                val prefsFile = File(appContext.applicationInfo.dataDir, "shared_prefs/$fileName.xml")
                if (prefsFile.exists()) prefsFile.delete()
            }
            try {
                buildEncryptedPrefs(appContext, fileName).also {
                    isHardwareBackedEncryptionActive = true
                }
            } catch (secondError: Exception) {
                isHardwareBackedEncryptionActive = false
                if (isRobolectricEnvironment()) {
                    appContext.getSharedPreferences("${fileName}_robolectric_test", Context.MODE_PRIVATE)
                } else {
                    throw SecureStorageUnavailableException(
                        "Android Keystore encrypted storage is unavailable on this device.",
                        secondError,
                    )
                }
            }
        }
    }

    internal fun isRobolectricEnvironment(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    private fun buildEncryptedPrefs(
        context: Context,
        fileName: String,
    ): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            fileName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
}
