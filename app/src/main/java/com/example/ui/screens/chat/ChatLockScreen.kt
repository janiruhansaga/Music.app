package com.example.ui.screens.chat

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.chat.ChatLockConfig
import com.example.chat.ChatLockManager
import com.example.security.SecureScreenEffect
import com.example.ui.components.AdaptiveGlassCard

internal fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return current as? FragmentActivity
}

@Composable
fun GuestChatSignInPrompt(
    isSigningIn: Boolean,
    errorMessage: String?,
    onSignInWithGoogle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AdaptiveGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            cornerRadius = 28.dp,
            strongGlass = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF10B981), Color(0xFF0EA5E9)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Secure Chat",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "JH Music Secure Chat",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Sign in with Google to add friends by email, chat privately with Password & Biometric lock, send View-Once screenshot-blocked photos, voice messages, and create groups.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = onSignInWithGoogle,
                    enabled = !isSigningIn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("chat_google_sign_in_button"),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Signing in…")
                    } else {
                        Text("Continue with Google", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun ChatLockScreen(
    lockConfig: ChatLockConfig,
    biometricAvailable: Boolean,
    lockManager: ChatLockManager,
    lockError: String?,
    onCreatePasscode: (passcode: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onUnlockWithPasscode: (String) -> Unit,
    onBiometricUnlocked: () -> Unit,
    onBiometricError: (String) -> Unit,
    onClearError: () -> Unit,
) {
    SecureScreenEffect(enabled = true)
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    var passwordInput by rememberSaveable { mutableStateOf("") }
    var confirmInput by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var enableBiometricChoice by rememberSaveable { mutableStateOf(biometricAvailable) }
    var autoPromptedBiometric by remember { mutableStateOf(false) }

    // Automatically trigger Biometric prompt once if enabled
    LaunchedEffect(lockConfig.hasPasscode, lockConfig.biometricEnabled, biometricAvailable) {
        if (lockConfig.hasPasscode && lockConfig.biometricEnabled && biometricAvailable && !autoPromptedBiometric) {
            autoPromptedBiometric = true
            activity?.let { act ->
                lockManager.showBiometricPrompt(
                    activity = act,
                    onAuthenticated = onBiometricUnlocked,
                    onError = onBiometricError,
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AdaptiveGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            cornerRadius = 28.dp,
            strongGlass = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF10B981), Color(0xFF059669)),
                            ),
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (lockConfig.hasPasscode) Icons.Rounded.Lock else Icons.Rounded.Security,
                        contentDescription = "Chat Vault Lock",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = if (lockConfig.hasPasscode) "Secure Chat Locked" else "Protect Your Chat Vault",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = if (lockConfig.hasPasscode) {
                        "Enter your Chat Password or use Fingerprint / Face Unlock to view messages."
                    } else {
                        "Set a private Password or PIN to lock your chats, voice notes, and view-once photos."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(20.dp))

                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                        passwordInput = it.take(32)
                        if (lockError != null) onClearError()
                    },
                    label = {
                        Text(if (lockConfig.hasPasscode) "Chat Password / PIN" else "Create Password / PIN (min 4)")
                    },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (lockConfig.hasPasscode) ImeAction.Done else ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (lockConfig.hasPasscode) {
                                onUnlockWithPasscode(passwordInput)
                            }
                        },
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_lock_password_input"),
                    shape = RoundedCornerShape(16.dp),
                )

                if (!lockConfig.hasPasscode) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = confirmInput,
                        onValueChange = {
                            confirmInput = it.take(32)
                            if (lockError != null) onClearError()
                        },
                        label = { Text("Confirm Password / PIN") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                onCreatePasscode(passwordInput, confirmInput, enableBiometricChoice)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_lock_confirm_input"),
                        shape = RoundedCornerShape(16.dp),
                    )

                    if (biometricAvailable) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fingerprint,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Biometric Unlock",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "Use Fingerprint or Face Unlock",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(
                                checked = enableBiometricChoice,
                                onCheckedChange = { enableBiometricChoice = it },
                                modifier = Modifier.testTag("chat_setup_biometric_switch"),
                            )
                        }
                    }
                }

                if (!lockError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = lockError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        if (lockConfig.hasPasscode) {
                            onUnlockWithPasscode(passwordInput)
                        } else {
                            onCreatePasscode(passwordInput, confirmInput, enableBiometricChoice)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("chat_lock_submit_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (lockConfig.hasPasscode) "Unlock Chat" else "Set Lock & Enter Chat",
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (lockConfig.hasPasscode && lockConfig.biometricEnabled && biometricAvailable && activity != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            lockManager.showBiometricPrompt(
                                activity = activity,
                                onAuthenticated = onBiometricUnlocked,
                                onError = onBiometricError,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("chat_biometric_unlock_button"),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = "Unlock with Biometrics",
                            tint = Color(0xFF10B981),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock with Fingerprint / Face")
                    }
                }
            }
        }
    }
}

@Composable
fun ChatSecuritySettingsDialog(
    biometricEnabled: Boolean,
    biometricAvailable: Boolean,
    onToggleBiometric: (Boolean) -> Unit,
    onChangePasscode: (newPasscode: String, confirmPasscode: String, enableBiometric: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat Vault Security") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (biometricAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Fingerprint / Face Unlock", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Unlock Secure Chat quickly with biometrics",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = biometricEnabled,
                            onCheckedChange = onToggleBiometric,
                            modifier = Modifier.testTag("chat_settings_biometric_switch"),
                        )
                    }
                }

                Text(
                    text = "Change Chat Password / PIN",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.take(32)
                        localError = null
                    },
                    label = { Text("New Password / PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.take(32)
                        localError = null
                    },
                    label = { Text("Confirm New Password / PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!localError.isNullOrBlank()) {
                    Text(
                        text = localError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = newPin.trim()
                    when {
                        trimmed.isEmpty() -> onDismiss()
                        trimmed.length < 4 -> localError = "Use at least 4 characters."
                        trimmed != confirmPin.trim() -> localError = "Passwords do not match."
                        else -> {
                            onChangePasscode(trimmed, confirmPin.trim(), biometricEnabled)
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.testTag("chat_security_save_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
