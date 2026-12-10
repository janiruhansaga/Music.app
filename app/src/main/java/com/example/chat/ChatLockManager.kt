package com.example.chat

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.fragment.app.FragmentActivity
import com.example.security.SecureStorageFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

// Legacy plaintext DataStore kept solely for one-time automatic migration into Keystore EncryptedSharedPreferences
private val Context.legacyChatLockDataStore: DataStore<Preferences> by preferencesDataStore(name = "jh_chat_lock_prefs")

data class ChatLockConfig(
    val hasPasscode: Boolean = false,
    val biometricEnabled: Boolean = false,
    val hideNotificationPreview: Boolean = false,
)

/**
 * Manages the Secure Chat vault passcode (salted PBKDF2WithHmacSHA256 hash stored inside
 * Android Keystore-backed EncryptedSharedPreferences; never stores plaintext passcodes),
 * Android BiometricPrompt (Fingerprint / Face Unlock), and lock-screen notification privacy.
 */
class ChatLockManager(private val appContext: Context) {

    private companion object {
        const val ENCRYPTED_PREFS_NAME = "jh_chat_lock_vault_enc"
        const val KEY_HASH = "chat_passcode_hash"
        const val KEY_SALT = "chat_passcode_salt"
        const val KEY_BIOMETRIC = "chat_biometric_enabled"
        const val KEY_HIDE_PREVIEW = "chat_hide_notif_preview"
        const val KEY_MIGRATED_FROM_DS = "migrated_from_legacy_ds"

        val LEGACY_KEY_HASH = stringPreferencesKey("chat_passcode_hash")
        val LEGACY_KEY_SALT = stringPreferencesKey("chat_passcode_salt")
        val LEGACY_KEY_BIOMETRIC = booleanPreferencesKey("chat_biometric_enabled")
        val LEGACY_KEY_HIDE_PREVIEW = booleanPreferencesKey("chat_hide_notif_preview")

        const val PBKDF2_ITERATIONS = 100_000
        const val PBKDF2_KEY_LENGTH_BITS = 256
    }

    private val encryptedPrefs: SharedPreferences by lazy {
        SecureStorageFactory.createEncryptedPrefs(appContext, ENCRYPTED_PREFS_NAME)
    }

    private val _configFlow = MutableStateFlow(readConfigSnapshot())
    val configFlow: Flow<ChatLockConfig> = _configFlow.asStateFlow()

    private fun readConfigSnapshot(): ChatLockConfig {
        val hash = encryptedPrefs.getString(KEY_HASH, null)
        val salt = encryptedPrefs.getString(KEY_SALT, null)
        return ChatLockConfig(
            hasPasscode = !hash.isNullOrBlank() && !salt.isNullOrBlank(),
            biometricEnabled = encryptedPrefs.getBoolean(KEY_BIOMETRIC, false),
            hideNotificationPreview = encryptedPrefs.getBoolean(KEY_HIDE_PREVIEW, false),
        )
    }

    private fun refreshFlow() {
        _configFlow.value = readConfigSnapshot()
    }

    private suspend fun ensureMigratedFromLegacyDataStore() {
        if (encryptedPrefs.getBoolean(KEY_MIGRATED_FROM_DS, false)) return
        withContext(Dispatchers.IO) {
            if (encryptedPrefs.getBoolean(KEY_MIGRATED_FROM_DS, false)) return@withContext
            runCatching {
                val legacy = appContext.legacyChatLockDataStore.data.first()
                val legacyHash = legacy[LEGACY_KEY_HASH]
                val legacySalt = legacy[LEGACY_KEY_SALT]
                val legacyBio = legacy[LEGACY_KEY_BIOMETRIC] ?: false
                val legacyHide = legacy[LEGACY_KEY_HIDE_PREVIEW] ?: false

                encryptedPrefs.edit().apply {
                    if (!legacyHash.isNullOrBlank() && !legacySalt.isNullOrBlank() &&
                        encryptedPrefs.getString(KEY_HASH, null).isNullOrBlank()
                    ) {
                        putString(KEY_HASH, legacyHash)
                        putString(KEY_SALT, legacySalt)
                        putBoolean(KEY_BIOMETRIC, legacyBio)
                    }
                    if (legacyHide) {
                        putBoolean(KEY_HIDE_PREVIEW, true)
                    }
                    putBoolean(KEY_MIGRATED_FROM_DS, true)
                }.apply()

                // Wipe migrated credentials out of the legacy unencrypted DataStore
                if (!legacyHash.isNullOrBlank() || !legacySalt.isNullOrBlank()) {
                    appContext.legacyChatLockDataStore.edit { it.clear() }
                }
            }
            refreshFlow()
        }
    }

