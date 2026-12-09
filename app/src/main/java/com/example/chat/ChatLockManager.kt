package com.example.chat

import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.chatLockDataStore: DataStore<Preferences> by preferencesDataStore(name = "jh_chat_lock_prefs")

data class ChatLockConfig(
    val hasPasscode: Boolean = false,
    val biometricEnabled: Boolean = false,
    val hideNotificationPreview: Boolean = false,
)

/**
 * Manages the Secure Chat vault passcode (salted PBKDF2WithHmacSHA256 hash in DataStore;
 * never stores plaintext passcodes), Android BiometricPrompt (Fingerprint / Face Unlock),
 * and lock-screen notification privacy preferences.
 */
class ChatLockManager(private val appContext: Context) {

    private companion object {
        val KEY_PASSCODE_HASH = stringPreferencesKey("chat_passcode_hash")
        val KEY_PASSCODE_SALT = stringPreferencesKey("chat_passcode_salt")
        val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("chat_biometric_enabled")
        val KEY_HIDE_NOTIF_PREVIEW = booleanPreferencesKey("chat_hide_notif_preview")
        const val PBKDF2_ITERATIONS = 100_000
        const val PBKDF2_KEY_LENGTH_BITS = 256
    }

    val configFlow: Flow<ChatLockConfig> = appContext.chatLockDataStore.data.map { prefs ->
        ChatLockConfig(
            hasPasscode = !prefs[KEY_PASSCODE_HASH].isNullOrBlank() && !prefs[KEY_PASSCODE_SALT].isNullOrBlank(),
            biometricEnabled = prefs[KEY_BIOMETRIC_ENABLED] ?: false,
            hideNotificationPreview = prefs[KEY_HIDE_NOTIF_PREVIEW] ?: false,
        )
    }

    suspend fun shouldHideNotificationPreview(): Boolean {
        return runCatching {
            appContext.chatLockDataStore.data.first()[KEY_HIDE_NOTIF_PREVIEW] ?: false
        }.getOrDefault(false)
    }

    suspend fun setHideNotificationPreview(hide: Boolean) {
        appContext.chatLockDataStore.edit { prefs ->
            prefs[KEY_HIDE_NOTIF_PREVIEW] = hide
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
        val trimmed = passcode.trim()
        if (trimmed.length < 4 || trimmed.length > 32) {
            return Result.failure(IllegalArgumentException("Password / PIN must be 4 to 32 characters."))
        }
        return withContext(Dispatchers.Default) {
            runCatching {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val hash = deriveHash(trimmed, salt)
                appContext.chatLockDataStore.edit { prefs ->
                    prefs[KEY_PASSCODE_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
                    prefs[KEY_PASSCODE_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
                    prefs[KEY_BIOMETRIC_ENABLED] = enableBiometric && isBiometricAvailable()
                }
                Unit
            }
        }
    }

    suspend fun verifyPasscode(candidate: String): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return false
        return withContext(Dispatchers.Default) {
            val prefs = appContext.chatLockDataStore.data.first()
            val storedHashB64 = prefs[KEY_PASSCODE_HASH] ?: return@withContext false
            val storedSaltB64 = prefs[KEY_PASSCODE_SALT] ?: return@withContext false
            val salt = runCatching { Base64.decode(storedSaltB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext false
            val expectedHash = runCatching { Base64.decode(storedHashB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext false
            val candidateHash = deriveHash(trimmed, salt)
            MessageDigest.isEqual(candidateHash, expectedHash)
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        val allowed = enabled && isBiometricAvailable()
        appContext.chatLockDataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = allowed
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
            // Fallback for older crypto providers: salted SHA-256 iterated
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
