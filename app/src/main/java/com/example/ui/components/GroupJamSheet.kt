package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.chat.Friendship
import com.example.domain.model.Track
import com.example.jam.JAM_REACTION_EMOJIS
import com.example.jam.JamQueueTrack
import com.example.jam.JamReactionBurst
import com.example.jam.JamSession
import com.example.jam.JamUiState
import com.example.player.PlaybackUiState
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Full-screen real-time collaborative Group Jam experience.
 *
 * Friends can start a Group Jam (creator becomes Host), share a 6-character code or invite
 * friends directly, collaboratively build a shared Group Song List, listen in real-time sync,
 * react with floating live emojis, transfer Host control, and save the Group Song List as a
 * permanent playlist!
 */
@Composable
fun GroupJamOverlay(
    currentUserId: String?,
    currentUserName: String,
    uiState: JamUiState,
    playbackState: PlaybackUiState,
    friendships: List<Friendship>,
    favoriteTracks: List<Track>,
    historyTracks: List<Track>,
    pickerSearchResults: List<Track>,
    isSearchingPicker: Boolean,
    onSearchPicker: (String) -> Unit,
    onCreateJam: (
        roomName: String,
        invitedFriendUids: List<String>,
        guestsCanAdd: Boolean,
        guestsCanControl: Boolean,
    ) -> Unit,
    onJoinByCode: (String) -> Unit,
    onJoinSession: (JamSession) -> Unit,
    onLeaveOrEnd: () -> Unit,
    onAddSongToQueue: (Track) -> Unit,
    onRemoveSongFromQueue: (String) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSyncNow: () -> Unit,
    onSendReaction: (String) -> Unit,
    onUpdatePermissions: (guestsCanAdd: Boolean, guestsCanControl: Boolean) -> Unit,
    onInviteFriends: (List<String>) -> Unit,
    onTransferHost: (String) -> Unit,
    onKickMember: (String) -> Unit,
    onSaveQueueAsPlaylist: (roomName: String, hostName: String, tracks: List<Track>) -> Unit,
    onSignInWithGoogle: () -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    var showCreateSheet by remember { mutableStateOf(false) }
    var showSongPicker by remember { mutableStateOf(false) }
    var showMembersSheet by remember { mutableStateOf(false) }

    val activeSession = uiState.activeSession

    // Surface one-shot banners/errors cleanly
    LaunchedEffect(uiState.statusBanner) {
        val banner = uiState.statusBanner
        if (!banner.isNullOrBlank()) {
            onShowMessage(banner)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF1A1035),
                        Color(0xFF0B0E1D),
                        Color(0xFF060812),
                    ),
                ),
            )
            .testTag("group_jam_overlay"),
    ) {
        if (currentUserId == null) {
            GroupJamSignInGate(
                onSignInWithGoogle = onSignInWithGoogle,
                onDismiss = onDismiss,
            )
        } else if (activeSession == null) {
            GroupJamLobbyContent(
                uiState = uiState,
                onOpenCreateSheet = { showCreateSheet = true },
                onJoinByCode = onJoinByCode,
                onJoinSession = onJoinSession,
                onDismiss = onDismiss,
            )
        } else {
            GroupJamActiveRoomContent(
                session = activeSession,
                currentUserId = currentUserId,
                playbackState = playbackState,
                errorMessage = uiState.errorMessage,
                onCopyCode = {
                    copyJamCode(context, activeSession.roomCode)
                    onShowMessage("Copied Group Jam code: ${activeSession.roomCode}")
                },
                onShareInvite = {
                    shareJamInvite(context, activeSession.name, activeSession.roomCode)
                },
                onOpenMembers = { showMembersSheet = true },
                onOpenAddSong = { showSongPicker = true },
                onPlayQueueIndex = onPlayQueueIndex,
                onRemoveSong = onRemoveSongFromQueue,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                onSyncNow = onSyncNow,
                onSendReaction = onSendReaction,
                onSaveAsPlaylist = {
                    val tracks = activeSession.parsedQueue().map { it.toTrack() }
                    if (tracks.isEmpty()) {
                        onShowMessage("Add some songs to the Group Jam first!")
                    } else {
                        onSaveQueueAsPlaylist(activeSession.name, activeSession.hostName, tracks)
                    }
                },
                onLeaveOrEnd = onLeaveOrEnd,
                onDismiss = onDismiss,
            )
        }

        // Floating live emoji reactions overlay across the room
        if (activeSession != null && uiState.recentReactions.isNotEmpty()) {
            FloatingJamReactionsOverlay(
                reactions = uiState.recentReactions,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 120.dp),
            )
        }
    }

    // Create Group Jam Bottom Sheet
    if (showCreateSheet && currentUserId != null) {
        val defaultName = remember(currentUserName) {
            val first = currentUserName.trim().split(" ").firstOrNull().orEmpty().ifBlank { "My" }
            "$first's Group Jam"
        }
        CreateGroupJamSheet(
            defaultRoomName = defaultName,
            currentUserId = currentUserId,
            friendships = friendships,
            currentTrack = playbackState.currentTrack,
            isCreating = uiState.isCreating,
            onConfirmCreate = { name, invites, canAdd, canControl ->
                onCreateJam(name, invites, canAdd, canControl)
                showCreateSheet = false
            },
            onDismiss = { showCreateSheet = false },
        )
    }

    // Collaborative Song Picker Bottom Sheet
    if (showSongPicker && activeSession != null) {
        GroupJamSongPickerSheet(
            searchResults = pickerSearchResults,
            isSearching = isSearchingPicker,
            favoriteTracks = favoriteTracks,
            historyTracks = historyTracks,
            onSearch = onSearchPicker,
            onSelectTrack = { track ->
                onAddSongToQueue(track)
            },
            onDismiss = { showSongPicker = false },
        )
    }

    // Members & Host Controls Bottom Sheet
    if (showMembersSheet && activeSession != null && currentUserId != null) {
        GroupJamMembersSheet(
            session = activeSession,
            currentUserId = currentUserId,
            friendships = friendships,
            onUpdatePermissions = onUpdatePermissions,
            onInviteFriends = onInviteFriends,
            onTransferHost = onTransferHost,
            onKickMember = onKickMember,
            onDismiss = { showMembersSheet = false },
        )
    }
}

