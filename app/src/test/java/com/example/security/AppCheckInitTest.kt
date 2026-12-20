package com.example.security

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppCheckInitTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAppCheckStateForTests()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:345319511153:android:8545248f0ad626f20bb7d0")
                    .setApiKey("test-api-key")
                    .setProjectId("gen-lang-client-0592005039")
                    .build(),
            )
        }
    }

    @After
    fun tearDown() {
        resetAppCheckStateForTests()
    }

    @Test
    fun `debug build persists intent debug token synchronously and installs debug provider`() {
        val testToken = "11111111-2222-3333-4444-555555555555"
        val intent = Intent().putExtra(APP_CHECK_DEBUG_TOKEN_EXTRA, testToken)

        configureAppCheck(context, intent)

        val state = getAppCheckState()
        assertEquals(AppCheckProviderMode.DEBUG, state.mode)
        assertEquals("1:345319511153:android:8545248f0ad626f20bb7d0", state.firebaseAppId)
        assertNull(state.lastInitError)

        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val prefs = context.getSharedPreferences(
            "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE,
        )
        assertEquals(testToken, prefs.getString(APP_CHECK_DEBUG_SECRET_KEY, null))
    }

    @Test
    fun `debug build without intent extra keeps debug provider and preserves existing debug secret`() {
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val localSecret = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        assertTrue(persistDebugSecretSynchronously(context, persistenceKey, localSecret))

        configureAppCheck(context, intent = null)

        val state = getAppCheckState()
        assertEquals(AppCheckProviderMode.DEBUG, state.mode)
        assertNull(state.lastInitError)

        val prefs = context.getSharedPreferences(
            "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE,
        )
        assertEquals(localSecret, prefs.getString(APP_CHECK_DEBUG_SECRET_KEY, null))
    }

    @Test
    fun `release provider resolver supports recaptcha default and play integrity switch`() {
        assertEquals(
            AppCheckProviderMode.RECAPTCHA_ENTERPRISE,
            resolveReleaseProviderMode(configuredProvider = "recaptcha", hasRecaptchaSiteKey = true),
        )
        assertEquals(
            AppCheckProviderMode.PLAY_INTEGRITY,
            resolveReleaseProviderMode(configuredProvider = "play_integrity", hasRecaptchaSiteKey = true),
        )
        assertEquals(
            AppCheckProviderMode.PLAY_INTEGRITY,
            resolveReleaseProviderMode(configuredProvider = "recaptcha", hasRecaptchaSiteKey = false),
        )
    }

    @Test
    fun `recaptcha site key resource is packaged and non blank`() {
        val siteKey = context.getString(R.string.recaptcha_site_key)
        assertNotNull(siteKey)
        assertTrue(siteKey.isNotBlank())
    }
}
