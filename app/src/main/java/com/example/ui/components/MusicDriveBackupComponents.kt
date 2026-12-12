package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.AddToDrive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.backup.DriveBackupFrequency
import com.example.data.backup.formatDriveBackupBytes
import com.example.data.backup.formatDriveBackupTimestamp
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.viewmodel.MusicDriveBackupUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicDriveBackupSettingsCard(
    isSignedIn: Boolean,
    userEmail: String?,
    driveState: MusicDriveBackupUiState,
    onSignInWithGoogle: () -> Unit,
    onConnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRestoreNow: () -> Unit,
    onDeleteDriveBackup: () -> Unit,
    onSelectFrequency: (DriveBackupFrequency) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleIncludeSearchHistory: (Boolean) -> Unit,
    onToggleIncludePlaylistsAndFavorites: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    val config = driveState.config
    val hasBackupRecord = config.lastBackupEpochMs > 0L || driveState.remoteBackup != null

    AdaptiveGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("music_drive_backup_section"),
        cornerRadius = 24.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row with Drive badge and Connected pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (config.driveConnected) {
                        EmeraldSuccess.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (config.driveConnected) {
                                Icons.Rounded.CloudDone
                            } else {
                                Icons.Rounded.AddToDrive
                            },
                            contentDescription = null,
                            tint = if (config.driveConnected) {
                                EmeraldSuccess
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.drive_backup_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.drive_backup_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (isSignedIn) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (config.driveConnected) {
                            EmeraldSuccess.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Text(
                            text = if (config.driveConnected) {
                                stringResource(R.string.drive_backup_status_connected)
                            } else {
                                stringResource(R.string.drive_backup_status_not_connected)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (config.driveConnected) {
                                EmeraldSuccess
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (!isSignedIn) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.drive_backup_signin_required),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onSignInWithGoogle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("drive_backup_signin_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddToDrive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.auth_sign_in_with_google))
                        }
                    }
                }
            } else {
                // WhatsApp-style "Last Backup" summary card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.drive_backup_last_backup_header),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (config.lastBackupEpochMs > 0L) {
                                stringResource(
                                    R.string.drive_backup_last_time_format,
                                    formatDriveBackupTimestamp(config.lastBackupEpochMs),
                                )
                            } else {
                                stringResource(R.string.drive_backup_never)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (!userEmail.isNullOrBlank()) {
                            Text(
                                text = stringResource(R.string.drive_backup_google_account_format, userEmail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (config.lastBackupSizeBytes > 0L || driveState.remoteBackup != null) {
                            val sizeBytes = if (config.lastBackupSizeBytes > 0L) {
                                config.lastBackupSizeBytes
                            } else {
                                driveState.remoteBackup?.sizeBytes ?: 0L
                            }
                            Text(
                                text = stringResource(
                                    R.string.drive_backup_size_and_counts_format,
                                    formatDriveBackupBytes(sizeBytes),
                                    config.lastBackupHistoryCount,
                                    config.lastBackupSearchCount,
                                    config.lastBackupFavoriteCount,
                                    config.lastBackupPlaylistCount,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Live progress / status / error feedback
                AnimatedVisibility(visible = driveState.isBusy) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                    )
                }

                if (!driveState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = driveState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.Medium,
                    )
                }

                if (!driveState.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = driveState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                // Primary Actions (Connect OR Back Up Now + Restore)
                if (!config.driveConnected) {
                    Button(
                        onClick = onConnectDrive,
                        enabled = !driveState.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("drive_backup_connect_button"),
                    ) {
                        if (driveState.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.drive_backup_connecting))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AddToDrive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.drive_backup_connect_button))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onBackupNow,
                            enabled = !driveState.isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldSuccess,
                                contentColor = MaterialTheme.colorScheme.surface,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("drive_backup_now_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.drive_backup_now_button),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        FilledTonalButton(
                            onClick = onRestoreNow,
                            enabled = !driveState.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("drive_backup_restore_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.drive_backup_restore_button),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // WhatsApp-style Auto Backup Schedule Selector
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.drive_backup_frequency_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.drive_backup_frequency_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DriveBackupFrequency.entries.forEach { freq ->
                        val selected = config.frequency == freq
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectFrequency(freq) },
                            label = { Text(freq.label) },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("drive_backup_freq_${freq.key}"),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Wi-Fi Only Switch (WhatsApp-style)
                DriveBackupToggleRow(
                    icon = Icons.Rounded.Wifi,
                    title = stringResource(R.string.drive_backup_wifi_only_title),
                    subtitle = stringResource(R.string.drive_backup_wifi_only_subtitle),
                    checked = config.wifiOnly,
                    onCheckedChange = onToggleWifiOnly,
                    testTag = "drive_backup_wifi_only_switch",
                )

                // Include Search History Switch
                DriveBackupToggleRow(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.drive_backup_include_search_title),
                    subtitle = stringResource(R.string.drive_backup_include_search_subtitle),
                    checked = config.includeSearchHistory,
                    onCheckedChange = onToggleIncludeSearchHistory,
                    testTag = "drive_backup_include_search_switch",
                )

                // Include Playlists & Favorites Switch
                DriveBackupToggleRow(
                    icon = Icons.Rounded.LibraryMusic,
                    title = stringResource(R.string.drive_backup_include_library_title),
                    subtitle = stringResource(R.string.drive_backup_include_library_subtitle),
                    checked = config.includePlaylistsAndFavorites,
                    onCheckedChange = onToggleIncludePlaylistsAndFavorites,
                    testTag = "drive_backup_include_library_switch",
                )

                if (config.driveConnected && hasBackupRecord) {
                    OutlinedButton(
                        onClick = { showDeleteConfirmDialog = true },
                        enabled = !driveState.isBusy,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("drive_backup_delete_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.drive_backup_delete_button))
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(stringResource(R.string.drive_backup_delete_confirm_title)) },
            text = { Text(stringResource(R.string.drive_backup_delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteDriveBackup()
                    },
                    modifier = Modifier.testTag("drive_backup_delete_confirm_yes"),
                ) {
                    Text(
                        text = stringResource(R.string.drive_backup_delete_confirm_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirmDialog = false },
                    modifier = Modifier.testTag("drive_backup_delete_confirm_cancel"),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DriveBackupToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(testTag),
        )
    }
}

/**
 * WhatsApp-style welcome-back dialog shown on a fresh install / reinstall
 * when signed into Google and Google Drive permission is needed to restore
 * the user's previous listening history, search history, favorites & playlists.
 */
@Composable
fun ReinstallDriveRestoreDialog(
    onRestoreClick: () -> Unit,
    onSkipClick: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onSkipClick,
        icon = {
            Surface(
                shape = CircleShape,
                color = EmeraldSuccess.copy(alpha = 0.16f),
                modifier = Modifier.size(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        },
        title = {
            Text(
                text = stringResource(R.string.drive_restore_dialog_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.drive_restore_dialog_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = onRestoreClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldSuccess,
                    contentColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("drive_reinstall_restore_confirm"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.drive_restore_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkipClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("drive_reinstall_restore_skip"),
            ) {
                Text(stringResource(R.string.drive_restore_dialog_skip))
            }
        },
    )
}
