package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.cloud.AppPresence
import com.example.data.cloud.CloudAppRelease
import com.example.data.cloud.CloudLibraryRepository
import com.example.data.cloud.PublicPlaylist
import com.example.data.cloud.UserDeviceSession
import com.example.data.local.PlaylistWithSongs
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.update.UpdateCheckResult
import com.example.domain.model.LyricsState
import com.example.domain.model.Track
import com.example.ui.auth.getAppSigningSha1
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOutGoogle
import com.example.ui.components.AppUpdateAvailableDialog
import com.example.ui.components.AppleCollapsibleMusicDock
import com.example.ui.components.ArtistDetailOverlay
import com.example.ui.components.AudioEffectsBottomSheet
import com.example.ui.components.NewYear2027FireworksIntroOverlay
import com.example.ui.components.NewYearFireworksOverlay
import com.example.ui.components.CommuteArrivalDialog
import com.example.ui.components.CommuteMapPickerOverlay
import com.example.ui.components.CommuteStopAlarmSheet
import com.example.player.EarbudChannelSide
import com.example.ui.components.CustomLyricsEditorSheet
import com.example.ui.components.DualEarbudStudioSheet
import com.example.ui.components.VibeMixDetailSheet
import com.example.ui.components.GlassAmbientBackdrop
import com.example.ui.components.GlassNavTabItem
import com.example.ui.components.JHMusicMiniPlayer
import com.example.ui.components.JHWrappedSheet
import com.example.ui.components.LocalBottomDockClearance
import com.example.ui.components.LocalGlassUiEnabled
import com.example.ui.components.LyricsQuoteCardSheet
import com.example.ui.components.ManualLyricsSearchSheet
import com.example.ui.components.PublicPlaylistDetailOverlay
import com.example.ui.components.ReinstallDriveRestoreDialog
import com.example.story.StoryStudioViewModel
import com.example.ui.components.SleepTimerBottomSheet
import com.example.ui.components.SongFinderSheet
import com.example.ui.components.StoryStudioOverlay
import com.example.ui.components.TrackOptionsBottomSheet
import com.example.ui.components.shareTrack
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.PlaylistEditorDialog
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.YouTubeImportDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.ui.util.rememberDynamicAlbumColors
import com.example.ui.viewmodel.CloudLibraryViewModel
import com.example.ui.viewmodel.CloudUiState
import com.example.ui.viewmodel.MainViewModel
import com.example.chat.ChatLockManager
import com.example.chat.ChatNotificationMonitor
import com.example.chat.ChatRepository
import com.example.chat.ChatViewModel
import com.example.jam.GroupJamRepository
import com.example.jam.GroupJamViewModel
import com.example.jam.JamUiState
import com.example.security.AccountSessionLifecycleManager
import com.example.ui.components.GroupJamOverlay
import com.example.ui.screens.chat.ChatGoogleDriveBackupDialog
import com.example.ui.screens.chat.ChatRestoreAvailableDialog
import com.example.ui.screens.chat.ChatRoomScreen
import com.example.ui.screens.chat.GuestChatSignInPrompt
import com.example.ui.screens.chat.OneTimePhotoViewer
import com.example.ui.screens.chat.SecureChatTabContent
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object SearchRoute

@Serializable
data object LibraryRoute

@Serializable
data object ChatRoute

@Serializable
data object SettingsRoute

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

