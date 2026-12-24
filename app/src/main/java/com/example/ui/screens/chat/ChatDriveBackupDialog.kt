package com.example.ui.screens.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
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

private val WaBackupSurface = Color(0xFF111B21)
private val WaBackupCard = Color(0xFF1F2C34)
private val WaBackupGreen = Color(0xFF00A884)
private val WaBackupTextPrimary = Color(0xFFE9EDEF)
private val WaBackupTextMuted = Color(0xFF8696A0)
private val WaBackupAmber = Color(0xFFF59E0B)

/**
 * WhatsApp-style Chat Backup sheet/dialog with explicit media selection toggles
 * ("Include Photos & GIFs", "Include Voice Notes"), live size estimates, optional
 * AES-256-GCM end-to-end encryption, and Restore controls.
 *
 * View-Once (`oneTime`) photos are explicitly highlighted and guaranteed never to be backed up.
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
    onToggleIncludePhotosAndGifs: (Boolean) -> Unit,
    onToggleIncludeVoiceNotes: (Boolean) -> Unit,
    onToggleAutoCleanRelay: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SecureScreenEffect(enabled = true)
    var encryptionPassphrase by remember { mutableStateOf("") }
    var showEncryptionSection by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val cfg = state.config
    val stats = state.archiveStats

    val lastBackupLabel = remember(cfg.lastBackupEpochMs) {
        if (cfg.lastBackupEpochMs <= 0L) {
            "Never"
        } else {
            SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(cfg.lastBackupEpochMs))
        }
    }
    val cloudSizeLabel = remember(cfg.lastBackupSizeBytes, state.remoteBackupFoundBytes) {
        val bytes = when {
            cfg.lastBackupSizeBytes > 0L -> cfg.lastBackupSizeBytes
            (state.remoteBackupFoundBytes ?: 0L) > 0L -> state.remoteBackupFoundBytes ?: 0L
            else -> 0L
        }
        if (bytes <= 0L) "0 KB" else formatDriveBytes(bytes)
    }

    val estimatedNextBytes = remember(stats, cfg.includePhotosAndGifs, cfg.includeVoiceNotes) {
        stats.estimatedSizeBytes(
            includePhotosAndGifs = cfg.includePhotosAndGifs,
            includeVoiceNotes = cfg.includeVoiceNotes,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WaBackupSurface,
        titleContentColor = WaBackupTextPrimary,
        textContentColor = WaBackupTextPrimary,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(WaBackupGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (cfg.driveConnected) Icons.Rounded.CloudDone else Icons.Rounded.Backup,
                    contentDescription = null,
                    tint = WaBackupGreen,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Chat Backup",
                    fontWeight = FontWeight.Bold,
                    color = WaBackupTextPrimary,
                )
                Text(
                    text = "Back up your messages & media to your Google account",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaBackupTextMuted,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. WhatsApp-style "Last Backup" Summary Block
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = WaBackupCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (cfg.driveConnected) WaBackupGreen.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.06f),
                            RoundedCornerShape(16.dp),
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "LAST BACKUP",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = WaBackupGreen,
                            letterSpacing = 0.8.sp,
                        )
                        Text(
                            text = "Cloud Backup: $lastBackupLabel" +
                                if (cfg.lastBackupEncrypted) " • Encrypted" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = WaBackupTextPrimary,
                        )
                        Text(
                            text = "Cloud Size: $cloudSizeLabel • ${cfg.lastBackupMessageCount} msgs" +
                                if (cfg.lastBackupPhotoGifCount > 0 || cfg.lastBackupVoiceCount > 0) {
                                    " (${cfg.lastBackupPhotoGifCount} photos/GIFs, ${cfg.lastBackupVoiceCount} voice)"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = WaBackupTextMuted,
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        Text(
                            text = "On this phone: ${stats.totalMessages} msgs (${stats.photoAndGifCount} photos/GIFs • ${stats.voiceCount} voice notes)",
                            style = MaterialTheme.typography.labelSmall,
                            color = WaBackupTextPrimary.copy(alpha = 0.88f),
                        )
                        if (userEmail.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = WaBackupTextMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = userEmail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WaBackupTextMuted,
                                )
                            }
                        }
                    }
                }

                // 2. WhatsApp-style Media Selection Section (Photos/GIFs & Voice Notes)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = WaBackupCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "MEDIA TO INCLUDE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = WaBackupGreen,
                                letterSpacing = 0.8.sp,
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = WaBackupGreen.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "Est. ${formatDriveBytes(estimatedNextBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = WaBackupGreen,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        WaBackupMediaToggleRow(
                            icon = Icons.Rounded.PhotoLibrary,
                            title = "Include Photos & GIFs",
                            subtitle = if (stats.photoAndGifCount > 0) {
                                "${stats.photoAndGifCount} items • ~${formatDriveBytes(stats.photosAndGifsBytesEstimate)}"
                            } else {
                                "Back up sent & received photos and GIFs"
                            },
                            checked = cfg.includePhotosAndGifs,
                            onCheckedChange = onToggleIncludePhotosAndGifs,
                            testTag = "backup_include_photos_switch",
                        )

                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))

                        WaBackupMediaToggleRow(
                            icon = Icons.Rounded.GraphicEq,
                            title = "Include Voice Notes",
                            subtitle = if (stats.voiceCount > 0) {
                                "${stats.voiceCount} voice notes • ~${formatDriveBytes(stats.voiceBytesEstimate)}"
                            } else {
                                "Back up sent & received voice messages"
                            },
                            checked = cfg.includeVoiceNotes,
                            onCheckedChange = onToggleIncludeVoiceNotes,
                            testTag = "backup_include_voice_switch",
                        )

                        Text(
                            text = if (!cfg.includePhotosAndGifs && !cfg.includeVoiceNotes) {
                                "Text messages & emoji only — fastest, smallest backup."
                            } else {
                                "Selected media will be backed up alongside your messages."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = WaBackupTextMuted,
                        )
                    }
                }

                // 3. Feedback banners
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
                        color = WaBackupGreen.copy(alpha = 0.18f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = WaBackupTextPrimary,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                // 4. Prominent WhatsApp-style Green "Back Up" & "Restore" Buttons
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
                            color = WaBackupGreen,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Backing up / syncing chats…",
                            style = MaterialTheme.typography.bodySmall,
                            color = WaBackupTextPrimary,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onBackupNow(encryptionPassphrase.ifBlank { null }) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WaBackupGreen,
                                contentColor = Color(0xFF0B141A),
                            ),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1.15f)
                                .height(48.dp)
                                .testTag("drive_backup_now_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Back Up", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        OutlinedButton(
                            onClick = { onRestoreNow(encryptionPassphrase.ifBlank { null }) },
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = WaBackupGreen),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drive_restore_now_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }

                    if (!cfg.driveConnected) {
                        TextButton(
                            onClick = onConnectDrive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drive_connect_button"),
                        ) {
                            Text(
                                text = "Check existing Cloud Backup",
                                color = WaBackupGreen,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                // 5. Strict View-Once protection guarantee badge
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = WaBackupAmber.copy(alpha = 0.12f),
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
                            tint = WaBackupAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "View-Once photos are strictly excluded — never backed up to Cloud.",
                            style = MaterialTheme.typography.labelSmall,
                            color = WaBackupTextPrimary.copy(alpha = 0.9f),
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // 6. WhatsApp-Style Backup Settings (Auto-Backup, E2E Encryption, Relay Cleanup)
                WaBackupMediaToggleRow(
                    icon = Icons.Rounded.Schedule,
                    title = "Auto-Backup Chats",
                    subtitle = "Automatically back up using your selected media options above",
                    checked = cfg.autoBackupEnabled,
                    onCheckedChange = onToggleAutoBackup,
                    testTag = "backup_auto_switch",
                )

                // Collapsible End-to-End Encrypted Backup section
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = WaBackupCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showEncryptionSection = !showEncryptionSection },
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EnhancedEncryption,
                                    contentDescription = null,
                                    tint = WaBackupGreen,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column {
                                    Text(
                                        text = "End-to-End Encrypted Backup",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = WaBackupTextPrimary,
                                    )
                                    Text(
                                        text = if (encryptionPassphrase.isNotBlank() || cfg.lastBackupEncrypted) {
                                            "Protected with AES-256 passphrase"
                                        } else {
                                            "Off • Tap to set optional passphrase"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WaBackupTextMuted,
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showEncryptionSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle encryption options",
                                tint = WaBackupTextMuted,
                            )
                        }

                        AnimatedVisibility(visible = showEncryptionSection || cfg.lastBackupEncrypted) {
                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                OutlinedTextField(
                                    value = encryptionPassphrase,
                                    onValueChange = { encryptionPassphrase = it.take(64) },
                                    label = {
                                        Text(
                                            if (cfg.lastBackupEncrypted) {
                                                "Backup Passphrase (Required for encrypted backup)"
                                            } else {
                                                "Backup Passphrase (Optional, min 8 chars)"
                                            },
                                        )
                                    },
                                    placeholder = { Text("Min 8 characters for AES-256-GCM") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("drive_encryption_passphrase_input"),
                                )
                            }
                        }
                    }
                }

                DriveToggleRow(
                    title = "Auto-Free Relay Space",
                    subtitle = "Clear private DM/group relay copies once saved locally (paused while 2 devices are active)",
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
                                    text = "Delete your cloud chat backup? Local chats on this phone stay intact.",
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
                            Text("Delete Cloud Backup", fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = WaBackupGreen, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun WaBackupMediaToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) WaBackupGreen else WaBackupTextMuted,
                modifier = Modifier.size(20.dp),
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = WaBackupTextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = WaBackupTextMuted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = WaBackupGreen,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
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
                color = WaBackupTextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = WaBackupTextMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = WaBackupGreen,
            ),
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
