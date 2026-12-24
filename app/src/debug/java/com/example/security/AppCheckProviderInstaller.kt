package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

private const val VARIANT_TAG = "AppCheckDebugInstaller"

@Volatile
private var lastAppliedDebugToken: String? = null

internal fun resetVariantAppCheckStateForTests() {
    lastAppliedDebugToken = null
}

/**
 * Debug-variant App Check installer.
 * Compiled ONLY into debug builds (`src/debug`), ensuring [DebugAppCheckProviderFactory]
 * is never packaged into production release APKs.
 */
internal fun installVariantAppCheckProvider(
    appContext: Context,
    firebaseApp: FirebaseApp,
    appCheck: FirebaseAppCheck,
    intent: Intent?,
    currentState: AppCheckState,
): AppCheckState {
    val persistenceKey = firebaseApp.persistenceKey
    val appId = firebaseApp.options.applicationId
    val debugToken = intent?.getStringExtra(APP_CHECK_DEBUG_TOKEN_EXTRA)?.trim()

    if (!debugToken.isNullOrEmpty()) {
        persistDebugSecretSynchronously(
            context = appContext,
            persistenceKey = persistenceKey,
            debugToken = debugToken,
        )
        Log.d(VARIANT_TAG, "App Check debug secret persisted synchronously from launch Intent.")
    } else {
        Log.w(
            VARIANT_TAG,
            "No FIREBASE_APPCHECK_DEBUG_TOKEN extra found; DebugAppCheckProviderFactory " +
                "will use/generate a local debug secret.",
        )
    }

    val shouldInstall = currentState.mode != AppCheckProviderMode.DEBUG ||
        (!debugToken.isNullOrEmpty() && lastAppliedDebugToken != debugToken)

    if (shouldInstall) {
        appCheck.installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance(),
        )
        appCheck.setTokenAutoRefreshEnabled(true)
        if (!debugToken.isNullOrEmpty()) {
            lastAppliedDebugToken = debugToken
        }
        Log.d(VARIANT_TAG, "DebugAppCheckProviderFactory installed for debug build.")
        return AppCheckState(
            mode = AppCheckProviderMode.DEBUG,
            isDebugBuild = true,
            firebaseAppId = appId,
            lastInitError = null,
        )
    }

    return currentState
}
