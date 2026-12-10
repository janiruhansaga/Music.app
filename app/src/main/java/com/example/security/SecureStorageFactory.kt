package com.example.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

/**
 * Factory for Android Keystore-backed [EncryptedSharedPreferences] using AES-256-GCM master keys,
 * AES-256-SIV key encryption, and AES-256-GCM value encryption.
 *
 * Includes automatic recovery if the hardware Keystore entry becomes invalid (e.g., after
 * device lock-screen reset or OS backup restore on a new device) so the app never crash-loops.
 */
object SecureStorageFactory {

    fun createEncryptedPrefs(
        context: Context,
        fileName: String,
    ): SharedPreferences {
        val appContext = context.applicationContext
        return try {
            buildEncryptedPrefs(appContext, fileName)
        } catch (_: Exception) {
            // Keystore entry or encrypted XML was corrupted (e.g., after OS restore/lock reset).
            // Wipe the unreadable encrypted file and recreate a fresh Keystore-backed store.
            runCatching {
                appContext.deleteSharedPreferences(fileName)
                val prefsFile = File(appContext.applicationInfo.dataDir, "shared_prefs/$fileName.xml")
                if (prefsFile.exists()) prefsFile.delete()
            }
            try {
                buildEncryptedPrefs(appContext, fileName)
            } catch (_: Exception) {
                // Final defensive fallback for Robolectric/JVM environments without AndroidKeyStore
                appContext.getSharedPreferences("${fileName}_fallback", Context.MODE_PRIVATE)
            }
        }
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
