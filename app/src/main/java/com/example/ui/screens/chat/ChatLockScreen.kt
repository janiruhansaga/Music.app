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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
            .background(WaInfoBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = WaInfoSection,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(1.dp, WaInfoDivider, RoundedCornerShape(24.dp)),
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
                        .background(WaInfoAdminPillBg)
                        .border(1.5.dp, WaInfoGreen.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "JH Chat",
                        tint = WaInfoGreen,
                        modifier = Modifier.size(34.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Welcome to JH Chat",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = WaInfoTextPrimary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Sign in with Google to chat with friends, send emojis, GIFs, voice notes, View-Once photos, join communities, and back up your chats.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaInfoTextMuted,
                    textAlign = TextAlign.Center,
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = WaInfoDanger,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onSignInWithGoogle,
                    enabled = !isSigningIn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WaInfoGreen,
                        contentColor = WaInfoBg,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("chat_google_sign_in_button"),
                    shape = RoundedCornerShape(25.dp),
                ) {
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = WaInfoBg,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Signing in…", fontWeight = FontWeight.Bold)
                    } else {
                        Text("Continue with Google", fontWeight = FontWeight.Bold)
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
            .background(WaInfoBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = WaInfoSection,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(1.dp, WaInfoDivider, RoundedCornerShape(24.dp)),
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
                        .background(WaInfoAdminPillBg)
                        .border(1.5.dp, WaInfoGreen.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (lockConfig.hasPasscode) Icons.Rounded.Lock else Icons.Rounded.Security,
                        contentDescription = "Chat Lock",
                        tint = WaInfoGreen,
                        modifier = Modifier.size(34.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = if (lockConfig.hasPasscode) "JH Chat Locked" else "Set Up Chat Lock",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = WaInfoTextPrimary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = if (lockConfig.hasPasscode) {
                        "Enter your Chat Password or use Fingerprint / Face Unlock to open your chats."
                    } else {
                        "Create a private Password or PIN to protect your chats, voice notes, and view-once photos."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaInfoTextMuted,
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
                                tint = WaInfoTextMuted,
                            )
                        }
                    },
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_lock_password_input"),
                    shape = RoundedCornerShape(14.dp),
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
                        colors = waOutlinedFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_lock_confirm_input"),
                        shape = RoundedCornerShape(14.dp),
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
                                    tint = WaInfoGreen,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Biometric unlock",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = WaInfoTextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "Use Fingerprint or Face Unlock",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WaInfoTextMuted,
                                    )
                                }
                            }
                            Switch(
                                checked = enableBiometricChoice,
                                onCheckedChange = { enableBiometricChoice = it },
                                colors = waSwitchColors(),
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
                        color = WaInfoDanger,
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
                        .height(50.dp)
                        .testTag("chat_lock_submit_button"),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WaInfoGreen,
                        contentColor = WaInfoBg,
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
                        fontWeight = FontWeight.Bold,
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
                        border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                            brush = SolidColor(WaInfoGreen.copy(alpha = 0.6f)),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("chat_biometric_unlock_button"),
                        shape = RoundedCornerShape(25.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = "Unlock with Biometrics",
                            tint = WaInfoGreen,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock with Fingerprint / Face", color = WaInfoGreen, fontWeight = FontWeight.SemiBold)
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
    onChangePasscode: (currentPasscode: String, newPasscode: String, confirmPasscode: String, enableBiometric: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SecureScreenEffect(enabled = true)
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WaInfoCard,
        titleContentColor = WaInfoTextPrimary,
        textContentColor = WaInfoTextPrimary,
        title = { Text("Chat Lock Security", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (biometricAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Fingerprint / Face Unlock", fontWeight = FontWeight.SemiBold, color = WaInfoTextPrimary)
                            Text(
                                "Unlock JH Chat quickly with strong biometrics",
                                style = MaterialTheme.typography.bodySmall,
                                color = WaInfoTextMuted,
                            )
                        }
                        Switch(
                            checked = biometricEnabled,
                            onCheckedChange = onToggleBiometric,
                            colors = waSwitchColors(),
                            modifier = Modifier.testTag("chat_settings_biometric_switch"),
                        )
                    }
                }

                Text(
                    text = "Change Chat Password / PIN",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = WaInfoGreen,
                )

                OutlinedTextField(
                    value = currentPin,
                    onValueChange = {
                        currentPin = it.take(32)
                        localError = null
                    },
                    label = { Text("Current Password / PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_security_current_pin_input"),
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
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_security_new_pin_input"),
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
                    colors = waOutlinedFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_security_confirm_pin_input"),
                )

                if (!localError.isNullOrBlank()) {
                    Text(
                        text = localError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = WaInfoDanger,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedCurrent = currentPin.trim()
                    val trimmedNew = newPin.trim()
                    when {
                        trimmedNew.isEmpty() -> onDismiss()
                        trimmedCurrent.isEmpty() -> localError = "Enter your current password / PIN first."
                        trimmedNew.length < 4 -> localError = "Use at least 4 characters."
                        trimmedNew != confirmPin.trim() -> localError = "Passwords do not match."
                        else -> {
                            onChangePasscode(trimmedCurrent, trimmedNew, confirmPin.trim(), biometricEnabled)
                            onDismiss()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = WaInfoGreen),
                modifier = Modifier.testTag("chat_security_save_button"),
            ) {
                Text("Save", color = WaInfoBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = WaInfoGreen)
            }
        },
    )
}