@Composable
fun JHMusicRootScreen(
    currentUser: FirebaseUser?,
    chatNotificationMonitor: ChatNotificationMonitor? = null,
    onResetGuestPromptAfterSignOut: () -> Unit = {},
    viewModel: MainViewModel = hiltViewModel(),
    storyViewModel: StoryStudioViewModel = hiltViewModel(),
) {
    val cloudViewModel: CloudLibraryViewModel? = if (currentUser != null) {
        val currentUserId = currentUser.uid
        viewModel(
            key = currentUserId,
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY]) {
                        "APPLICATION_KEY missing from CreationExtras"
                    }
                    val databaseId = app.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    CloudLibraryViewModel(CloudLibraryRepository(db), currentUserId)
                }
            },
        )
    } else {
        null
    }

    val chatViewModel: ChatViewModel? = if (currentUser != null) {
        val currentUserId = currentUser.uid
        viewModel(
            key = "chat_$currentUserId",
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY]) {
                        "APPLICATION_KEY missing from CreationExtras"
                    }
                    val databaseId = app.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    ChatViewModel(
                        appContext = app.applicationContext,
                        repository = ChatRepository(db),
                        lockManager = ChatLockManager(app.applicationContext, currentUserId),
                        currentUserId = currentUserId,
                        initialFirebaseUser = currentUser,
                        onActiveRoomChanged = { roomId ->
                            chatNotificationMonitor?.setActiveOpenRoom(roomId)
                        },
                    )
                }
            },
        )
    } else {
        null
    }

    val groupJamViewModel: GroupJamViewModel? = if (currentUser != null) {
        val currentUserId = currentUser.uid
        viewModel(
            key = "jam_$currentUserId",
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY]) {
                        "APPLICATION_KEY missing from CreationExtras"
                    }
                    val databaseId = app.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    GroupJamViewModel(
                        repository = GroupJamRepository(db),
                        playbackController = viewModel.playbackController,
                        currentUserId = currentUserId,
                        currentDisplayName = currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Host",
                        currentPhotoUrl = currentUser.photoUrl?.toString(),
                    )
                }
            },
        )
    } else {
        null
    }

    val navController = rememberNavController()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val artistState by viewModel.artistState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val beatState by viewModel.beatState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val manualLyricsResults by viewModel.manualLyricsSearchResults.collectAsStateWithLifecycle()
    val isSearchingManualLyrics by viewModel.isSearchingManualLyrics.collectAsStateWithLifecycle()
    val isSavingCustomLyrics by viewModel.isSavingCustomLyrics.collectAsStateWithLifecycle()
    val spotifyImportProgress by viewModel.spotifyImportProgress.collectAsStateWithLifecycle()
    val youtubeImportProgress by viewModel.youtubeImportProgress.collectAsStateWithLifecycle()
    val userPreferences by viewModel.userPreferences.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val audioEffectsState by viewModel.audioEffectsState.collectAsStateWithLifecycle()
    val spatialAudioState by viewModel.spatialAudioState.collectAsStateWithLifecycle()
    val commuteAlarmState by viewModel.commuteAlarmState.collectAsStateWithLifecycle()
    val commuteShareOpenEvent by viewModel.commuteAlarmManager.openSheetFromShareEvent.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val securityReport by viewModel.securityReport.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val listeningSessions by viewModel.listeningSessions.collectAsStateWithLifecycle()
    val songFinderResults by viewModel.songFinderResults.collectAsStateWithLifecycle()
    val isSearchingSongFinder by viewModel.isSearchingSongFinder.collectAsStateWithLifecycle()
    val musicDriveBackupState by viewModel.musicDriveBackupState.collectAsStateWithLifecycle()
    val dualEarbudState by viewModel.dualEarbudState.collectAsStateWithLifecycle()
    val dualPickerSearchResults by viewModel.dualPickerSearchResults.collectAsStateWithLifecycle()
    val isSearchingDualPicker by viewModel.isSearchingDualPicker.collectAsStateWithLifecycle()
    val autoVibePlaylists by viewModel.autoVibePlaylists.collectAsStateWithLifecycle()
    val enrichingVibeId by viewModel.enrichingVibeId.collectAsStateWithLifecycle()
    val storyStudioState by storyViewModel.uiState.collectAsStateWithLifecycle()
    var selectedVibeMixId by rememberSaveable { mutableStateOf<String?>(null) }

    val cloudFavoritesState = if (cloudViewModel != null) {
        cloudViewModel.cloudFavorites.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val cloudPlaylistsState = if (cloudViewModel != null) {
        cloudViewModel.cloudPlaylists.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val isCloudSyncing = if (cloudViewModel != null) {
        cloudViewModel.isSyncing.collectAsStateWithLifecycle().value
    } else {
        false
    }
    val publicPlaylists = if (cloudViewModel != null) {
        cloudViewModel.publicPlaylists.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val friendsListening = if (cloudViewModel != null) {
        cloudViewModel.friendsListening.collectAsStateWithLifecycle().value
    } else {
        emptyMap()
    }
    val liveActiveUsersCount: Int? = if (cloudViewModel != null) {
        cloudViewModel.liveActiveUsersCount.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val latestCloudRelease: CloudAppRelease? = if (cloudViewModel != null) {
        cloudViewModel.latestCloudRelease.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val linkedDevices: List<UserDeviceSession> = if (cloudViewModel != null) {
        cloudViewModel.linkedDevices.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    var currentDeviceId by remember { mutableStateOf("") }
    val currentDeviceName = remember { AppPreferencesRepository.currentDeviceDisplayName() }
    val currentDeviceOs = remember { AppPreferencesRepository.currentDeviceOsVersion() }

    LaunchedEffect(Unit) {
        currentDeviceId = viewModel.getOrCreateDeviceSessionId()
    }

    LaunchedEffect(linkedDevices.size, chatViewModel) {
        // When 2 devices are signed into the same account, keep private relay messages intact
        // so both devices receive every message cleanly without premature deletion.
        chatViewModel?.setMultiDeviceSyncActive(linkedDevices.size >= 2)
    }

    val isPublishingCloudRelease = if (cloudViewModel != null) {
        cloudViewModel.isPublishingRelease.collectAsStateWithLifecycle().value
    } else {
        false
    }
    val isDeveloperUser = currentUser?.email.equals(CloudAppRelease.DEVELOPER_EMAIL, ignoreCase = true)

    LaunchedEffect(latestCloudRelease) {
        viewModel.onCloudReleaseReceived(latestCloudRelease)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppInForeground by remember { mutableStateOf(true) }

    // Real-time Multi-Device Session & App Presence heartbeat + foreground/background power management
    DisposableEffect(lifecycleOwner, currentUser?.uid, cloudViewModel, currentDeviceId) {
        val cvm = cloudViewModel
        val devId = currentDeviceId.takeIf { it.isNotBlank() }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isAppInForeground = true
                    if (currentUser != null) {
                        cvm?.setAppPresenceActive(
                            active = true,
                            deviceId = devId,
                            deviceName = currentDeviceName,
                            osVersion = currentDeviceOs,
                        )
                    }
                    viewModel.maybeRunScheduledAutoBackup()
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    chatViewModel?.onAppBackgrounded()
                    if (currentUser != null) {
                        cvm?.setAppPresenceActive(
                            active = false,
                            deviceId = devId,
                            deviceName = currentDeviceName,
                            osVersion = currentDeviceOs,
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            isAppInForeground = true
            if (currentUser != null) {
                cvm?.setAppPresenceActive(
                    active = true,
                    deviceId = devId,
                    deviceName = currentDeviceName,
                    osVersion = currentDeviceOs,
                )
            }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(currentUser?.uid, cloudViewModel, isAppInForeground, currentDeviceId) {
        val cvm = cloudViewModel ?: return@LaunchedEffect
        if (currentUser == null || !isAppInForeground) return@LaunchedEffect
        val devId = currentDeviceId.takeIf { it.isNotBlank() }
        while (true) {
            delay(AppPresence.HEARTBEAT_INTERVAL_MS)
            cvm.setAppPresenceActive(
                active = true,
                deviceId = devId,
                deviceName = currentDeviceName,
                osVersion = currentDeviceOs,
            )
        }
    }

    val cloudFavoritesCount = (cloudFavoritesState as? CloudUiState.Success)?.data?.size ?: 0
    val cloudPlaylistsCount = (cloudPlaylistsState as? CloudUiState.Success)?.data?.size ?: 0

    val snackbarHostState = remember { SnackbarHostState() }
    var showNewYear2027Intro by rememberSaveable { mutableStateOf(true) }
    var snowPreviewTrigger by remember { mutableIntStateOf(0) }
    var liveSnowfallScale by remember(userPreferences.snowfallScale) {
        mutableFloatStateOf(userPreferences.snowfallScale)
    }
    val coroutineScope = rememberCoroutineScope()
    var isPlayerExpanded by remember { mutableStateOf(false) }
    var selectedPublicPlaylist by remember { mutableStateOf<PublicPlaylist?>(null) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showCommuteAlarmSheet by remember { mutableStateOf(false) }
    var showCommuteMapPicker by remember { mutableStateOf(false) }
    var showManualLyricsSearchSheet by remember { mutableStateOf(false) }
    var showCustomLyricsEditorSheet by remember { mutableStateOf(false) }
    var showWrappedSheet by remember { mutableStateOf(false) }
    var showLyricsQuoteCardSheet by remember { mutableStateOf(false) }
    var showSongFinderSheet by remember { mutableStateOf(false) }
    var showDualEarbudSheet by remember { mutableStateOf(false) }
    var showGroupJamOverlay by remember { mutableStateOf(false) }

    LaunchedEffect(commuteShareOpenEvent) {
        if (commuteShareOpenEvent > 0L) {
            showCommuteMapPicker = false
            showCommuteAlarmSheet = true
            viewModel.commuteAlarmManager.consumeOpenSheetFromShareEvent()
        }
    }
    var showYouTubeImportDialog by remember { mutableStateOf(false) }
    var showUpdatePopupManual by remember { mutableStateOf(false) }
    var showSettingsChatBackupDialog by remember { mutableStateOf(false) }
    var optionsTrack by remember { mutableStateOf<Track?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var showQuickCreatePlaylist by remember { mutableStateOf(false) }
    var isSigningInFromSettings by remember { mutableStateOf(false) }
    var settingsAuthError by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Media playback continues regardless of notification permission */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val musicDriveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onMusicDriveConsentResult(result.data)
    }

    LaunchedEffect(musicDriveBackupState.pendingConsentIntent) {
        val pending = musicDriveBackupState.pendingConsentIntent ?: return@LaunchedEffect
        viewModel.onMusicDriveConsentLaunched()
        runCatching {
            musicDriveConsentLauncher.launch(
                IntentSenderRequest.Builder(pending.intentSender).build(),
            )
        }.onFailure {
            viewModel.onMusicDriveConsentResult(null)
        }
    }

    LaunchedEffect(currentUser?.uid) {
        viewModel.bindGoogleUserForDriveBackup(currentUser?.uid)
        if (currentUser != null && cloudViewModel != null) {
            cloudViewModel.syncProfile(currentUser)
        }
    }

    // Automatically restore cloud favorites into local Room library on sign-in
    LaunchedEffect(cloudFavoritesState) {
        val synced = (cloudFavoritesState as? CloudUiState.Success)?.data
        if (!synced.isNullOrEmpty()) {
            viewModel.restoreCloudFavorites(synced.map { it.toDomainTrack() })
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val chatUiState = if (chatViewModel != null) {
        chatViewModel.uiState.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val chatDriveBackupState = if (chatViewModel != null) {
        chatViewModel.driveBackupState.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val currentChatUser = if (chatViewModel != null) {
        chatViewModel.currentChatUser.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val groupJamState = if (groupJamViewModel != null) {
        groupJamViewModel.uiState.collectAsStateWithLifecycle().value
    } else {
        JamUiState()
    }
    LaunchedEffect(currentChatUser?.effectiveName, currentUser?.displayName, currentUser?.photoUrl, groupJamViewModel) {
        groupJamViewModel?.updateUserProfileMeta(
            displayName = currentChatUser?.effectiveName ?: currentUser?.displayName,
            photoUrl = currentChatUser?.photoUrl ?: currentUser?.photoUrl?.toString(),
        )
    }
    val chatFriendships = if (chatViewModel != null) {
        chatViewModel.friendships.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val chatRooms = if (chatViewModel != null) {
        chatViewModel.chatRooms.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val chatPublicCommunities = if (chatViewModel != null) {
        chatViewModel.publicCommunities.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val chatMessages = if (chatViewModel != null) {
        chatViewModel.activeMessages.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val pendingChatNotifRoomId = if (chatNotificationMonitor != null) {
        chatNotificationMonitor.pendingOpenRoomId.collectAsStateWithLifecycle().value
    } else {
        null
    }

    LaunchedEffect(pendingChatNotifRoomId, chatUiState?.isUnlocked, chatRooms.size) {
        if (!pendingChatNotifRoomId.isNullOrBlank()) {
            navController.navigate(ChatRoute) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            if (chatViewModel != null && chatUiState?.isUnlocked == true) {
                chatViewModel.openRoomByIdIfAvailable(pendingChatNotifRoomId)
                chatNotificationMonitor?.consumePendingOpenRoom()
            }
        }
    }

    LaunchedEffect(chatUiState?.statusMessage) {
        chatUiState?.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            chatViewModel?.clearStatusMessage()
        }
    }

    // Real-time Friends-Only Live Listening Presence Sync (updates on play/pause/track/friends/privacy change + 8-min heartbeat)
    val acceptedFriendUids = remember(chatFriendships, currentUser?.uid) {
        val uid = currentUser?.uid.orEmpty()
        if (uid.isBlank()) {
            emptyList()
        } else {
            chatFriendships.map { it.friendUid(uid) }.distinct().sorted()
        }
    }
    LaunchedEffect(
        currentUser?.uid,
        playbackState.isPlaying,
        playbackState.currentTrack?.id,
        playbackState.currentTrack?.title,
        acceptedFriendUids,
        userPreferences.shareListeningActivity,
        currentChatUser?.effectiveName,
    ) {
        val user = currentUser ?: return@LaunchedEffect
        val cvm = cloudViewModel ?: return@LaunchedEffect
        val displayNameOverride = currentChatUser?.effectiveName?.takeIf { it.isNotBlank() }
        val activeTrack = playbackState.currentTrack
        val isActivelyPlaying = playbackState.isPlaying && activeTrack != null

        cvm.updateListeningPresence(
            user = user,
            displayNameOverride = displayNameOverride,
            listening = isActivelyPlaying,
            track = activeTrack,
            friendUids = acceptedFriendUids,
            shareEnabled = userPreferences.shareListeningActivity,
        )

        // Keep timestamp fresh every 8 minutes while actively playing so friends never see stale presence
        if (isActivelyPlaying && userPreferences.shareListeningActivity) {
            while (true) {
                delay(8 * 60_000L)
                cvm.updateListeningPresence(
                    user = user,
                    displayNameOverride = displayNameOverride,
                    listening = true,
                    track = activeTrack,
                    friendUids = acceptedFriendUids,
                    shareEnabled = true,
                )
            }
        }
    }

    // Keep local Public Playlists synced to Firestore ONLY for the account that owns them
    // (never auto-republish another account's local Room playlists when switching Google accounts).
    val lastSyncedPublicSignatures = remember(currentUser?.uid) { mutableMapOf<Long, String>() }
    var baselineSeededForUid by remember(currentUser?.uid) { mutableStateOf(false) }
    LaunchedEffect(currentUser?.uid, libraryState.playlists, currentChatUser?.effectiveName) {
        val user = currentUser ?: return@LaunchedEffect
        val cvm = cloudViewModel ?: return@LaunchedEffect
        val displayNameOverride = currentChatUser?.effectiveName?.takeIf { it.isNotBlank() }
        val ownerPrefs = context.getSharedPreferences("jh_account_isolation_meta", android.content.Context.MODE_PRIVATE)
        val previousOwnerUid = ownerPrefs.getString("last_public_playlist_owner_uid", null)
        val isAccountSwitch = !previousOwnerUid.isNullOrBlank() && previousOwnerUid != user.uid

        if (isAccountSwitch && !baselineSeededForUid) {
            // Seed baseline without auto-publishing prior account's local playlists
            libraryState.playlists.forEach { entry ->
                if (entry.playlist.isPublic) {
                    val signature = buildString {
                        append(displayNameOverride.orEmpty())
                        append('|')
                        append(entry.playlist.name)
                        append('|')
                        append(entry.playlist.description)
                        append('|')
                        append(entry.playlist.coverUrl.orEmpty())
                        append('|')
                        append(entry.songs.joinToString(",") { it.id })
                    }
                    lastSyncedPublicSignatures[entry.playlist.playlistId] = signature
                }
            }
            baselineSeededForUid = true
            ownerPrefs.edit().putString("last_public_playlist_owner_uid", user.uid).apply()
            return@LaunchedEffect
        }
        if (previousOwnerUid.isNullOrBlank()) {
            ownerPrefs.edit().putString("last_public_playlist_owner_uid", user.uid).apply()
        }
        baselineSeededForUid = true

        libraryState.playlists.forEach { entry ->
            val pid = entry.playlist.playlistId
            if (entry.playlist.isPublic) {
                val signature = buildString {
                    append(displayNameOverride.orEmpty())
                    append('|')
                    append(entry.playlist.name)
                    append('|')
                    append(entry.playlist.description)
                    append('|')
                    append(entry.playlist.coverUrl.orEmpty())
                    append('|')
                    append(entry.songs.joinToString(",") { it.id })
                }
                if (lastSyncedPublicSignatures[pid] != signature) {
                    lastSyncedPublicSignatures[pid] = signature
                    cvm.syncPublicPlaylist(
                        user = user,
                        displayNameOverride = displayNameOverride,
                        playlistWithSongs = entry,
                    )
                }
            } else {
                lastSyncedPublicSignatures.remove(pid)
            }
        }
    }

    val paletteColors = rememberDynamicAlbumColors(playbackState.currentTrack?.thumbnailUrl)
    val glassEnabled = userPreferences.glassUiEnabled

    val destinations = remember {
        listOf(
            TopLevelDestination(HomeRoute, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
            TopLevelDestination(SearchRoute, R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "nav_search"),
            TopLevelDestination(LibraryRoute, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_library"),
            TopLevelDestination(ChatRoute, R.string.nav_chat, Icons.Rounded.Forum, Icons.Outlined.Forum, "nav_chat"),
            TopLevelDestination(SettingsRoute, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"),
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    var isDockCollapsed by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current

    LaunchedEffect(currentDestination?.route) {
        isDockCollapsed = false
    }

    val dockScrollConnection = remember(density) {
        val collapseThresholdPx = with(density) { 28.dp.toPx() }
        val expandThresholdPx = with(density) { 22.dp.toPx() }
        var accumulatedDy = 0f

        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val dy = consumed.y
                if (dy < -1f) {
                    if (accumulatedDy > 0f) accumulatedDy = 0f
                    accumulatedDy += dy
                    if (accumulatedDy <= -collapseThresholdPx) {
                        if (!isDockCollapsed) isDockCollapsed = true
                        accumulatedDy = 0f
                    }
                } else if (dy > 1f) {
                    if (accumulatedDy < 0f) accumulatedDy = 0f
                    accumulatedDy += dy
                    if (accumulatedDy >= expandThresholdPx) {
                        if (isDockCollapsed) isDockCollapsed = false
                        accumulatedDy = 0f
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                accumulatedDy = 0f
                return Velocity.Zero
            }
        }
    }

    fun navigateTopLevel(route: Any) {
        isDockCollapsed = false
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    CompositionLocalProvider(
        LocalGlassUiEnabled provides glassEnabled,
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp
            val bottomDockClearance = when {
                !useNavRail && playbackState.currentTrack != null -> 152.dp + navBarBottomInset
                !useNavRail -> 88.dp + navBarBottomInset
                playbackState.currentTrack != null -> 92.dp
                else -> 0.dp
            }

            CompositionLocalProvider(
                LocalBottomDockClearance provides bottomDockClearance,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                // Ambient Apple iOS Liquid Glass Mesh Background (only rendered when Glass UI is ON)
                GlassAmbientBackdrop(
                    paletteColors = paletteColors,
                    enabled = glassEnabled,
                    colorPalette = userPreferences.colorPalette,
                )

                Scaffold(
                    containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = if (!useNavRail) {
                                Modifier
                                    .navigationBarsPadding()
                                    .padding(
                                        bottom = if (playbackState.currentTrack != null && !isDockCollapsed) {
                                            142.dp
                                        } else {
                                            76.dp
                                        },
                                    )
                            } else {
                                Modifier
                            },
                        )
                    },
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        if (useNavRail) {
                            NavigationRail(
                                containerColor = if (glassEnabled) {
                                    Color(0xFF101322).copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                            ) {
                                Spacer(modifier = Modifier.height(24.dp))
                                destinations.forEach { dest ->
                                    val selected = currentDestination?.hasRoute(dest.route::class) == true
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTopLevel(dest.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = stringResource(dest.labelRes),
                                            )
                                        },
                                        label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                        modifier = Modifier.testTag(dest.tag),
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .then(
                                    if (!useNavRail) {
                                        Modifier.nestedScroll(dockScrollConnection)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = HomeRoute,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                composable<HomeRoute> {
                                    HomeScreen(
                                        homeState = homeState,
                                        recentHistory = libraryState.history,
                                        currentUserId = currentUser?.uid,
                                        friendships = chatFriendships,
                                        friendsListening = friendsListening,
                                        publicPlaylists = publicPlaylists,
                                        currentPlayingId = playbackState.currentTrack?.id,
                                        favoriteIds = libraryState.favoriteIds,
                                        downloadedIds = libraryState.downloadedIds,
                                        updateState = updateState,
                                        commuteAlarmState = commuteAlarmState,
                                        onRefresh = viewModel::loadHomeRecommendations,
                                        onOpenSearch = { navigateTopLevel(SearchRoute) },
                                        onOpenSettings = { navigateTopLevel(SettingsRoute) },
                                        onOpenCommuteAlarm = { showCommuteAlarmSheet = true },
                                        onOpenUpdateBanner = { showUpdatePopupManual = true },
                                        onSelectMood = viewModel::selectHomeMood,
                                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                                        onTrackMoreClick = { optionsTrack = it },
                                        onPlayFriendSong = { presence ->
                                            viewModel.playFriendListeningTrack(presence)
                                        },
                                        onOpenFriendChat = { friendship ->
                                            navigateTopLevel(ChatRoute)
                                            if (chatUiState?.isUnlocked == true) {
                                                chatViewModel?.startDirectChatWithFriend(friendship)
                                            }
                                        },
                                        onOpenPublicPlaylist = { selectedPublicPlaylist = it },
                                        onOpenWrapped = { showWrappedSheet = true },
                                        onOpenSongFinder = {
                                            viewModel.clearSongFinderResults()
                                            showSongFinderSheet = true
                                        },
                                        isDualEarbudPlaying = dualEarbudState.isAnyPlaying,
                                        onOpenDualEarbud = { showDualEarbudSheet = true },
                                        activeJamSession = groupJamState.activeSession,
                                        availableFriendJamsCount = groupJamState.availableFriendJams.size,
                                        onOpenGroupJam = { showGroupJamOverlay = true },
                                        liveActiveUsersCount = liveActiveUsersCount,
                                        autoVibePlaylists = autoVibePlaylists,
                                        onOpenVibeMix = { vibeMix -> selectedVibeMixId = vibeMix.id },
                                        onPlayVibeMix = { vibeMix -> viewModel.playVibeMix(vibeMix, shuffle = false) },
                                        onOpenIsrcFinder = {
                                            storyViewModel.openIsrcFinder(
                                                currentTrack = playbackState.currentTrack,
                                                existingLyrics = lyricsState,
                                                positionMs = playbackState.positionMs,
                                            )
                                        },
                                    )
                                }

                                composable<SearchRoute> {
                                    SearchScreen(
                                        searchState = searchState,
                                        searchHistory = searchHistory,
                                        currentPlayingId = playbackState.currentTrack?.id,
                                        favoriteIds = libraryState.favoriteIds,
                                        downloadedIds = libraryState.downloadedIds,
                                        onQueryChange = viewModel::onSearchQueryChanged,
                                        onFilterSelected = viewModel::onSearchFilterSelected,
                                        onSubmitSearch = viewModel::submitSearchImmediately,
                                        onSelectSuggestionOrHistory = viewModel::selectSearchSuggestionOrHistory,
                                        onDeleteHistoryItem = viewModel::deleteSearchHistoryItem,
                                        onClearHistory = viewModel::clearSearchHistory,
                                        onArtistClick = viewModel::openArtist,
                                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                                        onTrackMoreClick = { optionsTrack = it },
                                        onOpenSongFinder = {
                                            viewModel.clearSongFinderResults()
                                            showSongFinderSheet = true
                                        },
                                    )
                                }

                                composable<LibraryRoute> {
                                    LibraryScreen(
                                        libraryState = libraryState,
                                        publicPlaylists = publicPlaylists,
                                        isSignedIn = currentUser != null,
                                        currentPlayingId = playbackState.currentTrack?.id,
                                        spotifyImportProgress = spotifyImportProgress,
                                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                                        onTrackMoreClick = { optionsTrack = it },
                                        onPlayQueue = viewModel::playQueue,
                                        onCreatePlaylist = { name, desc, isPublic ->
                                            val allowPublic = isPublic && currentUser != null
                                            viewModel.createPlaylist(name, desc, allowPublic) { created ->
                                                if (allowPublic && currentUser != null) {
                                                    cloudViewModel?.syncPublicPlaylist(
                                                        user = currentUser,
                                                        displayNameOverride = currentChatUser?.effectiveName,
                                                        playlistWithSongs = created,
                                                    )
                                                }
                                            }
                                        },
                                        onRenamePlaylist = { playlistId, name, desc, isPublic ->
                                            val allowPublic = isPublic && currentUser != null
                                            viewModel.renamePlaylist(playlistId, name, desc, allowPublic) { updated ->
                                                if (currentUser != null) {
                                                    cloudViewModel?.syncPublicPlaylist(
                                                        user = currentUser,
                                                        displayNameOverride = currentChatUser?.effectiveName,
                                                        playlistWithSongs = updated,
                                                    )
                                                }
                                            }
                                        },
                                        onTogglePlaylistPublic = { playlistId, nextPublic ->
                                            val user = currentUser
                                            if (user == null) {
                                                viewModel.showUserMessage("Sign in with Google to publish playlists publicly")
                                            } else {
                                                viewModel.setPlaylistPublic(playlistId, nextPublic) { updated ->
                                                    cloudViewModel?.syncPublicPlaylist(
                                                        user = user,
                                                        displayNameOverride = currentChatUser?.effectiveName,
                                                        playlistWithSongs = updated,
                                                    )
                                                }
                                            }
                                        },
                                        onOpenPublicPlaylist = { selectedPublicPlaylist = it },
                                        onDeletePlaylist = { playlistId ->
                                            viewModel.deletePlaylist(playlistId)
                                            cloudViewModel?.syncPlaylistDeleted(playlistId)
                                        },
                                        onRemoveFromPlaylist = viewModel::removeTrackFromPlaylist,
                                        onScanLocalAudio = viewModel::scanLocalAudio,
                                        onClearHistory = viewModel::clearHistory,
                                        onStartSpotifyImport = viewModel::startSpotifyImport,
                                        onDismissSpotifyImport = viewModel::dismissSpotifyImport,
                                        onOpenYouTubeImport = { showYouTubeImportDialog = true },
                                        onOpenArtistOnline = viewModel::openArtist,
                                        onOpenWrapped = { showWrappedSheet = true },
                                    )
                                }

                                composable<ChatRoute> {
                                    if (chatViewModel != null) {
                                        SecureChatTabContent(
                                            chatViewModel = chatViewModel,
                                            friendsListening = friendsListening,
                                            shareListeningActivity = userPreferences.shareListeningActivity,
                                            onToggleShareListeningActivity = viewModel::setShareListeningActivity,
                                            onPlayFriendSong = { presence ->
                                                viewModel.playFriendListeningTrack(presence)
                                            },
                                        )
                                    } else {
                                        GuestChatSignInPrompt(
                                            isSigningIn = isSigningInFromSettings,
                                            errorMessage = settingsAuthError,
                                            onSignInWithGoogle = {
                                                if (!isSigningInFromSettings) {
                                                    isSigningInFromSettings = true
                                                    settingsAuthError = null
                                                    onGoogleSignInClicked(
                                                        context = context,
                                                        credentialManager = credentialManager,
                                                        onAuthSuccess = {
                                                            isSigningInFromSettings = false
                                                            settingsAuthError = null
                                                            viewModel.showUserMessage("Signed in with Google")
                                                        },
                                                        onAuthError = { msg ->
                                                            isSigningInFromSettings = false
                                                            settingsAuthError = msg
                                                        },
                                                        onAuthCancelled = { reason ->
                                                            isSigningInFromSettings = false
                                                            if (!reason.isNullOrBlank() &&
                                                                !reason.contains("cancel", ignoreCase = true)
                                                            ) {
                                                                settingsAuthError = reason
                                                            }
                                                        },
                                                        scope = coroutineScope,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }

                                composable<SettingsRoute> {
                                    SettingsScreen(
                                        preferences = userPreferences,
                                        audioEffectsState = audioEffectsState,
                                        commuteAlarmState = commuteAlarmState,
                                        cacheSizeBytes = cacheSizeBytes,
                                        updateState = updateState,
                                        isSignedIn = currentUser != null,
                                        userDisplayName = currentUser?.displayName,
                                        userEmail = currentUser?.email,
                                        userPhotoUrl = currentUser?.photoUrl?.toString(),
                                        cloudFavoritesCount = cloudFavoritesCount,
                                        cloudPlaylistsCount = cloudPlaylistsCount,
                                        isCloudSyncing = isCloudSyncing,
                                        isSigningInWithGoogle = isSigningInFromSettings,
                                        googleSignInError = settingsAuthError,
                                        onSignInWithGoogle = {
                                            if (!isSigningInFromSettings) {
                                                isSigningInFromSettings = true
                                                settingsAuthError = null
                                                onGoogleSignInClicked(
                                                    context = context,
                                                    credentialManager = credentialManager,
                                                    onAuthSuccess = {
                                                        isSigningInFromSettings = false
                                                        settingsAuthError = null
                                                        viewModel.showUserMessage("Signed in with Google")
                                                    },
                                                    onAuthError = { msg ->
                                                        isSigningInFromSettings = false
                                                        settingsAuthError = msg
                                                    },
                                                    onAuthCancelled = { reason ->
                                                        isSigningInFromSettings = false
                                                        if (!reason.isNullOrBlank() &&
                                                            !reason.contains("cancel", ignoreCase = true)
                                                        ) {
                                                            val sha1 = getAppSigningSha1(context)
                                                            settingsAuthError = if (sha1 != null) {
                                                                "$reason\n\nApp SHA-1: $sha1"
                                                            } else {
                                                                reason
                                                            }
                                                        }
                                                    },
                                                    scope = coroutineScope,
                                                )
                                            }
                                        },
                                        onBackupCloudNow = {
                                            cloudViewModel?.backupLibraryNow(
                                                favorites = libraryState.favorites,
                                                playlists = libraryState.playlists,
                                                onComplete = viewModel::showUserMessage,
                                            )
                                        },
                                        onSignOut = {
                                            onResetGuestPromptAfterSignOut()
                                            coroutineScope.launch {
                                                groupJamViewModel?.leaveActiveJamBeforeSignOut()
                                                cloudViewModel?.markAppPresenceInactiveBeforeSignOut(
                                                    currentDeviceId = currentDeviceId.takeIf { it.isNotBlank() },
                                                )
                                                AccountSessionLifecycleManager.performSignOutTeardown(
                                                    appContext = context.applicationContext,
                                                    chatViewModel = chatViewModel,
                                                    chatNotificationMonitor = chatNotificationMonitor,
                                                )
                                                signOutGoogle(
                                                    credentialManager = credentialManager,
                                                    scope = coroutineScope,
                                                )
                                            }
                                        },
                                        linkedDevices = linkedDevices,
                                        currentDeviceId = currentDeviceId,
                                        onRemoveLinkedDevice = { targetDeviceId ->
                                            cloudViewModel?.removeLinkedDevice(
                                                deviceId = targetDeviceId,
                                                onComplete = viewModel::showUserMessage,
                                            )
                                        },
                                        onToggleAutoplay = viewModel::setAutoplayEnabled,
                                        onToggleGlassUi = viewModel::setGlassUiEnabled,
                                        onSelectColorPalette = viewModel::setColorPalette,
                                        liveActiveUsersCount = liveActiveUsersCount,
                                        onToggleSnowfall = { enabled ->
                                            viewModel.setSnowfallEnabled(enabled)
                                            if (enabled) snowPreviewTrigger++
                                        },
                                        onSelectSnowfallMode = { mode ->
                                            viewModel.setSnowfallMode(mode)
                                            snowPreviewTrigger++
                                        },
                                        onSelectSnowfallIntervalSeconds = { secs ->
                                            viewModel.setSnowfallIntervalSeconds(secs)
                                            snowPreviewTrigger++
                                        },
                                        onPreviewSnowfallScale = { scale ->
                                            liveSnowfallScale = scale
                                        },
                                        onCommitSnowfallScale = { scale ->
                                            liveSnowfallScale = scale
                                            viewModel.setSnowfallScale(scale)
                                        },
                                        securityReport = securityReport,
                                        onToggleAppWideScreenProtection = viewModel::setAppWideScreenProtection,
                                        onSelectAudioQuality = viewModel::setAudioQuality,
                                        onSelectCrossfadeSeconds = viewModel::setCrossfadeSeconds,
                                        onToggleGaplessPlayback = viewModel::setGaplessPlaybackEnabled,
                                        onToggleShakeToSkip = viewModel::setShakeToSkipEnabled,
                                        onSelectShakeSensitivity = viewModel::setShakeSensitivity,
                                        onOpenEqualizer = { showEqualizerSheet = true },
                                        onOpenCommuteAlarm = { showCommuteAlarmSheet = true },
                                        dualEarbudState = dualEarbudState,
                                        onOpenDualEarbud = { showDualEarbudSheet = true },
                                        onOpenYouTubePlaylistImport = { showYouTubeImportDialog = true },
                                        onRefreshCacheSize = viewModel::refreshCacheSize,
                                        onClearCache = viewModel::clearAudioCache,
                                        onCheckForUpdates = {
                                            coroutineScope.launch {
                                                val freshCloud = cloudViewModel?.fetchLatestCloudReleaseOnce()
                                                    ?: latestCloudRelease
                                                viewModel.checkForUpdatesNow(freshCloud)
                                            }
                                        },
                                        isDeveloper = isDeveloperUser,
                                        latestCloudRelease = latestCloudRelease,
                                        isPublishingCloudRelease = isPublishingCloudRelease,
                                        onPublishCloudRelease = { versionCode, versionName, releaseNotes, downloadUrl, sha256, signature ->
                                            cloudViewModel?.publishAppRelease(
                                                versionCode = versionCode,
                                                versionName = versionName,
                                                releaseNotes = releaseNotes,
                                                downloadUrl = downloadUrl,
                                                sha256 = sha256,
                                                signature = signature,
                                            ) { result ->
                                                result.onSuccess {
                                                    viewModel.showMessage(
                                                        "NEW Year Update popup v$versionName sent live to all JH Music users!",
                                                    )
                                                }.onFailure { err ->
                                                    viewModel.showMessage(
                                                        err.message ?: "Failed to broadcast update popup.",
                                                    )
                                                }
                                            }
                                        },
                                        musicDriveBackupState = musicDriveBackupState,
                                        onConnectMusicDrive = viewModel::connectMusicDriveBackup,
                                        onBackupMusicDriveNow = viewModel::backupMusicToDriveNow,
                                        onRestoreMusicDriveNow = viewModel::restoreMusicFromDriveNow,
                                        onDeleteMusicDriveBackup = viewModel::deleteMusicDriveBackup,
                                        onSelectDriveBackupFrequency = viewModel::setDriveBackupFrequency,
                                        onToggleDriveBackupWifiOnly = viewModel::setDriveBackupWifiOnly,
                                        onToggleDriveIncludeSearchHistory = viewModel::setDriveIncludeSearchHistory,
                                        onToggleDriveIncludePlaylistsAndFavorites = viewModel::setDriveIncludePlaylistsAndFavorites,
                                        chatBackupLastEpochMs = chatDriveBackupState?.config?.lastBackupEpochMs ?: 0L,
                                        chatBackupMessageCount = chatDriveBackupState?.config?.lastBackupMessageCount ?: 0,
                                        chatBackupEncrypted = chatDriveBackupState?.config?.lastBackupEncrypted ?: false,
                                        chatLocalArchivedCount = chatDriveBackupState?.localArchivedMessageCount ?: 0,
                                        onOpenChatBackupRestore = {
                                            chatViewModel?.clearDriveFeedback()
                                            showSettingsChatBackupDialog = true
                                        },
                                    )
                                }
                            }

                            // Phone/Compact Apple iOS-style collapsible bottom dock + inline mini player
                            if (!useNavRail) {
                                AppleCollapsibleMusicDock(
                                    items = destinations.map { dest ->
                                        GlassNavTabItem(
                                            label = stringResource(dest.labelRes),
                                            selectedIcon = dest.selectedIcon,
                                            unselectedIcon = dest.unselectedIcon,
                                            selected = currentDestination?.hasRoute(dest.route::class) == true,
                                            tag = dest.tag,
                                            onClick = { navigateTopLevel(dest.route) },
                                        )
                                    },
                                    playbackState = playbackState,
                                    beatState = beatState,
                                    paletteColors = paletteColors,
                                    collapsed = isDockCollapsed,
                                    onExpandDock = { isDockCollapsed = false },
                                    onExpandPlayer = { isPlayerExpanded = true },
                                    onTogglePlayPause = viewModel.playbackController::togglePlayPause,
                                    onSkipNext = viewModel.playbackController::skipNext,
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }

                            // Tablet/Expanded Mini-Player pinned cleanly at bottom
                            if (useNavRail && playbackState.currentTrack != null) {
                                JHMusicMiniPlayer(
                                    playbackState = playbackState,
                                    beatState = beatState,
                                    paletteColors = paletteColors,
                                    onExpand = { isPlayerExpanded = true },
                                    onTogglePlayPause = viewModel.playbackController::togglePlayPause,
                                    onSkipNext = viewModel.playbackController::skipNext,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 16.dp),
                                )
                            }
                        }
                    }
                }

                // Clear any lingering TextField focus/cursor handle popup whenever an overlay opens or tab changes
                val rootFocusManager = LocalFocusManager.current
                val rootKeyboardController = LocalSoftwareKeyboardController.current
                LaunchedEffect(currentDestination?.route) {
                    rootFocusManager.clearFocus(force = true)
                    rootKeyboardController?.hide()
                }
                LaunchedEffect(
                    isPlayerExpanded,
                    artistState.isOpen,
                    showGroupJamOverlay,
                    showSongFinderSheet,
                    showCommuteAlarmSheet,
                ) {
                    if (isPlayerExpanded ||
                        artistState.isOpen ||
                        showGroupJamOverlay ||
                        showSongFinderSheet ||
                        showCommuteAlarmSheet
                    ) {
                        rootFocusManager.clearFocus(force = true)
                        rootKeyboardController?.hide()
                    }
                }

                // Full-screen Now Playing Overlay with Dynamic Palette Gradient & Synced Lyrics
                AnimatedVisibility(
                    visible = isPlayerExpanded && playbackState.currentTrack != null,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                ) {
                    val activeTrackId = playbackState.currentTrack?.id
                    NowPlayingSheet(
                        playbackState = playbackState,
                        beatState = beatState,
                        spatialAudioState = spatialAudioState,
                        lyricsState = lyricsState,
                        commuteAlarmState = commuteAlarmState,
                        paletteColors = paletteColors,
                        isFavorite = activeTrackId != null && libraryState.favoriteIds.contains(activeTrackId),
                        isDownloaded = activeTrackId != null && libraryState.downloadedIds.contains(activeTrackId),
                        onCollapse = { isPlayerExpanded = false },
                        onTogglePlayPause = viewModel.playbackController::togglePlayPause,
                        onSeekTo = viewModel.playbackController::seekTo,
                        onSkipNext = viewModel.playbackController::skipNext,
                        onSkipPrevious = viewModel.playbackController::skipPrevious,
                        onToggleShuffle = viewModel.playbackController::toggleShuffle,
                        onCycleRepeat = viewModel.playbackController::cycleRepeatMode,
                        onToggleFavorite = { track ->
                            viewModel.toggleFavorite(track) { isNowFav ->
                                cloudViewModel?.syncFavoriteChanged(track, isNowFav)
                            }
                        },
                        onToggleDownload = viewModel::toggleDownload,
                        onAddToPlaylist = { addToPlaylistTrack = it },
                        onPlayQueueIndex = viewModel.playbackController::playQueueIndex,
                        onMoveQueueItem = viewModel.playbackController::moveQueueItem,
                        onRemoveQueueItem = viewModel.playbackController::removeQueueItem,
                        onImportLocalLrc = viewModel::importLocalLrc,
                        onOpenManualLyricsSearch = {
                            viewModel.clearManualLyricsResults()
                            showManualLyricsSearchSheet = true
                        },
                        onOpenCustomLyricsEditor = {
                            showCustomLyricsEditorSheet = true
                        },
                        onOpenLyricsQuoteCard = {
                            showLyricsQuoteCardSheet = true
                        },
                        onOpenSleepTimer = { showSleepTimerSheet = true },
                        onOpenEqualizer = { showEqualizerSheet = true },
                        onToggleSlowedReverb = viewModel::toggleSlowedReverb,
                        onToggleAudio8d = viewModel::toggleAudio8d,
                        onOpenCommuteAlarm = { showCommuteAlarmSheet = true },
                        onShareTrack = { shareTrack(context, it) },
                        onArtistClick = { track ->
                            isPlayerExpanded = false
                            viewModel.openArtistByName(track.artist, track.thumbnailUrl)
                        },
                        onToggleAutoplay = viewModel::setAutoplayEnabled,
                        onRefreshAutoplay = viewModel::refreshAutoplayQueue,
                        isGroupJamActive = groupJamState.activeSession != null,
                        onOpenGroupJam = {
                            isPlayerExpanded = false
                            showGroupJamOverlay = true
                        },
                        onOpenStoryStudio = { track ->
                            storyViewModel.openForTrack(
                                track = track,
                                existingLyrics = if (playbackState.currentTrack?.id == track.id) lyricsState else null,
                                currentPlaybackPositionMs = if (playbackState.currentTrack?.id == track.id) playbackState.positionMs else 0L,
                            )
                        },
                    )
                }

                // Full-screen Artist Detail Overlay (Top Songs, Latest Releases & All Songs)
                AnimatedVisibility(
                    visible = artistState.isOpen && artistState.artist != null,
                    enter = slideInVertically(initialOffsetY = { it / 2 }),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    ArtistDetailOverlay(
                        artistState = artistState,
                        currentPlayingId = playbackState.currentTrack?.id,
                        favoriteIds = libraryState.favoriteIds,
                        downloadedIds = libraryState.downloadedIds,
                        onDismiss = viewModel::closeArtist,
                        onRetry = viewModel::openArtist,
                        onPlayQueue = viewModel::playQueue,
                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                        onTrackMoreClick = { optionsTrack = it },
                    )
                }

                // Full-screen Secure Chat Room Overlay (active when a conversation is opened)
                val activeChatRoom = if (chatViewModel != null && chatUiState != null && chatUiState.isUnlocked && chatUiState.activeRoomId != null) {
                    chatRooms.firstOrNull { it.id == chatUiState.activeRoomId }
                        ?: chatPublicCommunities.firstOrNull { it.id == chatUiState.activeRoomId }
                        ?: chatUiState.activeRoomFallback
                } else {
                    null
                }
                AnimatedVisibility(
                    visible = activeChatRoom != null && chatViewModel != null && chatUiState != null && currentChatUser != null,
                    enter = slideInVertically(initialOffsetY = { it / 2 }),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    val room = activeChatRoom
                    val vm = chatViewModel
                    val st = chatUiState
                    val me = currentChatUser
                    if (room != null && vm != null && st != null && me != null) {
                        val peerUid = if (!room.groupChat && !room.community) {
                            room.memberUids.firstOrNull { it != me.userId }
                        } else {
                            null
                        }
                        ChatRoomScreen(
                            room = room,
                            currentUser = me,
                            friendships = chatFriendships,
                            peerListeningPresence = peerUid?.let { friendsListening[it] },
                            messages = chatMessages,
                            replyingToMessage = st.replyingToMessage,
                            isSendingMedia = st.isSendingMedia,
                            isRecordingVoice = st.isRecordingVoice,
                            recordingElapsedMs = st.recordingElapsedMs,
                            playingVoiceMessageId = st.playingVoiceMessageId,
                            playingVoiceProgress = st.playingVoiceProgress,
                            onBack = vm::closeActiveRoom,
                            onLockNow = vm::lockVaultNow,
                            onPauseMusicForVoice = {
                                if (playbackState.isPlaying) {
                                    viewModel.playbackController.togglePlayPause()
                                }
                            },
                            onPlayFriendSong = { presence ->
                                viewModel.playFriendListeningTrack(presence)
                            },
                            onSetReplyingTo = vm::setReplyingTo,
                            onSendText = { text, mentions -> vm.sendTextMessage(room, text, mentions) },
                            onSendPhoto = { uri, oneTime, caption ->
                                vm.sendPhotoFromPicker(room, uri, oneTime, caption)
                            },
                            onSendGifUrl = { gifUrl, caption ->
                                vm.sendGifByUrl(room, gifUrl, caption)
                            },
                            onSendGifUri = { uri, caption ->
                                vm.sendGifFromPicker(room, uri, caption)
                            },
                            onToggleReaction = { msg, emoji ->
                                vm.toggleMessageReaction(room, msg, emoji)
                            },
                            onStartVoiceRecording = { vm.startVoiceRecording(room) },
                            onStopAndSendVoiceRecording = { vm.stopAndSendVoiceRecording(room) },
                            onCancelVoiceRecording = vm::cancelVoiceRecording,
                            onToggleVoicePlayback = vm::toggleVoicePlayback,
                            onOpenOneTimePhoto = vm::openOneTimePhoto,
                            onSaveRoomSettings = { name, desc, adminMsg, adminEdit, canInvite, pubJoin ->
                                vm.updateRoomSettings(
                                    room = room,
                                    name = name,
                                    description = desc,
                                    onlyAdminsCanMessage = adminMsg,
                                    onlyAdminsCanEditInfo = adminEdit,
                                    membersCanInvite = canInvite,
                                    publicJoin = pubJoin,
                                )
                            },
                            onSetMemberTag = { uid, tag -> vm.setMemberTagInRoom(room, uid, tag) },
                            onToggleAdmin = { uid -> vm.toggleMemberAdmin(room, uid) },
                            onRemoveMember = { uid -> vm.removeMemberFromRoom(room, uid) },
                            onInviteFriends = { friends -> vm.inviteFriendsToRoom(room, friends) },
                            onLeaveRoom = { vm.leaveRoom(room) },
                        )
                    }
                }

                // Full-screen Screenshot-Blocked View-Once Photo Viewer (FLAG_SECURE enforced)
                val viewingOneTimePhoto = if (chatViewModel != null && chatUiState?.isUnlocked == true) {
                    chatUiState.activeOneTimePhoto
                } else {
                    null
                }
                if (viewingOneTimePhoto != null && chatViewModel != null) {
                    OneTimePhotoViewer(
                        message = viewingOneTimePhoto,
                        onCloseAndConsume = chatViewModel::dismissAndConsumeOneTimePhoto,
                    )
                }

                // Full-screen Interactive Google Maps Stop Picker Overlay
                AnimatedVisibility(
                    visible = showCommuteMapPicker,
                    enter = slideInVertically(initialOffsetY = { it / 2 }),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    CommuteMapPickerOverlay(
                        initialStop = commuteAlarmState.targetStop,
                        currentUserLat = commuteAlarmState.currentLatitude,
                        currentUserLng = commuteAlarmState.currentLongitude,
                        triggerRadiusMeters = commuteAlarmState.triggerRadiusMeters,
                        onReverseGeocode = viewModel.commuteAlarmManager::reverseGeocodeCoordinates,
                        onSearchPlaces = viewModel.commuteAlarmManager::searchPlacesDirect,
                        onRequestCurrentCoordinates = viewModel.commuteAlarmManager::fetchCurrentCoordinates,
                        onConfirmStop = { pickedStop ->
                            viewModel.commuteAlarmManager.selectStop(pickedStop)
                            showCommuteMapPicker = false
                            showCommuteAlarmSheet = true
                            viewModel.showUserMessage("Selected stop: ${pickedStop.name}")
                        },
                        onDismiss = {
                            showCommuteMapPicker = false
                            showCommuteAlarmSheet = true
                        },
                    )
                }

                // Full-screen Community Public Playlist Detail Overlay (YouTube Music style)
                AnimatedVisibility(
                    visible = selectedPublicPlaylist != null,
                    enter = slideInVertically(initialOffsetY = { it / 2 }),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    val activePublicPlaylist = selectedPublicPlaylist?.let { sel ->
                        publicPlaylists.firstOrNull { it.id == sel.id } ?: sel
                    }
                    if (activePublicPlaylist != null) {
                        PublicPlaylistDetailOverlay(
                            playlist = activePublicPlaylist,
                            currentUserId = currentUser?.uid,
                            currentPlayingId = playbackState.currentTrack?.id,
                            favoriteIds = libraryState.favoriteIds,
                            downloadedIds = libraryState.downloadedIds,
                            onBack = { selectedPublicPlaylist = null },
                            onPlayAll = { tracks -> if (tracks.isNotEmpty()) viewModel.playQueue(tracks, 0) },
                            onShuffleAll = { tracks -> if (tracks.isNotEmpty()) viewModel.playQueue(tracks.shuffled(), 0) },
                            onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                            onTrackMoreClick = { optionsTrack = it },
                            onToggleLike = { pl ->
                                val cvm = cloudViewModel
                                if (cvm == null) {
                                    viewModel.showUserMessage("Sign in with Google to like community playlists")
                                } else {
                                    cvm.togglePublicPlaylistLike(pl) { liked ->
                                        viewModel.showUserMessage(
                                            if (liked) "Liked \"${pl.name}\"" else "Removed like from \"${pl.name}\"",
                                        )
                                    }
                                }
                            },
                            onSaveToLibrary = { pl ->
                                viewModel.savePublicPlaylistToLibrary(pl)
                                cloudViewModel?.recordPublicPlaylistSave(pl)
                            },
                        )
                    }
                }

                // Full-screen Real-Time Collaborative Group Jam Overlay
                AnimatedVisibility(
                    visible = showGroupJamOverlay,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                ) {
                    GroupJamOverlay(
                        currentUserId = currentUser?.uid,
                        currentUserName = currentChatUser?.effectiveName
                            ?: currentUser?.displayName
                            ?: "Host",
                        uiState = groupJamState,
                        playbackState = playbackState,
                        friendships = chatFriendships,
                        favoriteTracks = libraryState.favorites,
                        historyTracks = libraryState.history,
                        pickerSearchResults = dualPickerSearchResults,
                        isSearchingPicker = isSearchingDualPicker,
                        onSearchPicker = viewModel::searchForDualEarbudPicker,
                        onCreateJam = { roomName, invites, canAdd, canControl ->
                            groupJamViewModel?.createGroupJam(
                                roomName = roomName,
                                invitedFriendUids = invites,
                                guestsCanAdd = canAdd,
                                guestsCanControl = canControl,
                            )
                        },
                        onJoinByCode = { code -> groupJamViewModel?.joinByCode(code) },
                        onJoinSession = { jam -> groupJamViewModel?.joinExistingSession(jam) },
                        onLeaveOrEnd = { groupJamViewModel?.leaveOrEndSession() },
                        onAddSongToQueue = { track -> groupJamViewModel?.addSongToGroupQueue(track) },
                        onRemoveSongFromQueue = { entryId -> groupJamViewModel?.removeSongFromGroupQueue(entryId) },
                        onPlayQueueIndex = { index -> groupJamViewModel?.playQueueEntry(index) },
                        onTogglePlayPause = { groupJamViewModel?.toggleJamPlayPause() },
                        onSkipNext = { groupJamViewModel?.skipNextInJam() },
                        onSkipPrevious = { groupJamViewModel?.skipPreviousInJam() },
                        onSyncNow = { groupJamViewModel?.syncNowWithHost() },
                        onSendReaction = { emoji -> groupJamViewModel?.sendReaction(emoji) },
                        onUpdatePermissions = { canAdd, canControl ->
                            groupJamViewModel?.updatePermissions(canAdd, canControl)
                        },
                        onInviteFriends = { uids -> groupJamViewModel?.inviteFriends(uids) },
                        onTransferHost = { targetUid -> groupJamViewModel?.transferHost(targetUid) },
                        onKickMember = { targetUid -> groupJamViewModel?.kickMember(targetUid) },
                        onSaveQueueAsPlaylist = { roomName, hostName, tracks ->
                            viewModel.saveGroupJamAsPlaylist(roomName, hostName, tracks)
                        },
                        onSignInWithGoogle = {
                            if (!isSigningInFromSettings) {
                                isSigningInFromSettings = true
                                settingsAuthError = null
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = {
                                        isSigningInFromSettings = false
                                        settingsAuthError = null
                                        viewModel.showUserMessage("Signed in with Google")
                                    },
                                    onAuthError = { msg ->
                                        isSigningInFromSettings = false
                                        settingsAuthError = msg
                                        viewModel.showUserMessage(msg)
                                    },
                                    onAuthCancelled = {
                                        isSigningInFromSettings = false
                                    },
                                    scope = coroutineScope,
                                )
                            }
                        },
                        onShowMessage = viewModel::showUserMessage,
                        onDismiss = { showGroupJamOverlay = false },
                    )
                }

                // Full-screen Story & Status Studio + Instagram ISRC Finder Overlay
                AnimatedVisibility(
                    visible = storyStudioState.isOpen,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                ) {
                    StoryStudioOverlay(
                        state = storyStudioState,
                        currentTrackId = playbackState.currentTrack?.id,
                        isAudioPlaying = playbackState.isPlaying,
                        audioPositionMs = playbackState.positionMs,
                        onClose = storyViewModel::closeStudio,
                        onClipStartChange = storyViewModel::setClipStartMs,
                        onNudgeClipStart = storyViewModel::nudgeClipStartMs,
                        onClipDurationChange = storyViewModel::setClipDurationSec,
                        onCustomBackgroundPicked = storyViewModel::setCustomBackgroundUri,
                        onDragOrScalePhoto = storyViewModel::updatePhotoTransform,
                        onSetPhotoScale = storyViewModel::setPhotoScale,
                        onResetPhotoTransform = storyViewModel::resetPhotoTransform,
                        onPhotoEffectSelected = storyViewModel::setPhotoEffect,
                        onPhotoEffectIntensityChange = storyViewModel::setPhotoEffectIntensity,
                        onExportModeSelected = storyViewModel::setExportMode,
                        onCardOnlyBackdropSelected = storyViewModel::setCardOnlyBackdrop,
                        onSaveCardPngAndAudio = {
                            storyViewModel.saveCardPngAndAudioClip(viewModel::showUserMessage)
                        },
                        onBackdropThemeSelected = storyViewModel::setBackdropTheme,
                        onCardStyleSelected = storyViewModel::setCardStyle,
                        onDragOrScaleSticker = storyViewModel::updateStickerTransform,
                        onSetStickerScale = storyViewModel::setStickerScale,
                        onDragOrScaleLyrics = storyViewModel::updateLyricsTransform,
                        onResetPlacement = storyViewModel::resetPlacement,
                        onToggleShowLyrics = storyViewModel::setShowLyrics,
                        onLyricAnimationSelected = storyViewModel::setLyricAnimation,
                        onAiLanguageSelected = storyViewModel::setAiLanguage,
                        onGenerateAiLyrics = storyViewModel::generateAiLyrics,
                        onRestoreSongLyrics = storyViewModel::restoreSongSyncedLyrics,
                        onSaveManualLyrics = storyViewModel::applyManualCustomLyrics,
                        onNudgeLyricSync = storyViewModel::nudgeLyricSyncOffset,
                        onResetLyricSync = storyViewModel::resetLyricSyncOffset,
                        onToggleAudioPreview = storyViewModel::toggleAudioPreview,
                        onIsrcQueryChange = storyViewModel::onIsrcQueryChange,
                        onSearchIsrc = { storyViewModel.searchIsrcNow() },
                        onIsrcCopied = storyViewModel::markIsrcCopied,
                        onShowMessage = viewModel::showUserMessage,
                        onCancelExport = storyViewModel::cancelExport,
                        onExportAndShare = { target ->
                            storyViewModel.exportAndDeliver(
                                context = context,
                                target = target,
                                onMessage = viewModel::showUserMessage,
                            )
                        },
                    )
                }

                // Customizable festive New Year fireworks overlay (ON/OFF, On App Open / Always / Periodic, scale)
                NewYearFireworksOverlay(
                    enabled = userPreferences.snowfallEnabled,
                    mode = userPreferences.snowfallMode,
                    intervalSeconds = userPreferences.snowfallIntervalSeconds,
                    scale = liveSnowfallScale,
                    previewTrigger = snowPreviewTrigger,
                    holdDurationMs = 7_500L,
                    periodicBurstMs = 7_500L,
                    fadeOutDurationMs = 950,
                )

                // Spectacular app-open fireworks sky-writing celebration ("HAPPY NEW YEAR 2027")
                NewYear2027FireworksIntroOverlay(
                    enabled = userPreferences.snowfallEnabled && showNewYear2027Intro,
                    onFinished = { showNewYear2027Intro = false },
                )
                }
            }
        }

        // Track Options Modal Bottom Sheet
        optionsTrack?.let { track ->
            TrackOptionsBottomSheet(
                track = track,
                isFavorite = libraryState.favoriteIds.contains(track.id),
                isDownloaded = libraryState.downloadedIds.contains(track.id),
                onDismiss = { optionsTrack = null },
                onToggleFavorite = {
                    viewModel.toggleFavorite(track) { isNowFav ->
                        cloudViewModel?.syncFavoriteChanged(track, isNowFav)
                    }
                },
                onToggleDownload = { viewModel.toggleDownload(track) },
                onPlayNext = { viewModel.playNext(track) },
                onAddToQueue = { viewModel.addToQueue(track) },
                onAddToPlaylist = { addToPlaylistTrack = track },
                onGoToArtist = {
                    viewModel.openArtistByName(track.artist, track.thumbnailUrl)
                },
                onStartRadio = { viewModel.playTrackWithRadio(track) },
                onShareTrack = { shareTrack(context, track) },
                onPlayInLeftEarbud = {
                    viewModel.sendTrackToDualEarbud(EarbudChannelSide.LEFT, track)
                    showDualEarbudSheet = true
                },
                onPlayInRightEarbud = {
                    viewModel.sendTrackToDualEarbud(EarbudChannelSide.RIGHT, track)
                    showDualEarbudSheet = true
                },
                onAddToGroupJam = if (groupJamState.activeSession?.canUserAddSongs(currentUser?.uid) == true && !track.isLocal) {
                    { groupJamViewModel?.addSongToGroupQueue(track) }
                } else {
                    null
                },
                onCreateStoryStatus = {
                    storyViewModel.openForTrack(
                        track = track,
                        existingLyrics = if (playbackState.currentTrack?.id == track.id) lyricsState else null,
                        currentPlaybackPositionMs = if (playbackState.currentTrack?.id == track.id) playbackState.positionMs else 0L,
                    )
                },
            )
        }

        // YouTube Music Playlist Importer Dialog (collects all full songs to play directly inside JH Music)
        if (showYouTubeImportDialog || youtubeImportProgress != null) {
            YouTubeImportDialog(
                progress = youtubeImportProgress,
                onDismiss = {
                    showYouTubeImportDialog = false
                    viewModel.dismissYouTubeImport()
                },
                onStartImport = { url -> viewModel.startYouTubeImport(url) },
                onPlayImportedNow = { tracks ->
                    showYouTubeImportDialog = false
                    viewModel.dismissYouTubeImport()
                    if (tracks.isNotEmpty()) {
                        viewModel.playQueue(tracks, 0)
                        isPlayerExpanded = true
                    }
                },
            )
        }

        // Sleep Timer Bottom Sheet
        if (showSleepTimerSheet) {
            SleepTimerBottomSheet(
                remainingMs = playbackState.sleepTimerRemainingMs,
                endOfTrack = playbackState.sleepTimerEndOfTrack,
                onDismiss = { showSleepTimerSheet = false },
                onSelectMinutes = { viewModel.playbackController.startSleepTimer(it) },
                onSelectEndOfTrack = { viewModel.playbackController.setSleepTimerEndOfTrack() },
                onCancelTimer = { viewModel.playbackController.cancelSleepTimer() },
            )
        }

        // Equalizer, Slowed+Reverb, 8D Spatial Audio, Bass Boost & Playback Speed Bottom Sheet
        if (showEqualizerSheet) {
            AudioEffectsBottomSheet(
                audioEffectsState = audioEffectsState,
                spatialAudioState = spatialAudioState,
                playbackSpeed = playbackState.playbackSpeed,
                onDismiss = { showEqualizerSheet = false },
                onToggleEqualizer = viewModel::setEqualizerEnabled,
                onSelectPreset = viewModel::applyEqualizerPreset,
                onBandLevelChange = viewModel::setEqualizerBand,
                onBassBoostChange = viewModel::setBassBoost,
                onPlaybackSpeedChange = viewModel::setNormalPlaybackSpeed,
                onToggleSlowedReverb = viewModel::toggleSlowedReverb,
                onSlowedSpeedChange = viewModel::setSlowedSpeed,
                onReverbAmountChange = viewModel::setReverbAmount,
                onToggleAudio8d = viewModel::toggleAudio8d,
                onAudio8dSpeedChange = viewModel::setAudio8dSpeed,
            )
        }

        // Bus / Train Destination Stop Alarm Bottom Sheet
        if (showCommuteAlarmSheet) {
            CommuteStopAlarmSheet(
                state = commuteAlarmState,
                onDismiss = { showCommuteAlarmSheet = false },
                onSearchQueryChange = viewModel.commuteAlarmManager::onSearchQueryChanged,
                onSubmitSearch = viewModel.commuteAlarmManager::submitSearchImmediately,
                onSelectStop = viewModel.commuteAlarmManager::selectStop,
                onRemoveRecentStop = viewModel.commuteAlarmManager::removeRecentStop,
                onPinCurrentLocation = viewModel.commuteAlarmManager::pinCurrentLocationAsStop,
                onOpenMapPicker = {
                    showCommuteAlarmSheet = false
                    showCommuteMapPicker = true
                },
                onRadiusChange = viewModel.commuteAlarmManager::setTriggerRadiusMeters,
                onLanguageChange = viewModel.commuteAlarmManager::setVoiceLanguage,
                onTestVoice = viewModel.commuteAlarmManager::testVoiceAlert,
                onStartAlarm = {
                    val started = viewModel.commuteAlarmManager.startAlarm()
                    if (started) {
                        val stopName = commuteAlarmState.targetStop?.name ?: "your stop"
                        viewModel.showUserMessage("Stop Alarm active for $stopName (${commuteAlarmState.triggerRadiusMeters}m)")
                    }
                },
                onStopAlarm = {
                    viewModel.commuteAlarmManager.stopAlarm()
                    viewModel.showUserMessage("Stop Alarm turned off")
                },
            )
        }

        // High-visibility Arrival Dialog when commuter reaches within alert distance
        val arrivedStop = commuteAlarmState.targetStop
        if (commuteAlarmState.hasArrived && arrivedStop != null) {
            CommuteArrivalDialog(
                stopName = arrivedStop.name,
                radiusMeters = commuteAlarmState.triggerRadiusMeters,
                onReplayVoice = viewModel.commuteAlarmManager::replayArrivalVoice,
                onDismiss = viewModel.commuteAlarmManager::dismissArrival,
            )
        }

        // Auto-Generated Vibe Playlist Detail Bottom Sheet
        val activeVibeMix = selectedVibeMixId?.let { id ->
            autoVibePlaylists.firstOrNull { it.id == id }
        }
        if (activeVibeMix != null) {
            VibeMixDetailSheet(
                vibeMix = activeVibeMix,
                currentPlayingId = playbackState.currentTrack?.id,
                isEnriching = enrichingVibeId == activeVibeMix.id,
                onDismiss = { selectedVibeMixId = null },
                onPlayAll = { shuffle ->
                    viewModel.playVibeMix(activeVibeMix, shuffle = shuffle)
                    selectedVibeMixId = null
                },
                onTrackClick = { track, queue ->
                    viewModel.playTrack(track, queue)
                },
                onTrackMoreClick = { optionsTrack = it },
                onBlendFreshTracks = {
                    viewModel.enrichVibeMixWithFreshTracks(activeVibeMix)
                },
                onSaveAsPlaylist = {
                    viewModel.saveVibeMixAsPlaylist(activeVibeMix)
                },
            )
        }

        // Policy-safe App Update Available Dialog
        val availableUpdate = (updateState as? UpdateCheckResult.Available)?.info
        if (availableUpdate != null && (showUpdateDialog || showUpdatePopupManual)) {
            AppUpdateAvailableDialog(
                updateInfo = availableUpdate,
                onDismiss = {
                    viewModel.dismissUpdateDialog()
                    showUpdatePopupManual = false
                },
            )
        }

        // WhatsApp-style Fresh Install / Reinstall Google Drive History Restore Dialog
        if (musicDriveBackupState.showReinstallRestorePrompt && currentUser != null) {
            ReinstallDriveRestoreDialog(
                onRestoreClick = viewModel::confirmReinstallRestoreFromPrompt,
                onSkipClick = viewModel::dismissReinstallRestorePrompt,
            )
        }

        // Automatic Post-Sign-In Account-Based Chat Backup Restore Available Prompt
        val availableChatBackup = chatDriveBackupState?.availableRestoreBackup
        if (availableChatBackup != null && currentUser != null && chatViewModel != null) {
            ChatRestoreAvailableDialog(
                backupInfo = availableChatBackup,
                userEmail = currentUser.email.orEmpty(),
                isRestoring = chatDriveBackupState.isRestoringFromPrompt,
                errorMessage = chatDriveBackupState.restorePromptError,
                onRestoreNow = chatViewModel::restoreFromAvailablePrompt,
                onNotNow = chatViewModel::dismissRestoreAvailablePrompt,
            )
        }

        // Manual Chat Backup & Restore Dialog launched from Settings
        if (showSettingsChatBackupDialog && currentUser != null && chatViewModel != null && chatDriveBackupState != null) {
            ChatGoogleDriveBackupDialog(
                state = chatDriveBackupState,
                userEmail = currentUser.email.orEmpty(),
                onConnectDrive = chatViewModel::connectGoogleDrive,
                onBackupNow = chatViewModel::backupChatsToGoogleDrive,
                onRestoreNow = chatViewModel::restoreChatsFromGoogleDrive,
                onDeleteRemoteBackup = chatViewModel::deleteGoogleDriveBackup,
                onToggleAutoBackup = chatViewModel::toggleDriveAutoBackup,
                onToggleIncludePhotosAndGifs = chatViewModel::toggleBackupIncludePhotosAndGifs,
                onToggleIncludeVoiceNotes = chatViewModel::toggleBackupIncludeVoiceNotes,
                onToggleAutoCleanRelay = chatViewModel::toggleRelayAutoCleanup,
                onDismiss = { showSettingsChatBackupDialog = false },
            )
        }

        // Add to Playlist Picker Dialog
        addToPlaylistTrack?.let { track ->
            AddToPlaylistDialog(
                playlists = libraryState.playlists,
                onDismiss = { addToPlaylistTrack = null },
                onSelectPlaylist = { playlist ->
                    viewModel.addTrackToPlaylist(playlist.playlist.playlistId, playlist.playlist.name, track)
                    addToPlaylistTrack = null
                },
                onCreateNew = { showQuickCreatePlaylist = true },
            )
        }

        if (showQuickCreatePlaylist) {
            PlaylistEditorDialog(
                title = stringResource(R.string.playlist_create_title),
                initialName = "",
                initialDescription = "",
                initialIsPublic = false,
                canPublishPublic = currentUser != null,
                confirmLabel = stringResource(R.string.playlist_create_action),
                onDismiss = { showQuickCreatePlaylist = false },
                onConfirm = { name, desc, isPublic ->
                    val allowPublic = isPublic && currentUser != null
                    viewModel.createPlaylist(name, desc, allowPublic) { created ->
                        if (allowPublic && currentUser != null) {
                            cloudViewModel?.syncPublicPlaylist(
                                user = currentUser,
                                displayNameOverride = currentChatUser?.effectiveName,
                                playlistWithSongs = created,
                            )
                        }
                    }
                    showQuickCreatePlaylist = false
                },
            )
        }

        // Manual Lyrics Search Sheet
        if (showManualLyricsSearchSheet) {
            val activeTrack = playbackState.currentTrack
            if (activeTrack != null) {
                ManualLyricsSearchSheet(
                    track = activeTrack,
                    initialQuery = viewModel.buildDefaultLyricsQuery(activeTrack),
                    results = manualLyricsResults,
                    isSearching = isSearchingManualLyrics,
                    onSearch = viewModel::searchLyricsManual,
                    onSelectCandidate = viewModel::applyLyricsCandidate,
                    onOpenPasteEditor = { showCustomLyricsEditorSheet = true },
                    onDismiss = { showManualLyricsSearchSheet = false },
                )
            }
        }

        // Paste / Edit & Cloud-Share Custom Lyrics Sheet
        if (showCustomLyricsEditorSheet) {
            val activeTrack = playbackState.currentTrack
            if (activeTrack != null) {
                val initialLyricsText = when (val state = lyricsState) {
                    is LyricsState.Plain -> state.text
                    is LyricsState.Synced -> state.rawText.ifBlank {
                        state.lines.joinToString("\n") { it.text }
                    }
                    else -> ""
                }
                CustomLyricsEditorSheet(
                    track = activeTrack,
                    initialText = initialLyricsText,
                    isSignedIn = currentUser != null && viewModel.isCloudLyricsSignedIn(),
                    isSaving = isSavingCustomLyrics,
                    onSave = { rawText, shareToCommunity ->
                        viewModel.saveCustomLyrics(
                            rawText = rawText,
                            shareWithCommunity = shareToCommunity,
                            onFinished = { showCustomLyricsEditorSheet = false },
                        )
                    },
                    onDismiss = { showCustomLyricsEditorSheet = false },
                )
            }
        }

        // JH Wrapped Listening Stats & Story Card Sheet
        if (showWrappedSheet) {
            JHWrappedSheet(
                sessions = listeningSessions,
                onPlayTrack = { track ->
                    viewModel.playTrackWithRadio(track)
                    showWrappedSheet = false
                },
                onMessage = viewModel::showUserMessage,
                onDismiss = { showWrappedSheet = false },
            )
        }

        // Lyrics Quote Card Maker Sheet
        if (showLyricsQuoteCardSheet) {
            val activeTrack = playbackState.currentTrack
            if (activeTrack != null) {
                LyricsQuoteCardSheet(
                    track = activeTrack,
                    lyricsState = lyricsState,
                    onMessage = viewModel::showUserMessage,
                    onDismiss = { showLyricsQuoteCardSheet = false },
                )
            }
        }

        // Mic / Hum / Lyrics Song Finder Sheet
        if (showSongFinderSheet) {
            SongFinderSheet(
                results = songFinderResults,
                isSearching = isSearchingSongFinder,
                onSearchByLyrics = viewModel::searchSongFinderByLyrics,
                onPlayTrack = { track, queue -> viewModel.playTrack(track, queue) },
                onDismiss = { showSongFinderSheet = false },
            )
        }

        // Split Earbud / Neckband Dual Song Studio Sheet (Left & Right Independent Songs)
        if (showDualEarbudSheet) {
            DualEarbudStudioSheet(
                state = dualEarbudState,
                historyTracks = libraryState.history,
                favoriteTracks = libraryState.favorites,
                localTracks = libraryState.localTracks,
                pickerSearchResults = dualPickerSearchResults,
                isSearchingPicker = isSearchingDualPicker,
                onSearchPicker = viewModel::searchForDualEarbudPicker,
                onRefreshGear = viewModel.dualEarbudManager::refreshConnectedAudioGear,
                onPickTrackForSide = { side, track ->
                    viewModel.sendTrackToDualEarbud(side, track)
                },
                onTogglePlayPause = viewModel.dualEarbudManager::togglePlayPause,
                onTogglePlayPauseBoth = viewModel.dualEarbudManager::togglePlayPauseBoth,
                onSeekTo = viewModel.dualEarbudManager::seekTo,
                onVolumeChange = viewModel.dualEarbudManager::setVolume,
                onToggleLoop = viewModel.dualEarbudManager::toggleLoop,
                onClearDeck = viewModel.dualEarbudManager::clearDeck,
                onSwapSides = viewModel.dualEarbudManager::swapLeftAndRight,
                onStopAll = viewModel.dualEarbudManager::stopAndRelease,
                onDismiss = { showDualEarbudSheet = false },
            )
        }
    }
}

@Composable
private fun AddToPlaylistDialog(
    playlists: List<PlaylistWithSongs>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (PlaylistWithSongs) -> Unit,
    onCreateNew: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_add_to)) },
        text = {
            if (playlists.isEmpty()) {
                Text(
                    text = "Create your first playlist to organize songs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(playlists, key = { it.playlist.playlistId }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(entry) }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.playlist.name,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "${entry.songs.size} tracks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreateNew) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.library_new_playlist))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
