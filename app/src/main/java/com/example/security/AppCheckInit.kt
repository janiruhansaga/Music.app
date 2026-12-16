package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

// App Check contract keys. These strings are defined by the Firebase SDK and
// the runtime harness, so do not rename them.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

// Local marker so we only keep using DebugAppCheckProviderFactory across restarts when
// a real harness debug token was explicitly injected via Intent extra — NOT when an
// end-user installs a debug-signed APK on a physical phone (where an unregistered random
// debug UUID causes "App Check token is invalid" errors).
private const val META_STORE_PREFIX = "jh_music_appcheck_meta."
private const val KEY_HAS_INJECTED_DEBUG_TOKEN = "has_injected_debug_token"

private const val MODE_DEBUG = "debug"
private const val MODE_RECAPTCHA = "recaptcha"

@Volatile
private var installedMode: String? = null

@Volatile
private var lastAppliedDebugToken: String? = null

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        // 1. Ensure FirebaseApp is initialized
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val firebaseApp = FirebaseApp.getInstance()
        val persistenceKey = firebaseApp.persistenceKey
        val appCheck = FirebaseAppCheck.getInstance()

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val debugPrefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE,
            )
            val metaPrefs = context.getSharedPreferences(
                "$META_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE,
            )

            if (!debugToken.isNullOrEmpty()) {
                // Emulator / test harness explicitly provided a registered debug token.
                // CRITICAL: Use commit() synchronously before DebugAppCheckProviderFactory reads it.
                debugPrefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_INJECTED_DEBUG_TOKEN, true)
                    .commit()

                if (installedMode != MODE_DEBUG || lastAppliedDebugToken != debugToken) {
                    appCheck.installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    installedMode = MODE_DEBUG
                    lastAppliedDebugToken = debugToken
                    Log.d(TAG, "App Check debug secret configured and DebugAppCheckProviderFactory installed.")
                }
                return
            }

            // Check whether this install previously received a real harness debug token
            val hasInjectedToken = metaPrefs.getBoolean(KEY_HAS_INJECTED_DEBUG_TOKEN, false)
            val storedSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)
            if (hasInjectedToken && !storedSecret.isNullOrBlank()) {
                if (installedMode != MODE_DEBUG) {
                    appCheck.installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    installedMode = MODE_DEBUG
                    Log.d(TAG, "DebugAppCheckProviderFactory installed using persisted harness debug token.")
                }
                return
            }

            // No harness debug token was ever injected (e.g., physical device running GitHub
            // Actions APK built with assembleDebug). Clear any stale unregistered random UUID
            // from earlier app versions and attest via real reCAPTCHA Enterprise instead!
            if (debugPrefs.contains(DEBUG_SECRET_KEY)) {
                debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
            }

            if (installRecaptchaProvider(context, appCheck)) {
                Log.d(TAG, "No harness debug token found; using RecaptchaAppCheckProviderFactory for real-device attestation.")
            } else if (installedMode != MODE_DEBUG) {
                appCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance(),
                )
                appCheck.setTokenAutoRefreshEnabled(true)
                installedMode = MODE_DEBUG
                Log.w(TAG, "recaptcha_site_key unavailable; fell back to DebugAppCheckProviderFactory.")
            }
        } else {
            // Release build: always attest with reCAPTCHA Enterprise
            installRecaptchaProvider(context, appCheck)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun installRecaptchaProvider(
    context: Context,
    appCheck: FirebaseAppCheck,
): Boolean {
    if (installedMode == MODE_RECAPTCHA) {
        return true
    }

    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName,
    )
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return false
    }

    val siteKey = context.getString(resId).trim()
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return false
    }

    appCheck.installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey),
    )
    appCheck.setTokenAutoRefreshEnabled(true)
    installedMode = MODE_RECAPTCHA

    // Warm up the App Check token asynchronously so first AI lyrics request is fast & valid
    appCheck.getAppCheckToken(false)
        .addOnFailureListener { err ->
            Log.w(TAG, "Initial App Check token warm-up failed (will retry on demand)", err)
        }

    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    return true
}

