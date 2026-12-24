package com.example.ui.screens.chat

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.chat.ChatMediaHelper
import com.example.chat.ChatMessage
import com.example.security.SecureScreenEffect
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen View-Once photo viewer hardened with Android `WindowManager.LayoutParams.FLAG_SECURE`
 * so screenshots and screen recordings are blocked at the OS window level.
 * Closing, pressing Back, backgrounding (`ON_STOP`), or disposing permanently consumes and deletes
 * the photo payload from Firestore.
 */
@Composable
fun OneTimePhotoViewer(
    message: ChatMessage,
    onCloseAndConsume: () -> Unit,
) {
    val latestCloseAndConsume by rememberUpdatedState(onCloseAndConsume)
    val consumedOnce = remember(message.id) { AtomicBoolean(false) }
    val consumeIdempotently = remember(message.id) {
        {
            if (consumedOnce.compareAndSet(false, true)) {
                latestCloseAndConsume()
            }
        }
    }

    BackHandler(onBack = consumeIdempotently)

    // Enforce reference-counted OS-level screenshot & screen-recording block while View-Once photo is open
    SecureScreenEffect(enabled = true)

    // Auto-close and consume View-Once photo if user backgrounds the app or switches tasks
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, message.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                consumeIdempotently()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            consumeIdempotently()
        }
    }

    var isDecoding by remember(message.id) { mutableStateOf(true) }
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.mediaBase64) {
        isDecoding = true
        value = ChatMediaHelper.decodeBase64Bitmap(message.mediaBase64)
        isDecoding = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Photo Canvas
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            when {
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "View-Once protected photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                isDecoding -> {
                    CircularProgressIndicator(color = Color(0xFF00A884))
                }
                else -> {
                    Text(
                        text = "This View-Once photo is unavailable or has already expired.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            }
        }

        // Top Security Banner + Close Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color(0xFF0B141A).copy(alpha = 0.78f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF00A884).copy(alpha = 0.22f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ScreenshotMonitor,
                    contentDescription = null,
                    tint = Color(0xFF25D366),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "View Once (1) • Screenshots Blocked",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFE9EDEF),
                )
            }

            IconButton(
                onClick = consumeIdempotently,
                modifier = Modifier.testTag("one_time_photo_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close and delete photo",
                    tint = Color.White,
                )
            }
        }

        // Bottom Caption & Auto-Delete Notice
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (message.text.isNotBlank()) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            Surface(
                color = Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "This photo will be permanently deleted when you close it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}
