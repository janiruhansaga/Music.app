package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.HidaraRootScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.authStateFlow
import com.example.ui.theme.HidaraTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            HidaraTheme(darkTheme = true) {
                HidaraAppGate()
            }
        }
    }
}

@Composable
private fun HidaraAppGate(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser
    if (user == null) {
        // Unauthenticated session: Render Google Sign-In UI only.
        // Feature screens and Firestore ViewModels are NOT composed until signed in.
        AuthScreen(onAuthSuccess = { /* authStateFlow automatically advances to authenticated UI */ })
    } else {
        // Key composition by uid so signing out or switching Google accounts tears down
        // and recreates user-scoped ViewModels and Firestore listeners cleanly.
        key(user.uid) {
            HidaraRootScreen(currentUser = user)
        }
    }
}
