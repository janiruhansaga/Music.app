package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.KeyboardType
import com.example.BuildConfig
import com.example.R
import com.example.commute.CommuteAlarmState
import com.example.commute.formatCommuteDistance
import com.example.data.backup.DriveBackupFrequency
import com.example.data.cloud.CloudAppRelease
import com.example.data.cloud.UserDeviceSession
import com.example.data.preferences.AppColorPalette
import com.example.data.preferences.AudioQuality
import com.example.data.preferences.SnowfallMode
import com.example.data.preferences.UserPreferences
import com.example.data.update.UpdateCheckResult
import com.example.player.AudioEffectsState
import com.example.player.DualEarbudUiState
import com.example.security.SecurityIntegrityReport
import com.example.ui.components.AdaptiveGlassCard
import com.example.ui.components.LiveActiveUsersBadge
import com.example.ui.components.LocalBottomDockClearance
import com.example.ui.components.MusicDriveBackupSettingsCard
import com.example.ui.components.formatCacheSize
import com.example.ui.components.openUrlInBrowser
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.palettePreviewTokens
import com.example.ui.viewmodel.MusicDriveBackupUiState

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    audioEffectsState: AudioEffectsState,
    commuteAlarmState: CommuteAlarmState,
    cacheSizeBytes: Long,
    updateState: UpdateCheckResult,
    isSignedIn: Boolean,
    userDisplayName: String?,
    userEmail: String?,
    userPhotoUrl: String?,
    cloudFavoritesCount: Int,
    cloudPlaylistsCount: Int,
    isCloudSyncing: Boolean,
    isSigningInWithGoogle: Boolean,
    googleSignInError: String?,
    onSignInWithGoogle: () -> Unit,
    onBackupCloudNow: () -> Unit,
    onSignOut: () -> Unit,
    linkedDevices: List<UserDeviceSession> = emptyList(),
    currentDeviceId: String = "",
    onRemoveLinkedDevice: (String) -> Unit = {},
    onToggleAutoplay: (Boolean) -> Unit,
    onToggleGlassUi: (Boolean) -> Unit,
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    liveActiveUsersCount: Int? = null,
    onToggleSnowfall: (Boolean) -> Unit = {},
    onSelectSnowfallMode: (SnowfallMode) -> Unit = {},
    onSelectSnowfallIntervalSeconds: (Int) -> Unit = {},
    onPreviewSnowfallScale: (Float) -> Unit = {},
    onCommitSnowfallScale: (Float) -> Unit = {},
    securityReport: SecurityIntegrityReport? = null,
    onToggleAppWideScreenProtection: (Boolean) -> Unit = {},
    onSelectAudioQuality: (AudioQuality) -> Unit,
    onSelectCrossfadeSeconds: (Int) -> Unit = {},
    onToggleGaplessPlayback: (Boolean) -> Unit = {},
    onToggleShakeToSkip: (Boolean) -> Unit = {},
    onSelectShakeSensitivity: (Int) -> Unit = {},
    onOpenEqualizer: () -> Unit,
    onOpenCommuteAlarm: () -> Unit,
    dualEarbudState: DualEarbudUiState = DualEarbudUiState(),
    onOpenDualEarbud: () -> Unit = {},
    onOpenYouTubePlaylistImport: () -> Unit,
    onRefreshCacheSize: () -> Unit,
    onClearCache: () -> Unit,
    onCheckForUpdates: () -> Unit,
    isDeveloper: Boolean = false,
    latestCloudRelease: CloudAppRelease? = null,
    isPublishingCloudRelease: Boolean = false,
    onPublishCloudRelease: (Int, String, String, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
    musicDriveBackupState: MusicDriveBackupUiState = MusicDriveBackupUiState(),
    onConnectMusicDrive: () -> Unit = {},
    onBackupMusicDriveNow: () -> Unit = {},
    onRestoreMusicDriveNow: () -> Unit = {},
    onDeleteMusicDriveBackup: () -> Unit = {},
    onSelectDriveBackupFrequency: (DriveBackupFrequency) -> Unit = {},
    onToggleDriveBackupWifiOnly: (Boolean) -> Unit = {},
    onToggleDriveIncludeSearchHistory: (Boolean) -> Unit = {},
    onToggleDriveIncludePlaylistsAndFavorites: (Boolean) -> Unit = {},
    chatBackupLastEpochMs: Long = 0L,
    chatBackupMessageCount: Int = 0,
    chatBackupEncrypted: Boolean = false,
    chatLocalArchivedCount: Int = 0,
    onOpenChatBackupRestore: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        onRefreshCacheSize()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .testTag("settings_screen"),
    ) {
        // Top Header (supports both Top-Level Tab and Sub-screen back mode)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (onBack != null) 8.dp else 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.settings_back),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Playback, Theme Colors, Apple Glass & Updates",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (liveActiveUsersCount != null) {
                Spacer(modifier = Modifier.width(8.dp))
                LiveActiveUsersBadge(activeCount = liveActiveUsersCount)
            }
        }

        val bottomDockClearance = LocalBottomDockClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 32.dp + bottomDockClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 0. Google Account & Cloud Sync (Optional — supports Guest Mode)
            item(key = "account_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_account)) {
                    if (isSignedIn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!userPhotoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = userPhotoUrl,
                                    contentDescription = userDisplayName ?: "Google account avatar",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(30.dp),
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userDisplayName?.takeIf { it.isNotBlank() } ?: "JH Music Listener",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!userEmail.isNullOrBlank()) {
                                    Text(
                                        text = userEmail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = null,
                                        tint = EmeraldSuccess,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "$cloudFavoritesCount favorites • $cloudPlaylistsCount playlists synced",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldSuccess,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onBackupCloudNow,
                                enabled = !isCloudSyncing,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_cloud_sync_button"),
                            ) {
                                if (isCloudSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.settings_backing_up), maxLines = 1)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudUpload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.settings_backup_now), maxLines = 1)
                                }
                            }

                            OutlinedButton(
                                onClick = onSignOut,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_sign_out_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_sign_out), maxLines = 1)
                            }
                        }

                        // Linked Devices (up to 2 simultaneous devices on the same Google account)
                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        val displayDevices = remember(linkedDevices, currentDeviceId) {
                            linkedDevices
                                .sortedWith(
                                    compareByDescending<UserDeviceSession> { it.effectiveDeviceId() == currentDeviceId }
                                        .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L },
                                )
                                .take(UserDeviceSession.MAX_LINKED_DEVICES)
                        }
                        val connectedCount = displayDevices.size.coerceAtLeast(1)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_linked_devices_header"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_linked_devices_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "$connectedCount / ${UserDeviceSession.MAX_LINKED_DEVICES}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontFamily = MonoFontFamily,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_linked_devices_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (displayDevices.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                displayDevices.forEach { device ->
                                    val deviceId = device.effectiveDeviceId()
                                    val isCurrent = deviceId.isNotBlank() && deviceId == currentDeviceId
                                    val isActiveNow = isCurrent || device.isRecentlyActive()
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("linked_device_item_$deviceId"),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PhoneAndroid,
                                                contentDescription = null,
                                                tint = if (isActiveNow) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = device.deviceName.ifBlank { "Android Device" },
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    if (isCurrent) {
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = MaterialTheme.colorScheme.primaryContainer,
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.settings_this_device_badge),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                val statusText = if (isActiveNow) {
                                                    stringResource(R.string.settings_device_active_now)
                                                } else {
                                                    stringResource(R.string.settings_device_linked_status)
                                                }
                                                Text(
                                                    text = listOfNotNull(
                                                        device.osVersion.takeIf { it.isNotBlank() },
                                                        statusText,
                                                    ).joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isActiveNow) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (!isCurrent && deviceId.isNotBlank()) {
                                                IconButton(
                                                    onClick = { onRemoveLinkedDevice(deviceId) },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("remove_linked_device_$deviceId"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                                        contentDescription = stringResource(R.string.settings_remove_device_desc),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_guest_mode_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.settings_guest_mode_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!googleSignInError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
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
                                        text = googleSignInError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = onSignInWithGoogle,
                            enabled = !isSigningInWithGoogle,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF1A1C24),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("settings_google_sign_in_button"),
                        ) {
                            if (isSigningInWithGoogle) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF1A1C24),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.auth_signing_in),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF4285F4),
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "G",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.auth_sign_in_with_google),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // 0.5 Google Drive History & Library Auto-Backup (WhatsApp-style)
            item(key = "music_drive_backup_section") {
                MusicDriveBackupSettingsCard(
                    isSignedIn = isSignedIn,
                    userEmail = userEmail,
                    driveState = musicDriveBackupState,
                    onSignInWithGoogle = onSignInWithGoogle,
                    onConnectDrive = onConnectMusicDrive,
                    onBackupNow = onBackupMusicDriveNow,
                    onRestoreNow = onRestoreMusicDriveNow,
                    onDeleteDriveBackup = onDeleteMusicDriveBackup,
                    onSelectFrequency = onSelectDriveBackupFrequency,
                    onToggleWifiOnly = onToggleDriveBackupWifiOnly,
                    onToggleIncludeSearchHistory = onToggleDriveIncludeSearchHistory,
                    onToggleIncludePlaylistsAndFavorites = onToggleDriveIncludePlaylistsAndFavorites,
                )
            }

            // 0.6 Account-Isolated Chat Cloud Backup & Manual Restore
            if (isSignedIn) {
                item(key = "chat_cloud_backup_section") {
                    SettingsSectionCard(title = "Chat Cloud Backup & Restore") {
                        val lastChatBackupText = remember(chatBackupLastEpochMs) {
                            if (chatBackupLastEpochMs <= 0L) {
                                "No cloud chat backup checked yet"
                            } else {
                                "Last backup: " + java.text.SimpleDateFormat(
                                    "MMM d, yyyy • h:mm a",
                                    java.util.Locale.getDefault(),
                                ).format(java.util.Date(chatBackupLastEpochMs))
                            }
                        }
                        Text(
                            text = lastChatBackupText + if (chatBackupEncrypted) " • AES-256-GCM" else "",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "On this phone: $chatLocalArchivedCount archived msgs" +
                                if (chatBackupMessageCount > 0) " • Cloud: $chatBackupMessageCount msgs" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Backups stay linked to your signed-in account across reinstalls, phone changes, and sign-outs. View-Once photos are never backed up.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = onOpenChatBackupRestore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_chat_backup_restore_button"),
                        ) {
                            Text("Manage & Restore Chat Backup")
                        }
                    }
                }
            }

            // 1. Appearance — Apple Liquid Glass UI & Snowfall Effect
            item(key = "appearance_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_appearance)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BlurOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_glass_ui_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_glass_ui_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.glassUiEnabled,
                            onCheckedChange = onToggleGlassUi,
                            modifier = Modifier.testTag("settings_glass_ui_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Customizable App Color Palette Picker
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_color_palette_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_color_palette_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_color_palette_row"),
                    ) {
                        items(AppColorPalette.entries) { palette ->
                            val selected = preferences.colorPalette == palette
                            val tokens = palettePreviewTokens(palette)
                            val cardShape = RoundedCornerShape(18.dp)

                            Column(
                                modifier = Modifier
                                    .width(96.dp)
                                    .clip(cardShape)
                                    .background(
                                        color = if (selected) {
                                            tokens.primary.copy(alpha = 0.20f)
                                        } else {
                                            tokens.canvas.copy(alpha = 0.85f)
                                        },
                                        shape = cardShape,
                                    )
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) {
                                            tokens.primary
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        shape = cardShape,
                                    )
                                    .clickable { onSelectColorPalette(palette) }
                                    .padding(horizontal = 8.dp, vertical = 10.dp)
                                    .testTag("settings_palette_${palette.name.lowercase()}"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(42.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(tokens.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = palette.label,
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(tokens.secondary)
                                            .border(1.5.dp, tokens.canvas, CircleShape),
                                    )
                                }
                                Text(
                                    text = palette.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Snowfall Effect Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_snowfall_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_snowfall_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.snowfallEnabled,
                            onCheckedChange = onToggleSnowfall,
                            modifier = Modifier.testTag("settings_snowfall_switch"),
                        )
                    }

                    AnimatedVisibility(visible = preferences.snowfallEnabled) {
                        var sliderScale by remember(preferences.snowfallScale) {
                            mutableFloatStateOf(preferences.snowfallScale)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                        ) {
                            // Schedule Mode
                            Text(
                                text = stringResource(R.string.settings_snowfall_mode_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(SnowfallMode.entries) { mode ->
                                    val selected = preferences.snowfallMode == mode
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectSnowfallMode(mode) },
                                        label = { Text(mode.label, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                        modifier = Modifier.testTag("settings_snowfall_mode_${mode.name.lowercase()}"),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val modeHint = when (preferences.snowfallMode) {
                                SnowfallMode.ON_OPEN -> "Falls briefly each time you open JH Music, then fades out."
                                SnowfallMode.ALWAYS -> "Falls continuously from app open while you use the app."
                                SnowfallMode.PERIODIC -> "Falls in gentle bursts, pauses for ${formatSnowfallInterval(preferences.snowfallIntervalSeconds)}, then repeats."
                            }
                            Text(
                                text = modeHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            // Periodic Repeat Interval Selector
                            AnimatedVisibility(visible = preferences.snowfallMode == SnowfallMode.PERIODIC) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_snowfall_interval_label),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = formatSnowfallInterval(preferences.snowfallIntervalSeconds),
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    val intervalOptions = listOf(10, 20, 30, 60, 120, 300)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(intervalOptions) { secs ->
                                            val selected = preferences.snowfallIntervalSeconds == secs
                                            FilterChip(
                                                selected = selected,
                                                onClick = { onSelectSnowfallIntervalSeconds(secs) },
                                                label = { Text(formatSnowfallInterval(secs), maxLines = 1) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                ),
                                                modifier = Modifier.testTag("settings_snowfall_interval_${secs}s"),
                                            )
                                        }
                                    }
                                }
                            }

                            // Snowflake Scale Slider
                            Spacer(modifier = Modifier.height(14.dp))
                            val scaleLabel = when {
                                sliderScale < 0.75f -> "Tiny"
                                sliderScale < 0.92f -> "Small"
                                sliderScale <= 1.15f -> "Normal"
                                sliderScale <= 1.65f -> "Large"
                                else -> "Extra Large"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_snowfall_scale_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.1fx", sliderScale)} • $scaleLabel",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = sliderScale,
                                onValueChange = { next ->
                                    val rounded = (next * 10f).toInt() / 10f
                                    sliderScale = rounded
                                    onPreviewSnowfallScale(rounded)
                                },
                                onValueChangeFinished = {
                                    onCommitSnowfallScale(sliderScale)
                                },
                                valueRange = 0.5f..2.2f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_snowfall_scale_slider"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "0.5x Small",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "1.0x Normal",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "2.2x Large",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Playback & Autoplay Section
            item(key = "playback_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_playback)) {
                    // Autoplay ON/OFF Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.autoplay_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.autoplay_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.autoplayEnabled,
                            onCheckedChange = onToggleAutoplay,
                            modifier = Modifier.testTag("settings_autoplay_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Audio Quality Selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.settings_audio_quality),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AudioQuality.entries) { quality ->
                            val selected = preferences.audioQuality == quality
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectAudioQuality(quality) },
                                label = { Text(quality.label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("settings_quality_${quality.name.lowercase()}"),
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Smooth Crossfade (DJ Mix) Selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_crossfade_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_crossfade_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val crossfadeOptions = listOf(0, 2, 4, 6, 8, 12)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(crossfadeOptions) { secs ->
                            val selected = preferences.crossfadeSeconds == secs
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCrossfadeSeconds(secs) },
                                label = { Text(if (secs == 0) "Off" else "${secs}s", maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("settings_crossfade_${secs}s"),
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Gapless Playback Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AllInclusive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_gapless_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_gapless_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.gaplessPlaybackEnabled,
                            onCheckedChange = onToggleGaplessPlayback,
                            modifier = Modifier.testTag("settings_gapless_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Shake to Skip Gesture Control
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_shake_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_shake_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.shakeToSkipEnabled,
                            onCheckedChange = onToggleShakeToSkip,
                            modifier = Modifier.testTag("settings_shake_switch"),
                        )
                    }
                    if (preferences.shakeToSkipEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val levels = listOf(1 to "Gentle", 2 to "Normal", 3 to "Firm (Pocket/Gym)")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(levels) { (level, label) ->
                                FilterChip(
                                    selected = preferences.shakeSensitivity == level,
                                    onClick = { onSelectShakeSensitivity(level) },
                                    label = { Text(label, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                    modifier = Modifier.testTag("settings_shake_level_$level"),
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Equalizer & Bass Boost Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenEqualizer)
                            .padding(vertical = 8.dp)
                            .testTag("settings_equalizer_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.player_equalizer),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = if (audioEffectsState.isEnabled) {
                                    "Active • ${audioEffectsState.activePreset} • Bass ${audioEffectsState.bassBoostStrength / 10}%"
                                } else {
                                    "Off • Tap to configure 5-band EQ & speed"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Split Earbud / Neckband Dual Song Studio Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenDualEarbud)
                            .padding(vertical = 8.dp)
                            .testTag("settings_dual_earbud_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = if (dualEarbudState.isAnyPlaying) EmeraldSuccess else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.dual_earbud_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = if (dualEarbudState.isAnyPlaying) {
                                    "Active • L: ${dualEarbudState.leftDeck.track?.title ?: "Empty"} | R: ${dualEarbudState.rightDeck.track?.title ?: "Empty"}"
                                } else {
                                    stringResource(R.string.dual_earbud_subtitle)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dualEarbudState.isAnyPlaying) {
                                    EmeraldSuccess
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Bus / Train Destination Stop Alarm Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenCommuteAlarm)
                            .padding(vertical = 8.dp)
                            .testTag("settings_commute_alarm_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsBus,
                            contentDescription = null,
                            tint = if (commuteAlarmState.isActive) EmeraldSuccess else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stringResource(R.string.commute_title)} (Bus / Train)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = if (commuteAlarmState.isActive && commuteAlarmState.targetStop != null) {
                                    val dist = commuteAlarmState.currentDistanceMeters
                                        ?.let { formatCommuteDistance(it) } ?: "Locating…"
                                    "Active • ${commuteAlarmState.targetStop.name} ($dist)"
                                } else {
                                    stringResource(R.string.commute_subtitle)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (commuteAlarmState.isActive) {
                                    EmeraldSuccess
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    // Quick Shortcut to Import YouTube Music Playlist
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenYouTubePlaylistImport)
                            .padding(vertical = 8.dp)
                            .testTag("settings_import_yt_playlist_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.yt_import_dialog_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Paste a YT Music playlist link to collect & play all full songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 3. Storage & Cache Section
            item(key = "storage_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_storage)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_streaming_cache),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = formatCacheSize(cacheSizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        FilledTonalButton(
                            onClick = onClearCache,
                            modifier = Modifier.testTag("settings_clear_cache_button"),
                        ) {
                            Text(stringResource(R.string.settings_clear_cache))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_clear_cache_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 4. Security & Integrity Protection Section
            item(key = "security_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_security)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenshotMonitor,
                            contentDescription = null,
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_screen_protection_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_screen_protection_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = preferences.appWideScreenProtection,
                            onCheckedChange = onToggleAppWideScreenProtection,
                            modifier = Modifier.testTag("settings_screen_protection_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Active Runtime Protections",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    val keystoreActive = com.example.security.SecureStorageFactory.isHardwareBackedEncryptionActive
                    SecurityStatusRow(
                        label = "Keystore AES-256 Encrypted Storage",
                        status = if (keystoreActive) "Active" else "Unavailable",
                        isSafe = keystoreActive,
                    )
                    SecurityStatusRow(
                        label = "HTTPS-Only & Google/YT Cert Pinning",
                        status = "TLS 1.2+ / Pinned",
                        isSafe = true,
                    )
                    SecurityStatusRow(
                        label = "R8 Obfuscation & Backup Block",
                        status = "Hardened",
                        isSafe = true,
                    )
                    if (securityReport != null) {
                        SecurityStatusRow(
                            label = "Device Root Check",
                            status = if (securityReport.isRooted) "Root Detected" else "Clean",
                            isSafe = !securityReport.isRooted,
                        )
                        SecurityStatusRow(
                            label = "Environment Check",
                            status = if (securityReport.isEmulator) "Emulator" else "Physical Device",
                            isSafe = !securityReport.isEmulator,
                        )
                        val sigStatus = when {
                            securityReport.isTampered || securityReport.isHookOrDebuggerDetected -> "Alert"
                            securityReport.isSigningVerified && securityReport.isProductionReleaseCert -> "Verified"
                            securityReport.isSigningVerified && securityReport.isLegacyCompatibilityCert -> "Verified (Legacy Upgrade Key)"
                            securityReport.isDebugBuild -> "Debug Build"
                            else -> "Cert Pin Unconfigured"
                        }
                        val sigSafe = !securityReport.isTampered &&
                            !securityReport.isHookOrDebuggerDetected &&
                            (securityReport.isSigningVerified || securityReport.isDebugBuild)
                        SecurityStatusRow(
                            label = "APK Signature & Hook Integrity",
                            status = sigStatus,
                            isSafe = sigSafe,
                        )
                    }
                }
            }

            // 5. In-App Update Checker Section
            item(key = "updates_section") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_updates)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.img_jh_logo_1797057362162),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "JH Music v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Automatic updates enabled • Build ${BuildConfig.VERSION_CODE}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onCheckForUpdates,
                        enabled = updateState !is UpdateCheckResult.Checking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_check_updates_button"),
                    ) {
                        if (updateState is UpdateCheckResult.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Checking for updates…")
                        } else {
                            Text(stringResource(R.string.settings_check_updates))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    when (updateState) {
                        is UpdateCheckResult.Available -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "New version v${updateState.info.latestVersionName} available!",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (updateState.info.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = updateState.info.releaseNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val resolvedUrl = com.example.data.update.AppUpdateChecker
                                                .resolveOfficialDestinationUrl(updateState.info.downloadUrl)
                                                .ifBlank { com.example.data.update.AppUpdateChecker.OFFICIAL_UPDATE_URL }
                                            openUrlInBrowser(context, resolvedUrl)
                                        },
                                        modifier = Modifier.testTag("settings_download_update_button"),
                                    ) {
                                        Text(stringResource(R.string.update_download_action))
                                    }
                                }
                            }
                        }

                        is UpdateCheckResult.UpToDate -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "You're on the latest version (v${updateState.currentVersionName})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldSuccess,
                                )
                            }
                        }

                        is UpdateCheckResult.Error -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = updateState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        else -> Unit
                    }

                    if (isDeveloper) {
                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Spacer(modifier = Modifier.height(14.dp))

                        DeveloperUpdateBroadcastPanel(
                            latestCloudRelease = latestCloudRelease,
                            isPublishing = isPublishingCloudRelease,
                            onPublish = onPublishCloudRelease,
                        )
                    }
                }
            }

            item(key = "crash_diagnostics_section") {
                var lastCrashReport by remember {
                    mutableStateOf(com.example.util.CrashLogStore.readLastCrash(context))
                }
                if (!lastCrashReport.isNullOrBlank()) {
                    var copied by remember { mutableStateOf(false) }
                    SettingsSectionCard(title = "Crash Diagnostics") {
                        Text(
                            text = "A previous crash log was recorded on this device. You can copy it to share the exact cause.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = lastCrashReport.orEmpty().lines().take(8).joinToString("\n"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    com.example.security.SensitiveClipboardHelper.copySensitive(
                                        context = context,
                                        label = "JH Music Crash Log",
                                        text = lastCrashReport.orEmpty(),
                                    )
                                    copied = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_copy_crash_log_button"),
                            ) {
                                Text(if (copied) "Copied!" else "Copy Crash Log")
                            }
                            OutlinedButton(
                                onClick = {
                                    com.example.util.CrashLogStore.clearLastCrash(context)
                                    lastCrashReport = null
                                },
                                modifier = Modifier.testTag("settings_clear_crash_log_button"),
                            ) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeveloperUpdateBroadcastPanel(
    latestCloudRelease: CloudAppRelease?,
    isPublishing: Boolean,
    onPublish: (Int, String, String, String, String, String) -> Unit,
) {
    val isNewerLocalBuild = BuildConfig.VERSION_CODE > (latestCloudRelease?.latestVersionCode ?: 0)
    var versionCodeText by remember(latestCloudRelease?.latestVersionCode) {
        mutableStateOf(
            maxOf(
                BuildConfig.VERSION_CODE,
                latestCloudRelease?.latestVersionCode ?: 0,
            ).toString(),
        )
    }
    var versionNameText by remember(latestCloudRelease?.latestVersionCode, latestCloudRelease?.latestVersionName) {
        mutableStateOf(
            if (isNewerLocalBuild) {
                BuildConfig.VERSION_NAME
            } else {
                latestCloudRelease?.latestVersionName?.takeIf { it.isNotBlank() }
                    ?: BuildConfig.VERSION_NAME
            },
        )
    }
    var releaseNotesText by remember(latestCloudRelease?.latestVersionCode, latestCloudRelease?.releaseNotes) {
        mutableStateOf(
            if (isNewerLocalBuild) {
                "NEW Year Update — JH Music v${BuildConfig.VERSION_NAME}! • Brand-new New Year Celebration hero banner & festive Fireworks visual effect • Verified Ed25519 update manifest delivery across Android API 24–36+ • Seamless playback, WhatsApp-style Chat & stability improvements."
            } else {
                latestCloudRelease?.releaseNotes?.takeIf { it.isNotBlank() }
                    ?: "NEW Year Update — JH Music v${BuildConfig.VERSION_NAME}! Festive Fireworks, verified Ed25519 updates & smoother playback."
            },
        )
    }
    val defaultGitHubApkUrl =
        "https://github.com/janiruhansaga/Music.app/releases/download/v${BuildConfig.VERSION_NAME}/JH-Music-v${BuildConfig.VERSION_NAME}.apk"
    val defaultSiteUrl = com.example.data.update.AppUpdateChecker.OFFICIAL_UPDATE_URL
    var downloadUrlText by remember(latestCloudRelease?.latestVersionCode, latestCloudRelease?.downloadUrl) {
        val savedUrl = latestCloudRelease?.downloadUrl?.trim().orEmpty()
        val isRetiredDomain = savedUrl.contains("janiruhansaga.com", ignoreCase = true)
        mutableStateOf(
            if (isNewerLocalBuild || savedUrl.isBlank() || isRetiredDomain) {
                defaultSiteUrl
            } else {
                savedUrl
            },
        )
    }
    var sha256Text by remember(latestCloudRelease?.latestVersionCode, latestCloudRelease?.sha256) {
        mutableStateOf(
            if (isNewerLocalBuild) "" else latestCloudRelease?.sha256.orEmpty(),
        )
    }
    var signatureText by remember(latestCloudRelease?.latestVersionCode, latestCloudRelease?.signature) {
        mutableStateOf(
            if (isNewerLocalBuild) "" else latestCloudRelease?.signature.orEmpty(),
        )
    }

    val parsedCode = versionCodeText.trim().toIntOrNull()
    val trimmedSha256 = sha256Text.trim()
    val isSha256Valid = trimmedSha256.isEmpty() || Regex("^[a-fA-F0-9]{64}$").matches(trimmedSha256)
    val isValidForm = parsedCode != null &&
        parsedCode in 1..999_999 &&
        versionNameText.trim().isNotBlank() &&
        downloadUrlText.trim().startsWith("https://", ignoreCase = true) &&
        downloadUrlText.trim().length >= 10 &&
        isSha256Valid

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Campaign,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_dev_broadcast_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.settings_dev_broadcast_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (latestCloudRelease != null && latestCloudRelease.latestVersionName.isNotBlank()) {
                Text(
                    text = "Live broadcast: v${latestCloudRelease.latestVersionName} (Build ${latestCloudRelease.latestVersionCode})",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldSuccess,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = versionCodeText,
                    onValueChange = { versionCodeText = it.filter(Char::isDigit).take(6) },
                    label = { Text("Build Code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(0.42f)
                        .testTag("settings_dev_version_code_input"),
                )
                OutlinedTextField(
                    value = versionNameText,
                    onValueChange = { versionNameText = it.take(40) },
                    label = { Text("Version") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.58f)
                        .testTag("settings_dev_version_name_input"),
                )
            }

            OutlinedTextField(
                value = releaseNotesText,
                onValueChange = { releaseNotesText = it.take(1000) },
                label = { Text("Release Notes") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_dev_release_notes_input"),
            )

            OutlinedTextField(
                value = downloadUrlText,
                onValueChange = { downloadUrlText = it.take(500) },
                label = { Text("HTTPS Download Link") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_dev_download_url_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { downloadUrlText = defaultGitHubApkUrl },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_dev_preset_github_apk"),
                ) {
                    Text("GitHub APK", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { downloadUrlText = defaultSiteUrl },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_dev_preset_site_url"),
                ) {
                    Text("New Site", maxLines = 1)
                }
            }

            OutlinedTextField(
                value = sha256Text,
                onValueChange = { sha256Text = it.filter { ch -> ch.isLetterOrDigit() }.take(64) },
                label = { Text("APK SHA-256 (64 hex, optional)") },
                isError = !isSha256Valid,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_dev_sha256_input"),
            )

            OutlinedTextField(
                value = signatureText,
                onValueChange = { signatureText = it.take(512) },
                label = { Text("Ed25519 Signature (Base64, optional)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_dev_signature_input"),
            )

            Button(
                onClick = {
                    val code = parsedCode ?: return@Button
                    onPublish(
                        code,
                        versionNameText.trim(),
                        releaseNotesText.trim(),
                        downloadUrlText.trim(),
                        trimmedSha256.lowercase(),
                        signatureText.trim(),
                    )
                },
                enabled = isValidForm && !isPublishing,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_dev_publish_update_button"),
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_dev_broadcast_sending))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Campaign,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_dev_broadcast_button))
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        AdaptiveGlassCard(
            cornerRadius = 22.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                content()
            }
        }
    }
}

private fun formatSnowfallInterval(seconds: Int): String {
    return when {
        seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
        seconds > 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}

@Composable
private fun SecurityStatusRow(
    label: String,
    status: String,
    isSafe: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = status,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (isSafe) EmeraldSuccess else MaterialTheme.colorScheme.error,
        )
    }
}
