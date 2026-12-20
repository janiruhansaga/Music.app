package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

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

@Volatile
private var lastAppliedDebugToken: String? = null

private val initLock = Any()

fun getAppCheckState(): AppCheckState = currentAppCheckState

/**
 * Configures Firebase App Check before any Compose UI, ViewModel, or Firebase AI Logic call.
 *
 * - Debug builds (`BuildConfig.DEBUG == true`): ALWAYS install [DebugAppCheckProviderFactory].
 *   When `FIREBASE_APPCHECK_DEBUG_TOKEN` is delivered via launch Intent extra (e.g., AI Studio
 *   emulator / CI / ADB), it is persisted synchronously using `.commit()` before installing the
 *   debug provider. When no Intent extra is passed (local device/emulator debug APK), any
 *   SDK-generated persistent debug secret is preserved so registering that UUID in Firebase
 *   Console -> App Check -> Manage debug tokens stays valid across launches.
 * - Release builds (`BuildConfig.DEBUG == false`): Uses [RecaptchaAppCheckProviderFactory]
 *   (Fraud Defense / reCAPTCHA Enterprise) by default to match the project's registered
 *   Firebase Console provider, or [PlayIntegrityAppCheckProviderFactory] when built with
 *   `APPCHECK_RELEASE_PROVIDER=play_integrity` (or if `recaptcha_site_key` is unavailable).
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

            val persistenceKey = firebaseApp.persistenceKey
            val appId = firebaseApp.options.applicationId
            val appCheck = FirebaseAppCheck.getInstance(firebaseApp)

            if (BuildConfig.DEBUG) {
                val debugToken = intent?.getStringExtra(APP_CHECK_DEBUG_TOKEN_EXTRA)?.trim()
                if (!debugToken.isNullOrEmpty()) {
                    persistDebugSecretSynchronously(
                        context = appContext,
                        persistenceKey = persistenceKey,
                        debugToken = debugToken,
                    )
                    Log.d(TAG, "App Check debug secret persisted synchronously from launch Intent.")
                } else {
                    Log.w(
                        TAG,
                        "No FIREBASE_APPCHECK_DEBUG_TOKEN extra found; DebugAppCheckProviderFactory " +
                            "will use/generate a local debug secret. Check Logcat for " +
                            "'DebugAppCheckProvider' / 'LocalDebugAppCheckProvider' and register that " +
                            "UUID in Firebase Console -> App Check -> Manage debug tokens.",
                    )
                }

                val shouldInstall = currentAppCheckState.mode != AppCheckProviderMode.DEBUG ||
                    (!debugToken.isNullOrEmpty() && lastAppliedDebugToken != debugToken)
                if (shouldInstall) {
                    appCheck.installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    if (!debugToken.isNullOrEmpty()) {
                        lastAppliedDebugToken = debugToken
                    }
                    currentAppCheckState = AppCheckState(
                        mode = AppCheckProviderMode.DEBUG,
                        isDebugBuild = true,
                        firebaseAppId = appId,
                        lastInitError = null,
                    )
                    Log.d(TAG, "DebugAppCheckProviderFactory installed for appId=$appId.")
                }
            } else {
                if (currentAppCheckState.mode == AppCheckProviderMode.RECAPTCHA_ENTERPRISE ||
                    currentAppCheckState.mode == AppCheckProviderMode.PLAY_INTEGRITY
                ) {
                    return
                }

                val siteKey = readRecaptchaSiteKey(appContext)
                val targetMode = resolveReleaseProviderMode(
                    configuredProvider = BuildConfig.APPCHECK_RELEASE_PROVIDER,
                    hasRecaptchaSiteKey = !siteKey.isNullOrBlank(),
                )

                when (targetMode) {
                    AppCheckProviderMode.PLAY_INTEGRITY -> {
                        appCheck.installAppCheckProviderFactory(
                            PlayIntegrityAppCheckProviderFactory.getInstance(),
                        )
                        appCheck.setTokenAutoRefreshEnabled(true)
                        currentAppCheckState = AppCheckState(
                            mode = AppCheckProviderMode.PLAY_INTEGRITY,
                            isDebugBuild = false,
                            firebaseAppId = appId,
                            lastInitError = null,
                        )
                        Log.d(TAG, "PlayIntegrityAppCheckProviderFactory installed for appId=$appId.")
                    }

                    AppCheckProviderMode.RECAPTCHA_ENTERPRISE -> {
                        val validSiteKey = siteKey.orEmpty()
                        appCheck.installAppCheckProviderFactory(
                            RecaptchaAppCheckProviderFactory.getInstance(validSiteKey),
                        )
                        appCheck.setTokenAutoRefreshEnabled(true)
                        currentAppCheckState = AppCheckState(
                            mode = AppCheckProviderMode.RECAPTCHA_ENTERPRISE,
                            isDebugBuild = false,
                            firebaseAppId = appId,
                            lastInitError = null,
                        )
                        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for appId=$appId.")
                    }

                    else -> {
                        val msg = "No valid release App Check provider could be resolved."
                        Log.e(TAG, msg)
                        currentAppCheckState = AppCheckState(
                            mode = AppCheckProviderMode.UNINITIALIZED,
                            isDebugBuild = false,
                            firebaseAppId = appId,
                            lastInitError = msg,
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firebase App Check", e)
            currentAppCheckState = currentAppCheckState.copy(
                lastInitError = e.localizedMessage ?: e.javaClass.simpleName,
            )
        }
    }
}

/**
 * Safety net invoked by shared Firebase AI services if an AI call is somehow triggered
 * before Activity initialization completes (for example, from a background worker).
 * Does not overwrite an already-configured provider.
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

internal fun resetAppCheckStateForTests() {
    synchronized(initLock) {
        currentAppCheckState = AppCheckState()
        lastAppliedDebugToken = null
    }
}

private fun ensureFirebaseAppInitialized(context: Context): FirebaseApp? {
    val existing = FirebaseApp.getApps(context)
    if (existing.isNotEmpty()) {
        return FirebaseApp.getInstance()
    }
    return FirebaseApp.initializeApp(context)
}

private fun readRecaptchaSiteKey(context: Context): String? {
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
