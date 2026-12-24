package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness. Do not rename.
internal const val APP_CHECK_DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
internal const val APP_CHECK_DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
internal const val APP_CHECK_DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
internal const val APP_CHECK_RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

enum class AppCheckProviderMode {
    UNINITIALIZED,
    DEBUG,
    RECAPTCHA_ENTERPRISE,
    PLAY_INTEGRITY,
}

data class AppCheckState(
    val mode: AppCheckProviderMode = AppCheckProviderMode.UNINITIALIZED,
    val isDebugBuild: Boolean = BuildConfig.DEBUG,
    val firebaseAppId: String? = null,
    val lastInitError: String? = null,
)

@Volatile
private var currentAppCheckState: AppCheckState = AppCheckState()

private val initLock = Any()

fun getAppCheckState(): AppCheckState = currentAppCheckState

/**
 * Configures Firebase App Check before any Compose UI, ViewModel, or Firebase AI Logic call.
 *
 * Variant-specific provider installation is separated by build type:
 * - `src/debug/AppCheckProviderInstaller.kt` installs `DebugAppCheckProviderFactory` (never shipped in release).
 * - `src/release/AppCheckProviderInstaller.kt` installs `RecaptchaAppCheckProviderFactory` or
 *   `PlayIntegrityAppCheckProviderFactory` with zero debug provider references.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    synchronized(initLock) {
        try {
            val appContext = context.applicationContext ?: context
            val firebaseApp = ensureFirebaseAppInitialized(appContext)
            if (firebaseApp == null) {
                val msg = "FirebaseApp failed to initialize; verify app/google-services.json."
                Log.e(TAG, msg)
                currentAppCheckState = currentAppCheckState.copy(lastInitError = msg)
                return
            }

            val appCheck = FirebaseAppCheck.getInstance(firebaseApp)
            currentAppCheckState = installVariantAppCheckProvider(
                appContext = appContext,
                firebaseApp = firebaseApp,
                appCheck = appCheck,
                intent = intent,
                currentState = currentAppCheckState,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firebase App Check", e)
            currentAppCheckState = currentAppCheckState.copy(
                lastInitError = e.localizedMessage ?: e.javaClass.simpleName,
            )
        }
    }
}

/**
 * Safety net invoked by shared Firebase AI services or background entrypoints if an AI or
 * Firebase call is triggered before Activity initialization completes.
 * Never overwrites an already-configured provider.
 */
fun ensureAppCheckConfigured(context: Context) {
    if (currentAppCheckState.mode == AppCheckProviderMode.UNINITIALIZED) {
        configureAppCheck(context.applicationContext ?: context, intent = null)
    }
}

internal fun persistDebugSecretSynchronously(
    context: Context,
    persistenceKey: String,
    debugToken: String,
): Boolean {
    val prefs = context.getSharedPreferences(
        "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE,
    )
    // CRITICAL: MUST use commit() instead of apply() so the secret is written synchronously
    // before DebugAppCheckProviderFactory reads it from SharedPreferences.
    return prefs.edit()
        .putString(APP_CHECK_DEBUG_SECRET_KEY, debugToken)
        .commit()
}

internal fun resolveReleaseProviderMode(
    configuredProvider: String,
    hasRecaptchaSiteKey: Boolean,
): AppCheckProviderMode {
    val normalized = configuredProvider.trim().lowercase()
    return when {
        normalized == "play_integrity" || normalized == "playintegrity" -> {
            AppCheckProviderMode.PLAY_INTEGRITY
        }
        hasRecaptchaSiteKey -> {
            AppCheckProviderMode.RECAPTCHA_ENTERPRISE
        }
        else -> {
            Log.w(
                TAG,
                "recaptcha_site_key resource missing or blank in release build; " +
                    "falling back to PlayIntegrityAppCheckProviderFactory.",
            )
            AppCheckProviderMode.PLAY_INTEGRITY
        }
    }
}

internal fun readRecaptchaSiteKey(context: Context): String? {
    val resId = context.resources.getIdentifier(
        APP_CHECK_RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName,
    )
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return null
    }
    val siteKey = context.getString(resId).trim()
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return null
    }
    return siteKey
}

internal fun resetAppCheckStateForTests() {
    synchronized(initLock) {
        currentAppCheckState = AppCheckState()
        resetVariantAppCheckStateForTests()
    }
}

private fun ensureFirebaseAppInitialized(context: Context): FirebaseApp? {
    val existing = FirebaseApp.getApps(context)
    if (existing.isNotEmpty()) {
        return FirebaseApp.getInstance()
    }
    return FirebaseApp.initializeApp(context)
}