@Composable
private fun GroupJamSignInGate(
    onSignInWithGoogle: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.jam_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.dual_earbud_close),
                    tint = Color.White,
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = Color(0xFF8B5CF6).copy(alpha = 0.20f),
            border = BorderStroke(1.5.dp, Color(0xFFA78BFA).copy(alpha = 0.45f)),
            modifier = Modifier.size(92.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = Color(0xFFD8B4FE),
                    modifier = Modifier.size(46.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.jam_signin_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.jam_signin_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onSignInWithGoogle,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF8B5CF6),
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("jam_google_signin_button"),
        ) {
            Text(
                text = stringResource(R.string.jam_signin_cta),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(modifier = Modifier.weight(1.2f))
    }
}

@Composable
private fun GroupJamLobbyContent(
    uiState: JamUiState,
    onOpenCreateSheet: () -> Unit,
    onJoinByCode: (String) -> Unit,
    onJoinSession: (JamSession) -> Unit,
    onDismiss: () -> Unit,
) {
    var joinCode by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header
        item(key = "lobby_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF8B5CF6).copy(alpha = 0.25f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = Color(0xFFD8B4FE),
                            modifier = Modifier.padding(8.dp).size(24.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.jam_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = stringResource(R.string.jam_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.68f),
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("jam_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        // Error card if any
        if (!uiState.errorMessage.isNullOrBlank()) {
            item(key = "lobby_error") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFEF4444).copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.40f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = uiState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFECACA),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        // Start a Group Jam Hero Card (Creator = Host)
        item(key = "hero_start_card") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                border = BorderStroke(1.2.dp, Color(0xFFA78BFA).copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF4C1D95).copy(alpha = 0.82f),
                                Color(0xFF1E1B4B).copy(alpha = 0.90f),
                                Color(0xFF0F172A).copy(alpha = 0.95f),
                            ),
                        ),
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFFBBF24).copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = Color(0xFFFDE68A),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.jam_host_badge_promo),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFDE68A),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.jam_hero_headline),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(R.string.jam_hero_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                    Button(
                        onClick = onOpenCreateSheet,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF1E1B4B),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("jam_start_session_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.jam_start_as_host_cta),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Join by 6-Character Room Code Card
        item(key = "join_code_card") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.jam_join_code_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = joinCode,
                            onValueChange = { raw ->
                                joinCode = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(6)
                            },
                            placeholder = {
                                Text(
                                    text = "7K4P9X",
                                    fontFamily = MonoFontFamily,
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                                color = Color.White,
                            ),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = { if (joinCode.length == 6) onJoinByCode(joinCode) },
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("jam_join_code_input"),
                        )
                        Button(
                            onClick = { onJoinByCode(joinCode) },
                            enabled = joinCode.length == 6 && !uiState.isJoining,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldSuccess,
                                contentColor = Color(0xFF04130B),
                            ),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("jam_join_code_button"),
                        ) {
                            if (uiState.isJoining) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF04130B),
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.jam_join_action),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Friend Group Jams
        item(key = "live_jams_heading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.jam_live_friend_jams),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                if (uiState.availableFriendJams.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = EmeraldSuccess.copy(alpha = 0.20f),
                    ) {
                        Text(
                            text = "${uiState.availableFriendJams.size} LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldSuccess,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        if (uiState.availableFriendJams.isEmpty()) {
            item(key = "no_live_jams") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.04f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = stringResource(R.string.jam_no_live_jams),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(uiState.availableFriendJams, key = { it.id }) { jam ->
                Surface(
                    onClick = { onJoinSession(jam) },
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.07f),
                    border = BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AlbumArtwork(
                            url = jam.currentTrackThumbnailUrl,
                            contentDescription = jam.name,
                            cornerRadius = 12.dp,
                            modifier = Modifier.size(54.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = jam.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Host: ${jam.hostName} • ${jam.memberUids.size} listening",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFDE68A),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (jam.currentTrackTitle.isNotBlank()) {
                                Text(
                                    text = "♪ ${jam.currentTrackTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSuccess,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF8B5CF6),
                        ) {
                            Text(
                                text = stringResource(R.string.jam_join_action),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupJamActiveRoomContent(
    session: JamSession,
    currentUserId: String,
    playbackState: PlaybackUiState,
    errorMessage: String?,
    onCopyCode: () -> Unit,
    onShareInvite: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenAddSong: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveSong: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSyncNow: () -> Unit,
    onSendReaction: (String) -> Unit,
    onSaveAsPlaylist: () -> Unit,
    onLeaveOrEnd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isHost = session.isHost(currentUserId)
    val canControl = session.canUserControlPlayback(currentUserId)
    val canAdd = session.canUserAddSongs(currentUserId)
    val queue = remember(session.queue) { session.parsedQueue() }

    // Smoothly ticking live position indicator
    var livePositionMs by remember(session.positionMs, session.playbackUpdatedAtMs, session.playing) {
        mutableLongStateOf(session.estimatedLivePositionMs())
    }
    LaunchedEffect(session.positionMs, session.playbackUpdatedAtMs, session.playing, session.currentTrackId) {
        while (true) {
            livePositionMs = if (isHost && playbackState.currentTrack?.id == session.currentTrackId) {
                playbackState.positionMs
            } else {
                session.estimatedLivePositionMs()
            }
            if (!session.playing) break
            delay(500L)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "jam_live_pulse")
    val livePulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "jam_pulse_alpha",
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Active Room Top Header
        item(key = "room_top_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("jam_minimize_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = session.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .alpha(livePulseAlpha)
                                .clip(CircleShape)
                                .background(if (isHost) Color(0xFFFBBF24) else EmeraldSuccess),
                        )
                        Text(
                            text = if (isHost) {
                                stringResource(R.string.jam_you_are_host_live)
                            } else {
                                stringResource(R.string.jam_synced_with_host_format, session.hostName)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isHost) Color(0xFFFDE68A) else EmeraldSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                FilledTonalIconButton(
                    onClick = onLeaveOrEnd,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color(0xFFEF4444).copy(alpha = 0.22f),
                        contentColor = Color(0xFFFCA5A5),
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("jam_leave_or_end_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                        contentDescription = stringResource(
                            if (isHost) R.string.jam_end_session else R.string.jam_leave_session,
                        ),
                    )
                }
            }
        }

        // Room Code + Share + Members Strip
        item(key = "room_code_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Tappable Copy Code Pill
                Surface(
                    onClick = onCopyCode,
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("jam_copy_code_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "CODE: ${session.roomCode}",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            letterSpacing = 1.2.sp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.jam_copy_code),
                            tint = Color(0xFFD8B4FE),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                // Share Invite Pill
                Surface(
                    onClick = onShareInvite,
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF8B5CF6).copy(alpha = 0.24f),
                    border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("jam_share_invite_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.jam_share_invite),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }

                // Members & Host Controls Pill
                Surface(
                    onClick = onOpenMembers,
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.testTag("jam_members_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = stringResource(R.string.jam_members_action),
                            tint = Color(0xFFFDE68A),
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "${session.memberUids.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }
        }

        // Error banner if any
        if (!errorMessage.isNullOrBlank()) {
            item(key = "room_error") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFEF4444).copy(alpha = 0.18f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFECACA),
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        // Synchronized Now Playing Stage Card
        item(key = "sync_now_playing_card") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF2E1065).copy(alpha = 0.72f),
                                Color(0xFF111827).copy(alpha = 0.92f),
                            ),
                        ),
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AlbumArtwork(
                            url = session.currentTrackThumbnailUrl,
                            contentDescription = session.currentTrackTitle.ifBlank { session.name },
                            cornerRadius = 16.dp,
                            modifier = Modifier.size(76.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (session.currentTrackTitle.isNotBlank()) {
                                    session.currentTrackTitle
                                } else {
                                    stringResource(R.string.jam_waiting_first_song)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = session.currentTrackArtist.ifBlank {
                                    stringResource(R.string.jam_add_song_to_start_hint)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            // Member avatar row (tap to open members/controls)
                            Row(
                                modifier = Modifier.clickable(onClick = onOpenMembers),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                session.memberUids.take(5).forEach { uid ->
                                    JamAvatarCircle(
                                        name = session.memberDisplayName(uid),
                                        photoUrl = session.memberPhotos[uid],
                                        sizeDp = 24,
                                        borderColor = if (uid == session.hostUid) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.35f),
                                    )
                                }
                                if (session.memberUids.size > 5) {
                                    Text(
                                        text = "+${session.memberUids.size - 5}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.75f),
                                    )
                                }
                            }
                        }
                    }

                    // Synchronized Progress Bar
                    if (session.currentTrackDurationMs > 0L) {
                        val progress = (livePositionMs.toFloat() / session.currentTrackDurationMs.toFloat())
                            .coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = Color(0xFFA78BFA),
                                trackColor = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = formatJamDuration(livePositionMs),
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                )
                                Text(
                                    text = formatJamDuration(session.currentTrackDurationMs),
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                )
                            }
                        }
                    }

                    // Playback Controls Row (Host / Co-DJ vs Guest Sync)
                    if (canControl) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onSkipPrevious,
                                enabled = queue.isNotEmpty(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("jam_prev_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = stringResource(R.string.player_previous),
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }

                            Surface(
                                onClick = onTogglePlayPause,
                                shape = CircleShape,
                                color = Color.White,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(58.dp)
                                    .testTag("jam_play_pause_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (session.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(
                                            if (session.playing) R.string.player_pause else R.string.player_play,
                                        ),
                                        tint = Color(0xFF1E1B4B),
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                            }

                            IconButton(
                                onClick = onSkipNext,
                                enabled = queue.isNotEmpty(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("jam_next_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = stringResource(R.string.player_next),
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalButton(
                                onClick = onSyncNow,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("jam_sync_now_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.jam_sync_now),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Emoji Reactions Bar
        item(key = "reactions_bar") {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(JAM_REACTION_EMOJIS) { emoji ->
                    Surface(
                        onClick = { onSendReaction(emoji) },
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.testTag("jam_reaction_$emoji"),
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 20.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Collaborative Group Song List Header
        item(key = "queue_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.jam_group_songs_header, queue.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = if (session.guestsCanAdd) {
                            stringResource(R.string.jam_everyone_can_add_hint)
                        } else {
                            stringResource(R.string.jam_host_only_add_hint)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (queue.isNotEmpty()) {
                        FilledTonalIconButton(
                            onClick = onSaveAsPlaylist,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.White.copy(alpha = 0.10f),
                                contentColor = Color(0xFF86EFAC),
                            ),
                            modifier = Modifier.testTag("jam_save_playlist_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.jam_save_as_playlist),
                            )
                        }
                    }

                    if (canAdd) {
                        Button(
                            onClick = onOpenAddSong,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF8B5CF6),
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("jam_add_song_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.jam_add_song_action),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        // Group Song List Items
        if (queue.isEmpty()) {
            item(key = "empty_queue_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = stringResource(R.string.jam_empty_queue_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = stringResource(R.string.jam_empty_queue_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center,
                        )
                        if (canAdd) {
                            OutlinedButton(
                                onClick = onOpenAddSong,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.jam_add_first_song))
                            }
                        }
                    }
                }
            }
        } else {
            itemsIndexed(queue, key = { _, item -> item.entryId }) { index, entry ->
                val isNowPlayingEntry = entry.trackId == session.currentTrackId &&
                    (session.currentQueueIndex == index || session.currentQueueIndex < 0)
                val canRemove = isHost || (session.guestsCanAdd && entry.addedByUid == currentUserId)

                JamQueueRowCard(
                    entry = entry,
                    isPlayingNow = isNowPlayingEntry,
                    canPlay = canControl,
                    canRemove = canRemove,
                    onClick = { if (canControl) onPlayQueueIndex(index) },
                    onRemove = { onRemoveSong(entry.entryId) },
                )
            }
        }

        // Bottom Host End / Guest Leave full-width safety action
        item(key = "bottom_leave_spacer") {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onLeaveOrEnd,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = Color(0xFFFCA5A5),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("jam_bottom_leave_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (isHost) R.string.jam_end_session_for_all else R.string.jam_leave_session,
                    ),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun JamQueueRowCard(
    entry: JamQueueTrack,
    isPlayingNow: Boolean,
    canPlay: Boolean,
    canRemove: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = canPlay,
        shape = RoundedCornerShape(16.dp),
        color = if (isPlayingNow) {
            Color(0xFF8B5CF6).copy(alpha = 0.24f)
        } else {
            Color.White.copy(alpha = 0.05f)
        },
        border = if (isPlayingNow) {
            BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.60f))
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                AlbumArtwork(
                    url = entry.thumbnailUrl.takeIf { it.isNotBlank() },
                    contentDescription = entry.title,
                    cornerRadius = 10.dp,
                    modifier = Modifier.size(48.dp),
                )
                if (isPlayingNow) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = Color(0xFFD8B4FE),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isPlayingNow) Color(0xFFE9D5FF) else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.jam_added_by_format, entry.addedByName),
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSuccess.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (canRemove) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.jam_remove_song),
                        tint = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingJamReactionsOverlay(
    reactions: List<JamReactionBurst>,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        reactions.forEach { burst ->
            FloatingReactionBubble(burst = burst)
        }
    }
}

@Composable
private fun FloatingReactionBubble(burst: JamReactionBurst) {
    val progress = remember(burst.id) { Animatable(0f) }
    val horizontalOffsetDp = remember(burst.id) {
        ((burst.id % 5L).toInt() - 2) * 38
    }
    var visible by remember(burst.id) { mutableStateOf(true) }

    LaunchedEffect(burst.id) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
        )
        visible = false
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(300)),
    ) {
        val yOffsetPx = -(progress.value * 420f).roundToInt()
        val alphaVal = (1f - progress.value * 0.9f).coerceIn(0f, 1f)
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xFF1E1B4B).copy(alpha = 0.85f),
            border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.55f)),
            modifier = Modifier
                .offset { IntOffset(x = horizontalOffsetDp * 2, y = yOffsetPx) }
                .alpha(alphaVal),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(text = burst.emoji, fontSize = 20.sp)
                Text(
                    text = burst.senderName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

private fun formatJamDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

private fun copyJamCode(context: Context, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("JH Music Group Jam Code", code))
}

private fun shareJamInvite(context: Context, roomName: String, code: String) {
    val shareText = "Join my JH Music Group Jam \"$roomName\"! 🎵🔥\nOpen JH Music -> Group Jam and enter Room Code: $code"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Join my JH Music Group Jam!")
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Invite friends to Group Jam"))
    }
}
