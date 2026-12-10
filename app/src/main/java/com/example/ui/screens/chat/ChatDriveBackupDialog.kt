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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.chat.DriveBackupUiState
import com.example.security.SecureScreenEffect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DriveAccentGreen = Color(0xFF00A884)
private val DriveAmber = Color(0xFFF59E0B)

/**
 * Dialog managing personal Google Drive (`appDataFolder`) private chat storage, optional
 * AES-256-GCM end-to-end backup encryption, restore, and automatic Firebase relay cleanup.
 *
 * View-Once (`oneTime`) photos are explicitly highlighted and guaranteed never to be archived.
 */
@Composable
fun ChatGoogleDriveBackupDialog(
    state: DriveBackupUiState,
    userEmail: String,
    onConnectDrive: () -> Unit,
    onBackupNow: (passphrase: String?) -> Unit,
    onRestoreNow: (passphrase: String?) -> Unit,
    onDeleteRemoteBackup: () -> Unit,
    onToggleAutoBackup: (Boolean) -> Unit,
    onToggleAutoCleanRelay: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SecureScreenEffect(enabled = true)
    var encryptionPassphrase by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val cfg = state.config
    val lastBackupLabel = remember(cfg.lastBackupEpochMs) {
        if (cfg.lastBackupEpochMs <= 0L) {
            "Not backed up yet"
        } else {
            SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(cfg.lastBackupEpochMs))
        }
    }
    val backupSizeLabel = remember(cfg.lastBackupSizeBytes, state.remoteBackupFoundBytes) {
        val bytes = when {
            cfg.lastBackupSizeBytes > 0L -> cfg.lastBackupSizeBytes
            (state.remoteBackupFoundBytes ?: 0L) > 0L -> state.remoteBackupFoundBytes ?: 0L
            else -> 0L
        }
        if (bytes <= 0L) "0 KB" else formatDriveBytes(bytes)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (cfg.driveConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                contentDescription = null,
                tint = DriveAccentGreen,
            )
        },
        title = { Text("Google Drive Chat Storage") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Status summary card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (cfg.driveConnected) {
                        DriveAccentGreen.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (cfg.driveConnected) DriveAccentGreen.copy(alpha = 0.45f) else Color.Transparent,
                            RoundedCornerShape(16.dp),
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (cfg.driveConnected) DriveAccentGreen else DriveAmber),
                            )
                            Text(
                                text = if (cfg.driveConnected) {
                                    "Connected to Your Personal Google Drive"
                                } else {
                                    "Using Device Storage Only (Connect Drive)"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (userEmail.isNotBlank()) {
                            Text(
                                text = "Account: $userEmail (Hidden App Folder)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "Saved locally: ${state.localArchivedMessageCount} msgs • Drive size: $backupSizeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Last Drive backup: $lastBackupLabel" +
                                if (cfg.lastBackupEncrypted) " (AES-256 Encrypted)" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Strict View-Once protection guarantee badge
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DriveAmber.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            tint = DriveAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "View-Once photos are strictly excluded — never saved locally, never uploaded to Google Drive, and cannot be saved.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // Feedback banners
                state.lastError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                state.lastSuccessNote?.let { note ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DriveAccentGreen.copy(alpha = 0.18f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                // Primary Drive Actions
                if (state.isWorking) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = DriveAccentGreen,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Syncing with your Google Drive…",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (!cfg.driveConnected) {
                    Button(
                        onClick = onConnectDrive,
                        colors = ButtonDefaults.buttonColors(containerColor = DriveAccentGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drive_connect_button"),
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Connect My Google Drive", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onBackupNow(encryptionPassphrase.ifBlank { null }) },
                            colors = ButtonDefaults.buttonColors(containerColor = DriveAccentGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("drive_backup_now_button"),
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Back Up", color = Color.White, fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { onRestoreNow(encryptionPassphrase.ifBlank { null }) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("drive_restore_now_button"),
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore", fontSize = 13.sp)
                        }
                    }
                }

                HorizontalDivider()

                // Optional End-to-End AES-256 Encryption Passphrase
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EnhancedEncryption,
                        contentDescription = null,
                        tint = DriveAccentGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Optional End-to-End Backup Encryption",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }

                OutlinedTextField(
                    value = encryptionPassphrase,
                    onValueChange = { encryptionPassphrase = it.take(64) },
                    label = { Text("Backup Passphrase (Optional)") },
                    placeholder = { Text("Leave empty for hidden Drive app folder only") },
                    visualTransformation = PasswordVisualTransformation(),
                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("drive_encryption_passphrase_input"),
                )

                HorizontalDivider()

                // Hybrid Storage Toggles
                DriveToggleRow(
                    title = "Auto-Backup to Google Drive",
                    subtitle = "Automatically save new private messages to your Drive app folder",
                    checked = cfg.autoBackupEnabled,
                    onCheckedChange = onToggleAutoBackup,
                )

                DriveToggleRow(
                    title = "Auto-Free Firebase Relay Space",
                    subtitle = "Clear private DM & group messages from Firebase once all members have saved their copy (Public communities stay online)",
                    checked = cfg.autoCleanRelayEnabled,
                    onCheckedChange = onToggleAutoCleanRelay,
                )

                if (cfg.driveConnected) {
                    if (showDeleteConfirm) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Delete your Google Drive chat backup? Local chats on this phone stay intact.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
                                    Button(
                                        onClick = {
                                            showDeleteConfirm = false
                                            onDeleteRemoteBackup()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    ) {
                                        Text("Delete", color = Color.White)
                                    }
                                }
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            enabled = !state.isWorking,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete Backup from My Google Drive", fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun DriveToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

private fun formatDriveBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
