package com.example.chat

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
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
import com.example.security.Pbkdf2Sha256
import com.example.security.SecureStorageFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

// Legacy plaintext DataStore kept solely for one-time automatic migration into Keystore EncryptedSharedPreferences
private val Context.legacyChatLockDataStore: DataStore<Preferences> by preferencesDataStore(name = "jh_chat_lock_prefs")

data class ChatLockConfig(
    val hasPasscode: Boolean = false,
    val biometricEnabled: Boolean = false,
    val hideNotificationPreview: Boolean = true,
    val lockoutRemainingSeconds: Int = 0,
    val failedAttempts: Int = 0,
)

sealed interface PasscodeVerifyResult {
    data object Success : PasscodeVerifyResult
    data class Invalid(val failedAttempts: Int, val attemptsUntilLockout: Int) : PasscodeVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PasscodeVerifyResult
}

/**
 * Manages the per-UID Secure Chat vault passcode (salted RFC 2898 PBKDF2-HMAC-SHA256 hash stored
 * inside Android Keystore-backed EncryptedSharedPreferences), persistent brute-force lockout,
 * Keystore CryptoObject-bound BIOMETRIC_STRONG unlock, and privacy-by-default notification hiding.
 */
class ChatLockManager(
    private val appContext: Context,
    private val ownerUid: String = "",
) {

    private companion object {
        const val LEGACY_GLOBAL_ENCRYPTED_PREFS = "jh_chat_lock_vault_enc"
        const val KEY_HASH = "chat_passcode_hash"
        const val KEY_SALT = "chat_passcode_salt"
        const val KEY_ITERATIONS = "chat_passcode_iterations"
        const val KEY_BIOMETRIC = "chat_biometric_enabled"
        const val KEY_HIDE_PREVIEW = "chat_hide_notif_preview"
        const val KEY_MIGRATED_FROM_DS = "migrated_from_legacy_ds"
        const val KEY_FAILED_ATTEMPTS = "chat_lock_failed_attempts"
        const val KEY_LOCKOUT_UNTIL_MS = "chat_lock_lockout_until_ms"

        val LEGACY_KEY_HASH = stringPreferencesKey("chat_passcode_hash")
        val LEGACY_KEY_SALT = stringPreferencesKey("chat_passcode_salt")
        val LEGACY_KEY_BIOMETRIC = booleanPreferencesKey("chat_biometric_enabled")
        val LEGACY_KEY_HIDE_PREVIEW = booleanPreferencesKey("chat_hide_notif_preview")

        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val BIOMETRIC_KEY_PREFIX = "jh_chat_biometric_strong_key_"
        const val LOCKOUT_THRESHOLD_1 = 5
        const val LOCKOUT_THRESHOLD_2 = 8
        const val LOCKOUT_THRESHOLD_3 = 10
        const val LOCKOUT_DURATION_1_MS = 30_000L
        const val LOCKOUT_DURATION_2_MS = 120_000L
        const val LOCKOUT_DURATION_3_MS = 300_000L
    }

    private val prefsFileName: String = if (ownerUid.isBlank()) {
        LEGACY_GLOBAL_ENCRYPTED_PREFS
    } else {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(ownerUid.trim().toByteArray(Charsets.UTF_8))
            .take(10)
            .joinToString("") { "%02x".format(it) }
        "jh_chat_lock_vault_enc_$digest"
    }

    private val biometricKeyAlias: String = if (ownerUid.isBlank()) {
        "${BIOMETRIC_KEY_PREFIX}default"
    } else {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(ownerUid.trim().toByteArray(Charsets.UTF_8))
            .take(10)
            .joinToString("") { "%02x".format(it) }
        "$BIOMETRIC_KEY_PREFIX$digest"
    }

    private val encryptedPrefs: SharedPreferences by lazy {
        SecureStorageFactory.createEncryptedPrefs(appContext, prefsFileName)
    }

    private val _configFlow = MutableStateFlow(readConfigSnapshot())
    val configFlow: Flow<ChatLockConfig> = _configFlow.asStateFlow()

    private fun readConfigSnapshot(nowMs: Long = System.currentTimeMillis()): ChatLockConfig {
        val hash = encryptedPrefs.getString(KEY_HASH, null)
        val salt = encryptedPrefs.getString(KEY_SALT, null)
        val lockoutUntil = encryptedPrefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        val remainingSec = ((lockoutUntil - nowMs).coerceAtLeast(0L) + 999L) / 1000L
        return ChatLockConfig(
            hasPasscode = !hash.isNullOrBlank() && !salt.isNullOrBlank(),
            biometricEnabled = encryptedPrefs.getBoolean(KEY_BIOMETRIC, false),
            hideNotificationPreview = encryptedPrefs.getBoolean(KEY_HIDE_PREVIEW, true),
            lockoutRemainingSeconds = remainingSec.toInt(),
            failedAttempts = encryptedPrefs.getInt(KEY_FAILED_ATTEMPTS, 0),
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
                val legacyHide = legacy[LEGACY_KEY_HIDE_PREVIEW]

                encryptedPrefs.edit().apply {
                    if (!legacyHash.isNullOrBlank() && !legacySalt.isNullOrBlank() &&
                        encryptedPrefs.getString(KEY_HASH, null).isNullOrBlank()
                    ) {
                        putString(KEY_HASH, legacyHash)
                        putString(KEY_SALT, legacySalt)
                        putInt(KEY_ITERATIONS, Pbkdf2Sha256.LEGACY_V1_ITERATIONS)
                        putBoolean(KEY_BIOMETRIC, legacyBio)
                    }
                    if (legacyHide != null) {
                        putBoolean(KEY_HIDE_PREVIEW, legacyHide)
                    }
                    putBoolean(KEY_MIGRATED_FROM_DS, true)
                }.apply()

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
            encryptedPrefs.getBoolean(KEY_HIDE_PREVIEW, true)
        }.getOrDefault(true)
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
        val result = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Initial passcode creation (ONLY permitted when no passcode exists yet).
     * To change an existing passcode, call [changePasscode] which enforces current-PIN verification.
     */
    suspend fun savePasscode(passcode: String, enableBiometric: Boolean): Result<Unit> {
        ensureMigratedFromLegacyDataStore()
        val existingHash = encryptedPrefs.getString(KEY_HASH, null)
        if (!existingHash.isNullOrBlank()) {
            return Result.failure(
                SecurityException("Existing passcode must be verified before changing it."),
            )
        }
        return writeNewPasscodeInternal(passcode, enableBiometric)
    }

    /**
     * Changes an existing passcode only after verifying [currentPasscode] (subject to brute-force lockout).
     */
    suspend fun changePasscode(
        currentPasscode: String,
        newPasscode: String,
        enableBiometric: Boolean,
    ): Result<Unit> {
        ensureMigratedFromLegacyDataStore()
        val hasExisting = !encryptedPrefs.getString(KEY_HASH, null).isNullOrBlank()
        if (hasExisting) {
            when (val check = verifyPasscodeDetailed(currentPasscode)) {
                is PasscodeVerifyResult.Success -> Unit
                is PasscodeVerifyResult.LockedOut -> {
                    return Result.failure(
                        SecurityException("Too many failed attempts. Try again in ${check.remainingSeconds}s."),
                    )
                }
                is PasscodeVerifyResult.Invalid -> {
                    return Result.failure(
                        IllegalArgumentException("Current password / PIN is incorrect."),
                    )
                }
            }
        }
        return writeNewPasscodeInternal(newPasscode, enableBiometric)
    }

    private suspend fun writeNewPasscodeInternal(passcode: String, enableBiometric: Boolean): Result<Unit> {
        val trimmed = passcode.trim()
        if (trimmed.length < 4 || trimmed.length > 32) {
            return Result.failure(IllegalArgumentException("Password / PIN must be 4 to 32 characters."))
        }
        return withContext(Dispatchers.Default) {
            runCatching {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val hash = deriveHash(trimmed, salt, Pbkdf2Sha256.DEFAULT_ITERATIONS)
                encryptedPrefs.edit()
                    .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                    .putInt(KEY_ITERATIONS, Pbkdf2Sha256.DEFAULT_ITERATIONS)
                    .putBoolean(KEY_BIOMETRIC, enableBiometric && isBiometricAvailable())
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                    .putBoolean(KEY_MIGRATED_FROM_DS, true)
                    .apply()
                refreshFlow()
                Unit
            }
        }
    }

    suspend fun verifyPasscode(candidate: String): Boolean {
        return verifyPasscodeDetailed(candidate) is PasscodeVerifyResult.Success
    }

    suspend fun verifyPasscodeDetailed(
        candidate: String,
        nowMs: Long = System.currentTimeMillis(),
    ): PasscodeVerifyResult {
        ensureMigratedFromLegacyDataStore()

        val lockoutUntil = encryptedPrefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil > nowMs) {
            val remainingSec = (((lockoutUntil - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
            refreshFlow()
            return PasscodeVerifyResult.LockedOut(remainingSec)
        }

        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) {
            return recordFailedAttempt(nowMs)
        }

        return withContext(Dispatchers.Default) {
            val storedHashB64 = encryptedPrefs.getString(KEY_HASH, null)
                ?: return@withContext PasscodeVerifyResult.Invalid(0, LOCKOUT_THRESHOLD_1)
            val storedSaltB64 = encryptedPrefs.getString(KEY_SALT, null)
                ?: return@withContext PasscodeVerifyResult.Invalid(0, LOCKOUT_THRESHOLD_1)
            val storedIterations = encryptedPrefs.getInt(KEY_ITERATIONS, Pbkdf2Sha256.LEGACY_V1_ITERATIONS)
            val salt = runCatching { Base64.decode(storedSaltB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext PasscodeVerifyResult.Invalid(0, LOCKOUT_THRESHOLD_1)
            val expectedHash = runCatching { Base64.decode(storedHashB64, Base64.NO_WRAP) }.getOrNull()
                ?: return@withContext PasscodeVerifyResult.Invalid(0, LOCKOUT_THRESHOLD_1)

            val candidateHash = deriveHash(trimmed, salt, storedIterations)
            if (MessageDigest.isEqual(candidateHash, expectedHash)) {
                encryptedPrefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                    .apply()
                refreshFlow()
                PasscodeVerifyResult.Success
            } else {
                recordFailedAttempt(nowMs)
            }
        }
    }

    private fun recordFailedAttempt(nowMs: Long): PasscodeVerifyResult {
        val nextAttempts = encryptedPrefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val lockoutMs = when {
            nextAttempts >= LOCKOUT_THRESHOLD_3 -> LOCKOUT_DURATION_3_MS
            nextAttempts >= LOCKOUT_THRESHOLD_2 -> LOCKOUT_DURATION_2_MS
            nextAttempts >= LOCKOUT_THRESHOLD_1 -> LOCKOUT_DURATION_1_MS
            else -> 0L
        }
        val nextLockoutUntil = if (lockoutMs > 0L) nowMs + lockoutMs else 0L
        encryptedPrefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
            .putLong(KEY_LOCKOUT_UNTIL_MS, nextLockoutUntil)
            .apply()
        refreshFlow()

        return if (lockoutMs > 0L) {
            PasscodeVerifyResult.LockedOut((lockoutMs / 1000L).toInt())
        } else {
            PasscodeVerifyResult.Invalid(
                failedAttempts = nextAttempts,
                attemptsUntilLockout = (LOCKOUT_THRESHOLD_1 - nextAttempts).coerceAtLeast(0),
            )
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

    /**
     * Authenticates using [BiometricManager.Authenticators.BIOMETRIC_STRONG] bound to an Android
     * Keystore AES-256-GCM [BiometricPrompt.CryptoObject]. Verification succeeds only if the
     * unlocked hardware cipher performs an authenticated encryption operation.
     */
    fun showBiometricPrompt(
        activity: FragmentActivity,
        title: String = "Unlock Secure Chat",
        subtitle: String = "Verify with strong Fingerprint or Face biometric to enter JH Music Chat",
        onAuthenticated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!isBiometricAvailable(activity)) {
            onError("Strong biometric authentication is not available on this device. Use your password.")
            return
        }

        val cipher = prepareBiometricCipher()
        if (cipher == null) {
            onError("Biometric security key was reset (e.g. new biometric enrolled). Unlock with your password.")
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authedCipher = result.cryptoObject?.cipher
                    val verified = runCatching {
                        authedCipher != null &&
                            authedCipher.doFinal("jh_vault_unlock_proof".toByteArray(Charsets.UTF_8)).isNotEmpty()
                    }.getOrDefault(false)
                    if (verified) {
                        encryptedPrefs.edit()
                            .putInt(KEY_FAILED_ATTEMPTS, 0)
                            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                            .apply()
                        refreshFlow()
                        onAuthenticated()
                    } else {
                        onError("Biometric cryptographic verification failed. Please use your password.")
                    }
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
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }

    private fun prepareBiometricCipher(): Cipher? {
        return try {
            val key = getOrCreateBiometricKey()
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key)
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                ks.deleteEntry(biometricKeyAlias)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(biometricKeyAlias, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            biometricKeyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }

        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    private fun deriveHash(passcode: String, salt: ByteArray, iterations: Int): ByteArray {
        return Pbkdf2Sha256.deriveKey(
            password = passcode.toCharArray(),
            salt = salt,
            iterations = iterations,
            keyLengthBytes = Pbkdf2Sha256.KEY_LENGTH_32_BYTES,
        )
    }
}
