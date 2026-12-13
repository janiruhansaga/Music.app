package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.chat.Friendship
import com.example.domain.model.Track
import com.example.jam.JamSession
import com.example.ui.theme.EmeraldSuccess

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupJamSheet(
    defaultRoomName: String,
    currentUserId: String,
    friendships: List<Friendship>,
    currentTrack: Track?,
    isCreating: Boolean,
    onConfirmCreate: (
        roomName: String,
        invitedFriendUids: List<String>,
        guestsCanAdd: Boolean,
        guestsCanControl: Boolean,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var roomName by remember(defaultRoomName) { mutableStateOf(defaultRoomName) }
    var guestsCanAdd by remember { mutableStateOf(true) }
    var guestsCanControl by remember { mutableStateOf(false) }
    var selectedFriendUids by remember { mutableStateOf(setOf<String>()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF101322),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.jam_create_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(R.string.jam_create_host_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFBBF24),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                        tint = Color.White.copy(alpha = 0.7f),
                    )
                }
            }

            OutlinedTextField(
                value = roomName,
                onValueChange = { if (it.length <= 60) roomName = it },
                label = { Text(stringResource(R.string.jam_room_name_label)) },
                placeholder = { Text(stringResource(R.string.jam_room_name_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("jam_create_room_name_input"),
            )

            if (currentTrack != null && !currentTrack.isLocal) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AlbumArtwork(
                            url = currentTrack.thumbnailUrl,
                            contentDescription = currentTrack.title,
                            cornerRadius = 10.dp,
                            modifier = Modifier.size(42.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.jam_starting_song_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldSuccess,
                            )
                            Text(
                                text = currentTrack.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Permissions
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.05f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = stringResource(R.string.jam_perm_guests_add_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Text(
                                text = stringResource(R.string.jam_perm_guests_add_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.65f),
                            )
                        }
                        Switch(
                            checked = guestsCanAdd,
                            onCheckedChange = { guestsCanAdd = it },
                            modifier = Modifier.testTag("jam_create_guests_add_switch"),
                        )
                    }
                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = stringResource(R.string.jam_perm_codj_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Text(
                                text = stringResource(R.string.jam_perm_codj_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.65f),
                            )
                        }
                        Switch(
                            checked = guestsCanControl,
                            onCheckedChange = { guestsCanControl = it },
                            modifier = Modifier.testTag("jam_create_codj_switch"),
                        )
                    }
                }
            }

            if (friendships.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.jam_invite_friends_optional),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(friendships, key = { it.id }) { friendship ->
                        val fUid = friendship.friendUid(currentUserId)
                        val fName = friendship.friendName(currentUserId)
                        val fPhoto = friendship.friendPhotoUrl(currentUserId)
                        val checked = selectedFriendUids.contains(fUid)
                        Surface(
                            onClick = {
                                selectedFriendUids = if (checked) {
                                    selectedFriendUids - fUid
                                } else {
                                    selectedFriendUids + fUid
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (checked) {
                                Color(0xFF7C3AED).copy(alpha = 0.25f)
                            } else {
                                Color.White.copy(alpha = 0.04f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                JamAvatarCircle(name = fName, photoUrl = fPhoto, sizeDp = 34)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = fName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isNowChecked ->
                                        selectedFriendUids = if (isNowChecked) {
                                            selectedFriendUids + fUid
                                        } else {
                                            selectedFriendUids - fUid
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onConfirmCreate(
                        roomName.trim().ifBlank { defaultRoomName },
                        selectedFriendUids.toList(),
                        guestsCanAdd,
                        guestsCanControl,
                    )
                },
                enabled = !isCreating,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF8B5CF6),
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("jam_confirm_create_button"),
            ) {
                if (isCreating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = stringResource(R.string.jam_start_as_host_cta),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupJamSongPickerSheet(
    searchResults: List<Track>,
    isSearching: Boolean,
    favoriteTracks: List<Track>,
    historyTracks: List<Track>,
    onSearch: (String) -> Unit,
    onSelectTrack: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Search, 1 = Favorites, 2 = History

    val onlineFavorites = remember(favoriteTracks) { favoriteTracks.filter { !it.isLocal } }
    val onlineHistory = remember(historyTracks) { historyTracks.filter { !it.isLocal } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF101322),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.jam_add_song_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                        tint = Color.White.copy(alpha = 0.7f),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("Search Online") },
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("Favorites (${onlineFavorites.size})") },
                )
                FilterChip(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    label = { Text("Recent") },
                )
            }

            if (selectedTab == 0) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.dual_earbud_search_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { if (query.isNotBlank()) onSearch(query.trim()) },
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { if (query.isNotBlank()) onSearch(query.trim()) },
                            modifier = Modifier.testTag("jam_picker_search_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.dual_earbud_search_action),
                                tint = Color(0xFFA78BFA),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("jam_picker_search_input"),
                )
            }

            val displayedTracks = when (selectedTab) {
                0 -> searchResults.filter { !it.isLocal }
                1 -> onlineFavorites
                else -> onlineHistory
            }

            if (selectedTab == 0 && isSearching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Color(0xFFA78BFA))
                }
            } else if (displayedTracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (selectedTab) {
                            0 -> stringResource(R.string.dual_earbud_empty_search)
                            1 -> stringResource(R.string.dual_earbud_empty_favorites)
                            else -> stringResource(R.string.dual_earbud_empty_history)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(displayedTracks, key = { "${selectedTab}_${it.id}" }) { track ->
                        Surface(
                            onClick = { onSelectTrack(track) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.06f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AlbumArtwork(
                                    url = track.thumbnailUrl,
                                    contentDescription = track.title,
                                    cornerRadius = 10.dp,
                                    modifier = Modifier.size(46.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF8B5CF6).copy(alpha = 0.28f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.jam_add_song_action),
                                        tint = Color(0xFFD8B4FE),
                                        modifier = Modifier.padding(8.dp).size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupJamMembersSheet(
    session: JamSession,
    currentUserId: String,
    friendships: List<Friendship>,
    onUpdatePermissions: (guestsCanAdd: Boolean, guestsCanControl: Boolean) -> Unit,
    onInviteFriends: (List<String>) -> Unit,
    onTransferHost: (String) -> Unit,
    onKickMember: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isHost = session.isHost(currentUserId)
    val invitableFriends = remember(friendships, session.memberUids, session.invitedUids) {
        friendships.filter { f ->
            val uid = f.friendUid(currentUserId)
            !session.memberUids.contains(uid) && !session.invitedUids.contains(uid)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF101322),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.jam_members_title, session.memberUids.size),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = if (isHost) {
                            stringResource(R.string.jam_host_controls_subtitle)
                        } else {
                            stringResource(R.string.jam_hosted_by_format, session.hostName)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFBBF24),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dual_earbud_close),
                        tint = Color.White.copy(alpha = 0.7f),
                    )
                }
            }

            if (isHost) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = stringResource(R.string.jam_perm_guests_add_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.jam_perm_guests_add_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                )
                            }
                            Switch(
                                checked = session.guestsCanAdd,
                                onCheckedChange = { next ->
                                    onUpdatePermissions(next, session.guestsCanControl)
                                },
                                modifier = Modifier.testTag("jam_host_guests_add_switch"),
                            )
                        }
                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = stringResource(R.string.jam_perm_codj_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.jam_perm_codj_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                )
                            }
                            Switch(
                                checked = session.guestsCanControl,
                                onCheckedChange = { next ->
                                    onUpdatePermissions(session.guestsCanAdd, next)
                                },
                                modifier = Modifier.testTag("jam_host_codj_switch"),
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(session.memberUids, key = { it }) { memberUid ->
                    val name = session.memberDisplayName(memberUid)
                    val photo = session.memberPhotos[memberUid]
                    val memberIsHost = memberUid == session.hostUid
                    val isMe = memberUid == currentUserId

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (memberIsHost) {
                            Color(0xFFF59E0B).copy(alpha = 0.14f)
                        } else {
                            Color.White.copy(alpha = 0.05f)
                        },
                        border = if (memberIsHost) {
                            BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.35f))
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
                        ) {
                            JamAvatarCircle(name = name, photoUrl = photo, sizeDp = 38)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = if (isMe) "$name (You)" else name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (memberIsHost) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color(0xFFFBBF24).copy(alpha = 0.22f),
                                        ) {
                                            Text(
                                                text = "HOST",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFFDE68A),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (memberIsHost) {
                                        "Controlling synchronized playback"
                                    } else if (session.guestsCanControl) {
                                        "Co-DJ • Synced live"
                                    } else {
                                        "Listening live"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.60f),
                                )
                            }

                            if (isHost && !memberIsHost) {
                                TextButton(
                                    onClick = { onTransferHost(memberUid) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = stringResource(R.string.jam_make_host),
                                        tint = Color(0xFFFBBF24),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.jam_make_host),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFFDE68A),
                                    )
                                }
                                IconButton(
                                    onClick = { onKickMember(memberUid) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonRemove,
                                        contentDescription = stringResource(R.string.jam_kick_member),
                                        tint = Color(0xFFF87171),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isHost && invitableFriends.isNotEmpty()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Text(
                    text = stringResource(R.string.jam_invite_more_friends),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 150.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(invitableFriends, key = { it.id }) { friendship ->
                        val fUid = friendship.friendUid(currentUserId)
                        val fName = friendship.friendName(currentUserId)
                        val fPhoto = friendship.friendPhotoUrl(currentUserId)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.05f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                JamAvatarCircle(name = fName, photoUrl = fPhoto, sizeDp = 32)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = fName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    onClick = { onInviteFriends(listOf(fUid)) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF8B5CF6).copy(alpha = 0.25f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PersonAdd,
                                            contentDescription = null,
                                            tint = Color(0xFFD8B4FE),
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "Invite",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JamAvatarCircle(
    name: String,
    photoUrl: String?,
    sizeDp: Int = 36,
    borderColor: Color = Color.White.copy(alpha = 0.24f),
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "J"
    Surface(
        shape = CircleShape,
        color = Color(0xFF312E81),
        border = BorderStroke(1.2.dp, borderColor),
        modifier = Modifier.size(sizeDp.dp),
    ) {
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .background(Color(0xFF4C1D95)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}