    suspend fun shouldHideNotificationPreview(): Boolean {
        ensureMigratedFromLegacyDataStore()
        return runCatching {
            encryptedPrefs.getBoolean(KEY_HIDE_PREVIEW, false)
        }.getOrDefault(false)
    }

    suspend fun setHideNotificationPreview(hide: Boolean) {
        ensureMigratedFromLegacyDataStore()
        withContext(Dispatchers.IO) {
            encryptedPrefs.edit().putBoolean(KEY_HIDE_PREVIEW, hide).apply()
            refreshFlow()
        }
    }

    fun isBiometricAvailable(context: Context = appContext): Boolean {
        val manager = BiometricManager.from(context)
        val result = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    suspend fun savePasscode(passcode: String, enableBiometric: Boolean): Result<Unit> {
        ensureMigratedFromLegacyDataStore()
        val trimmed = passcode.trim()
        if (trimmed.length < 4 || trimmed.length > 32) {
            return Result.failure(IllegalArgumentException("Password / PIN must be 4 to 32 characters."))
        }
        return withContext(Dispatchers.Default) {
            runCatching {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val hash = deriveHash(trimmed, salt)
                encryptedPrefs.edit()
                    .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                    .putBoolean(KEY_BIOMETRIC, enableBiometric && isBiometricAvailable())
                    .putBoolean(KEY_MIGRATED_FROM_DS, true)
                    .apply()
                refreshFlow()
                Unit
            }
        }
    }

    suspend fun verifyPasscode(candidate: String): Boolean {
        ensureMigratedFromLegacyDataStore()
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return false
        return withContext(Dispatchers.Default) {
            val storedHashB64 = encryptedPrefs.getString(KEY_HASH, null) ?: return@withContext false
            val storedSaltB64 = encryptedPrefs.getString(KEY_SALT, null) ?: return@withContext false
            val salt = runCatching { Base64.decode(storedSaltB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext false
            val expectedHash = runCatching { Base64.decode(storedHashB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext false
            val candidateHash = deriveHash(trimmed, salt)
            MessageDigest.isEqual(candidateHash, expectedHash)
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        ensureMigratedFromLegacyDataStore()
        val allowed = enabled && isBiometricAvailable()
        withContext(Dispatchers.IO) {
            encryptedPrefs.edit().putBoolean(KEY_BIOMETRIC, allowed).apply()
            refreshFlow()
        }
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        title: String = "Unlock Secure Chat",
        subtitle: String = "Verify with Fingerprint or Face to enter JH Music Chat",
        onAuthenticated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        onError(errString.toString())
                    }
                }

                override fun onAuthenticationFailed() {
                    onError("Biometric not recognized. Try again or use your password.")
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use Password")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK,
            )
            .build()

        prompt.authenticate(promptInfo)
    }

    private fun deriveHash(passcode: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passcode.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_LENGTH_BITS)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            skf.generateSecret(spec).encoded
        } catch (_: Exception) {
            val digest = MessageDigest.getInstance("SHA-256")
            var current = salt + passcode.toByteArray(Charsets.UTF_8)
            repeat(10_000) {
                current = digest.digest(current)
            }
            current
        } finally {
            spec.clearPassword()
        }
    }
}
