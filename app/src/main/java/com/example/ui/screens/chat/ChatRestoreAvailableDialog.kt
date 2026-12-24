package com.example.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chat.archive.RemoteDriveBackupInfo
import com.example.security.SecureScreenEffect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RestoreSurface = Color(0xFF111B21)
private val RestoreCard = Color(0xFF1F2C34)
private val RestoreGreen = Color(0xFF00A884)
private val RestoreTextPrimary = Color(0xFFE9EDEF)
private val RestoreTextMuted = Color(0xFF8696A0)

/**
 * Automatic Chat Backup Restore Available dialog shown after sign-in when a verified
 * account-owned cloud chat backup exists for the signed-in Firebase UID.
 *
 * Selecting "Not Now" preserves the cloud backup untouched, suppresses repeated prompts
 * for the same backup timestamp, and allows manual restoration anytime from Settings or Chat Backup.
 */
@Composable
fun ChatRestoreAvailableDialog(
    backupInfo: RemoteDriveBackupInfo,
    userEmail: String,
    isRestoring: Boolean,
    errorMessage: String?,
    onRestoreNow: (passphrase: String?) -> Unit,
    onNotNow: () -> Unit,
) {
    SecureScreenEffect(enabled = true)
    var passphrase by remember { mutableStateOf("") }

    val formattedDate = remember(backupInfo.updatedAtMs) {
        if (backupInfo.updatedAtMs > 0L) {
            SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault())
                .format(Date(backupInfo.updatedAtMs))
        } else {
            backupInfo.modifiedTimeIso.ifBlank { "Available" }
        }
    }

    val formattedSize = remember(backupInfo.sizeBytes) {
        formatRestoreBytes(backupInfo.sizeBytes)
    }

    AlertDialog(
        onDismissRequest = { if (!isRestoring) onNotNow() },
        containerColor = RestoreSurface,
        titleContentColor = RestoreTextPrimary,
        textContentColor = RestoreTextPrimary,
        icon = {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(RestoreGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    tint = RestoreGreen,
                    modifier = Modifier.size(28.dp),
                )
            }
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Chat Backup Found",
                    fontWeight = FontWeight.Bold,
                    color = RestoreTextPrimary,
                )
                if (userEmail.isNotBlank()) {
                    Text(
                        text = userEmail,
                        style = MaterialTheme.typography.labelSmall,
                        color = RestoreTextMuted,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "A verified cloud chat backup was found for your account. Restore your conversation history to this device now?",
                    style = MaterialTheme.typography.bodySmall,
                    color = RestoreTextPrimary.copy(alpha = 0.9f),
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RestoreCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, RestoreGreen.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RestoreMetaRow(label = "Backup Date", value = formattedDate)
                        if (backupInfo.sizeBytes > 0L) {
                            RestoreMetaRow(label = "Backup Size", value = formattedSize)
                        }
                        RestoreMetaRow(
                            label = "Encryption",
                            value = if (backupInfo.encrypted) "AES-256-GCM Encrypted" else "Account-Isolated Cloud",
                            valueColor = if (backupInfo.encrypted) RestoreGreen else RestoreTextPrimary,
                        )
                        val versionLabel = buildString {
                            append("v${backupInfo.schemaVersion}")
                            if (backupInfo.backupFormatVersion.isNotBlank()) {
                                append(" • ${backupInfo.backupFormatVersion}")
                            }
                        }
                        RestoreMetaRow(label = "Backup Version", value = versionLabel)
                        if (backupInfo.messageCount > 0) {
                            val mediaDetail = buildString {
                                val parts = mutableListOf<String>()
                                if (backupInfo.includedPhotoGifCount > 0) {
                                    parts += "${backupInfo.includedPhotoGifCount} photos/GIFs"
                                }
                                if (backupInfo.includedVoiceCount > 0) {
                                    parts += "${backupInfo.includedVoiceCount} voice"
                                }
                                if (parts.isNotEmpty()) append(" (${parts.joinToString(", ")})")
                            }
                            RestoreMetaRow(
                                label = "Messages",
                                value = "${backupInfo.messageCount}$mediaDetail",
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Icon(
                                imageVector = if (backupInfo.encrypted) Icons.Rounded.EnhancedEncryption else Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = RestoreGreen,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Ownership & integrity verified • View-Once photos excluded",
                                style = MaterialTheme.typography.labelSmall,
                                color = RestoreTextMuted,
                            )
                        }
                    }
                }

                if (backupInfo.encrypted) {
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it.take(64) },
                        label = { Text("Backup Passphrase") },
                        placeholder = { Text("Enter passphrase to decrypt backup") },
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        singleLine = true,
                        enabled = !isRestoring,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_restore_passphrase_input"),
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Text(
                    text = "If you choose Not Now, your cloud backup stays safe and you can restore anytime from Settings or Chat Backup.",
                    style = MaterialTheme.typography.labelSmall,
                    color = RestoreTextMuted,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onRestoreNow(passphrase.ifBlank { null }) },
                enabled = !isRestoring && (!backupInfo.encrypted || passphrase.isNotBlank()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RestoreGreen,
                    contentColor = Color(0xFF0B141A),
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("chat_restore_now_button"),
            ) {
                if (isRestoring) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF0B141A),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Restoring…", fontWeight = FontWeight.Bold)
                } else {
                    Text("Restore Now", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onNotNow,
                enabled = !isRestoring,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("chat_restore_not_now_button"),
            ) {
                Text("Not Now", color = RestoreTextPrimary)
            }
        },
    )
}

@Composable
private fun RestoreMetaRow(
    label: String,
    value: String,
    valueColor: Color = RestoreTextPrimary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = RestoreTextMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
        )
    }
}

private fun formatRestoreBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
