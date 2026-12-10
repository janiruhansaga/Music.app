package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.WeakHashMap

/**
 * Reference-counted coordinator for Android [WindowManager.LayoutParams.FLAG_SECURE].
 * Allows overlapping sensitive screens (Chat Room, Chat PIN Lock, View-Once Photo Viewer,
 * and optional App-Wide Screen Protection) to safely acquire and release screenshot blocking
 * without one screen accidentally clearing FLAG_SECURE while another still requires it.
 */
object ScreenProtectionController {
    private val activeLocks = WeakHashMap<Activity, Int>()

    @Synchronized
    fun acquire(activity: Activity?) {
        if (activity == null) return
        val nextCount = (activeLocks[activity] ?: 0) + 1
        activeLocks[activity] = nextCount
        if (nextCount == 1) {
            activity.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    @Synchronized
    fun release(activity: Activity?) {
        if (activity == null) return
        val current = activeLocks[activity] ?: 0
        val nextCount = (current - 1).coerceAtLeast(0)
        if (nextCount == 0) {
            activeLocks.remove(activity)
            activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activeLocks[activity] = nextCount
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Enforces OS-level screenshot & screen-recording blocking (`FLAG_SECURE`) while composed
 * and [enabled] is true. Safely reference-counted across nested screens.
 */
@Composable
fun SecureScreenEffect(enabled: Boolean = true) {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }

    DisposableEffect(activity, enabled) {
        if (enabled) {
            ScreenProtectionController.acquire(activity)
        }
        onDispose {
            if (enabled) {
                ScreenProtectionController.release(activity)
            }
        }
    }
}

/**
 * Full-screen blocking shield shown in release builds if APK tampering or runtime hooking
 * is detected at startup.
 */
@Composable
fun SecurityTamperBlockingScreen(
    report: SecurityIntegrityReport,
    onExitApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SecureScreenEffect(enabled = true)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D14))
            .padding(24.dp)
            .testTag("security_tamper_blocking_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF151A26),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GppBad,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(34.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Security Verification Failed",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "JH Music detected an unauthorized modification or runtime hooking attempt. Please install the official signed release to protect your account and private chats.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB4BED2),
                    textAlign = TextAlign.Center,
                )
                if (report.tamperSignals.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = report.tamperSignals.joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFCA5A5),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onExitApp,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("security_tamper_exit_button"),
                ) {
                    Text("Close App", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
