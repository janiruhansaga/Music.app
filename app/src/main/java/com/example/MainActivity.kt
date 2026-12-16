package com.example

import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chat.ChatNotificationMonitor
import com.example.commute.CommuteAlarmManager
import com.example.data.preferences.AppColorPalette
import com.example.data.preferences.AppPreferencesRepository
import com.example.security.SecureScreenEffect
import com.example.security.SecurityIntegrityManager
import com.example.security.SecurityTamperBlockingScreen
import com.example.security.configureAppCheck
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

    @Inject
    lateinit var commuteAlarmManager: CommuteAlarmManager

    @Inject
    lateinit var chatNotificationMonitor: ChatNotificationMonitor

    @Inject
    lateinit var securityIntegrityManager: SecurityIntegrityManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        chatNotificationMonitor.ensureStarted()
        handleIncomingIntents(intent)

        setContent {
            val topPrefs by preferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = null)
            val activePalette = topPrefs?.colorPalette ?: AppColorPalette.CRIMSON_NIGHT
            var securityReport by remember { mutableStateOf<com.example.security.SecurityIntegrityReport?>(null) }

            LaunchedEffect(Unit) {
                securityReport = securityIntegrityManager.ensureAuditCompleted()
            }

            JHMusicTheme(
                colorPalette = activePalette,
                darkTheme = true,
            ) {
                val report = securityReport
                if (report?.shouldBlockInRelease == true) {
                    SecurityTamperBlockingScreen(
                        report = report,
                        onExitApp = { finishAffinity() },
                    )
                } else {
                    JHMusicAppGate(
                        preferencesRepository = preferencesRepository,
                        chatNotificationMonitor = chatNotificationMonitor,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        chatNotificationMonitor.setAppForeground(true)
        chatNotificationMonitor.ensureStarted()
    }

    override fun onStop() {
        chatNotificationMonitor.setAppForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")) {
            configureAppCheck(this, intent)
        }
        handleIncomingIntents(intent)
    }

    private fun handleIncomingIntents(intent: Intent?) {
        if (intent == null) return
        val openRoomId = intent.getStringExtra(ChatNotificationMonitor.EXTRA_OPEN_CHAT_ROOM_ID)
        if (!openRoomId.isNullOrBlank()) {
            chatNotificationMonitor.requestOpenRoomFromNotification(openRoomId)
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.isNotBlank()) {
                commuteAlarmManager.handleIncomingGoogleMapsShare(sharedText)
            }
        }
    }
}

@Composable
private fun JHMusicAppGate(
    preferencesRepository: AppPreferencesRepository,
    chatNotificationMonitor: ChatNotificationMonitor,
    auth: FirebaseAuth = Firebase.auth,
) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val prefs by preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    // Optional app-wide FLAG_SECURE protection (Private Chat, PIN Lock & View-Once Photos are ALWAYS protected)
    SecureScreenEffect(enabled = prefs?.appWideScreenProtection == true)

    val user = currentUser
    when {
        user != null -> {
            // Authenticated session: Key composition by uid so switching Google accounts
            // or signing out tears down and recreates Firestore listeners cleanly.
            key(user.uid) {
                JHMusicRootScreen(
                    currentUser = user,
                    chatNotificationMonitor = chatNotificationMonitor,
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
                    chatNotificationMonitor = chatNotificationMonitor,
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
