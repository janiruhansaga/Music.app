package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.preferences.AppPreferencesRepository
import com.example.ui.JHMusicRootScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.authStateFlow
import com.example.ui.theme.JHMusicTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var preferencesRepository: AppPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            JHMusicTheme(darkTheme = true) {
                JHMusicAppGate(preferencesRepository = preferencesRepository)
            }
        }
    }
}

@Composable
private fun JHMusicAppGate(
    preferencesRepository: AppPreferencesRepository,
    auth: FirebaseAuth = Firebase.auth,
) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val prefs by preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    val user = currentUser
    when {
        user != null -> {
            // Authenticated session: Key composition by uid so switching Google accounts
            // or signing out tears down and recreates Firestore listeners cleanly.
            key(user.uid) {
                JHMusicRootScreen(
                    currentUser = user,
                    onResetGuestPromptAfterSignOut = {
                        scope.launch { preferencesRepository.setGuestModeEnabled(false) }
                    },
                )
            }
        }

        prefs == null -> {
            // Brief dark backdrop while DataStore resolves guest preference (avoids auth screen flash)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }

        prefs?.guestModeEnabled == true -> {
            // Guest Mode: Local-only Room/YouTube playback with ZERO Firestore listeners or queries.
            key("guest") {
                JHMusicRootScreen(
                    currentUser = null,
                    onResetGuestPromptAfterSignOut = {},
                )
            }
        }

        else -> {
            // First launch / signed-out state: Offer optional Google Sign-In or Continue as Guest.
            AuthScreen(
                onAuthSuccess = {
                    scope.launch { preferencesRepository.setGuestModeEnabled(false) }
                },
                onContinueAsGuest = {
                    scope.launch { preferencesRepository.setGuestModeEnabled(true) }
                },
            )
        }
    }
}
