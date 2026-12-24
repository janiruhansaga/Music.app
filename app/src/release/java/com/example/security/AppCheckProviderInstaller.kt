package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val VARIANT_TAG = "AppCheckReleaseInstaller"

internal fun resetVariantAppCheckStateForTests() {
    // No mutable debug token state exists in release builds.
}

/**
 * Release-variant App Check installer.
 * Compiled ONLY into release builds (`src/release`); contains ZERO references to
 * DebugAppCheckProviderFactory or launch-intent debug tokens.
 */
internal fun installVariantAppCheckProvider(
    appContext: Context,
    firebaseApp: FirebaseApp,
    appCheck: FirebaseAppCheck,
    @Suppress("UNUSED_PARAMETER") intent: Intent?,
    currentState: AppCheckState,
): AppCheckState {
    if (currentState.mode == AppCheckProviderMode.RECAPTCHA_ENTERPRISE ||
        currentState.mode == AppCheckProviderMode.PLAY_INTEGRITY
    ) {
        return currentState
    }

    val appId = firebaseApp.options.applicationId
    val siteKey = readRecaptchaSiteKey(appContext)
    val targetMode = resolveReleaseProviderMode(
        configuredProvider = BuildConfig.APPCHECK_RELEASE_PROVIDER,
        hasRecaptchaSiteKey = !siteKey.isNullOrBlank(),
    )

    return when (targetMode) {
        AppCheckProviderMode.PLAY_INTEGRITY -> {
            appCheck.installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance(),
            )
            appCheck.setTokenAutoRefreshEnabled(true)
            AppCheckState(
                mode = AppCheckProviderMode.PLAY_INTEGRITY,
                isDebugBuild = false,
                firebaseAppId = appId,
                lastInitError = null,
            )
        }

        AppCheckProviderMode.RECAPTCHA_ENTERPRISE -> {
            val validSiteKey = siteKey.orEmpty()
            appCheck.installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(validSiteKey),
            )
            appCheck.setTokenAutoRefreshEnabled(true)
            AppCheckState(
                mode = AppCheckProviderMode.RECAPTCHA_ENTERPRISE,
                isDebugBuild = false,
                firebaseAppId = appId,
                lastInitError = null,
            )
        }

        else -> {
            val msg = "No valid release App Check provider could be resolved."
            Log.e(VARIANT_TAG, msg)
            AppCheckState(
                mode = AppCheckProviderMode.UNINITIALIZED,
                isDebugBuild = false,
                firebaseAppId = appId,
                lastInitError = msg,
            )
        }
    }
}
