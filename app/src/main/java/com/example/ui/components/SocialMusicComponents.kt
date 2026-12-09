package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.chat.Friendship
import com.example.data.cloud.ListeningPresence
import com.example.data.cloud.PublicPlaylist
import com.example.domain.model.Track
import com.example.ui.theme.EmeraldSuccess

@Composable
fun PlaylistVisibilityBadge(
    isPublic: Boolean,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (isPublic) {
        EmeraldSuccess.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)
    }
    val fgColor = if (isPublic) {
        EmeraldSuccess
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = if (isPublic) {
                stringResource(R.string.playlist_visibility_public)
            } else {
                stringResource(R.string.playlist_visibility_private)
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
        )
    }
}

/**
 * Horizontal live strip displaying each accepted friend's real-time listening status:
 * either the currently playing song (tappable to play immediately) or "Not listening right now".
 */
@Composable
fun FriendsListeningStrip(
    currentUserId: String,
    friendships: List<Friendship>,
    friendsListening: Map<String, ListeningPresence>,
    onPlayFriendSong: (ListeningPresence) -> Unit,
    onOpenFriendChat: (Friendship) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (friendships.isEmpty()) return

    // Show friends who are actively listening first, followed by friends not currently listening
    val sortedFriendships = remember(friendships, friendsListening, currentUserId) {
        val nowMs = System.currentTimeMillis()
        friendships.sortedByDescending { f ->
            val uid = f.friendUid(currentUserId)
            val presence = friendsListening[uid]
            if (presence?.isActivelyListeningNow(nowMs) == true) 1 else 0
        }
    }

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("friends_listening_strip"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(sortedFriendships, key = { it.id }) { friendship ->
            val friendUid = friendship.friendUid(currentUserId)
            val friendName = friendship.friendName(currentUserId)
            val friendPhoto = friendship.friendPhotoUrl(currentUserId)
            val presence = friendsListening[friendUid]
            val isListening = presence?.isActivelyListeningNow() == true

            AdaptiveGlassCard(
                cornerRadius = 18.dp,
                strongGlass = isListening,
                onClick = {
                    if (isListening && presence != null) {
                        onPlayFriendSong(presence)
                    } else {
                        onOpenFriendChat(friendship)
                    }
                },
                modifier = Modifier
                    .width(226.dp)
                    .testTag("friend_listening_card_$friendUid"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Friend Avatar with live green indicator ring when playing
                    Box(contentAlignment = Alignment.BottomEnd) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (isListening) 2.dp else 1.dp,
                                    color = if (isListening) {
                                        EmeraldSuccess
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape,
                                )
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!friendPhoto.isNullOrBlank()) {
                                AsyncImage(
                                    model = friendPhoto,
                                    contentDescription = friendName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = friendName.take(1).uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isListening) EmeraldSuccess else MaterialTheme.colorScheme.surfaceContainerHigh,
                                )
                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Rounded.GraphicEq else Icons.Rounded.HeadsetOff,
                                contentDescription = null,
                                tint = if (isListening) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = presence?.displayName?.ifBlank { friendName } ?: friendName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        if (isListening && presence != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = presence.trackTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldSuccess,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = presence.trackArtist.ifBlank { "Tap to play" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.friends_not_listening),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Tap to chat",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                            )
                        }
                    }

                    if (isListening && !presence?.trackThumbnailUrl.isNullOrBlank()) {
                        AlbumArtwork(
                            url = presence?.trackThumbnailUrl,
                            contentDescription = presence?.trackTitle.orEmpty(),
                            modifier = Modifier.size(40.dp),
                            cornerRadius = 8.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * YouTube Music-style square card for Community Public Playlists on Home & Library.
 */
@Composable
fun PublicPlaylistSquareCard(
    playlist: PublicPlaylist,
    onClick: () -> Unit,
    rankBadge: Int? = null,
    modifier: Modifier = Modifier,
) {
    val likesCount = playlist.effectiveLikesCount()
    val rankColor = when (rankBadge) {
        1 -> Color(0xFFFFD54F)
        2 -> Color(0xFFE0E7FF)
        3 -> Color(0xFFFFAB76)
        else -> EmeraldSuccess
    }

    Column(
        modifier = modifier
            .width(156.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
            .testTag("public_playlist_card_${playlist.id}"),
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            AlbumArtwork(
                url = playlist.effectiveCoverUrl(),
                contentDescription = playlist.name,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 16.dp,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (rankBadge != null) Icons.Rounded.LocalFireDepartment else Icons.Rounded.Public,
                        contentDescription = null,
                        tint = rankColor,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = if (rankBadge != null) "#$rankBadge" else "Public",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (rankBadge != null) rankColor else Color.White,
                    )
                }
            }

            if (likesCount > 0L || playlist.savesCount > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = Color(0xFFFF4D6D),
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = likesCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append("By ${playlist.creatorName}")
                append(" • ${playlist.trackCount} ${if (playlist.trackCount == 1L) "song" else "songs"}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Full-screen YouTube Music-style detail overlay for browsing, playing, or saving any Public Playlist.
 */
@Composable
fun PublicPlaylistDetailOverlay(
    playlist: PublicPlaylist,
    currentUserId: String?,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    onBack: () -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffleAll: (List<Track>) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onToggleLike: (PublicPlaylist) -> Unit,
    onSaveToLibrary: (PublicPlaylist) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val tracks = remember(playlist) { playlist.toDomainTracks() }
    val isOwnPlaylist = currentUserId != null && playlist.creatorUid == currentUserId
    val isLiked = playlist.isLikedBy(currentUserId)
    val likesCount = playlist.effectiveLikesCount()

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxSize()
            .testTag("public_playlist_detail_screen"),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(bottom = 128.dp),
        ) {
            item(key = "public_pl_top_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("public_playlist_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                    PlaylistVisibilityBadge(isPublic = true)
                    Spacer(modifier = Modifier.width(12.dp))
                }
            }

            item(key = "public_pl_hero") {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    val artSize = (maxWidth * 0.52f).coerceIn(136.dp, 204.dp)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(artSize)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.secondaryContainer,
                                        ),
                                    ),
                                ),
                        ) {
                            AlbumArtwork(
                                url = playlist.effectiveCoverUrl(),
                                contentDescription = playlist.name,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 22.dp,
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!playlist.creatorPhotoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = playlist.creatorPhotoUrl,
                                    contentDescription = playlist.creatorName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape),
                                )
                            }
                            Text(
                                text = "By ${playlist.creatorName} • ${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!playlist.description.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = playlist.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = { onPlayAll(tracks) },
                                enabled = tracks.isNotEmpty(),
                                modifier = Modifier.testTag("public_playlist_play_all"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Play")
                            }
                            FilledTonalButton(
                                onClick = { onShuffleAll(tracks) },
                                enabled = tracks.isNotEmpty(),
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Shuffle")
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { onToggleLike(playlist) },
                                enabled = !currentUserId.isNullOrBlank(),
                                modifier = Modifier.testTag("public_playlist_like_button"),
                            ) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like playlist",
                                    tint = if (isLiked) Color(0xFFFF4D6D) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (likesCount > 0L) {
                                        "${if (isLiked) "Liked" else "Like"} ($likesCount)"
                                    } else {
                                        if (isLiked) "Liked" else "Like"
                                    },
                                )
                            }
                            if (!isOwnPlaylist && tracks.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onSaveToLibrary(playlist) },
                                    modifier = Modifier.testTag("public_playlist_save_button"),
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (playlist.savesCount > 0L) {
                                            "${stringResource(R.string.public_playlist_save)} (${playlist.savesCount})"
                                        } else {
                                            stringResource(R.string.public_playlist_save)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                item(key = "public_pl_empty") {
                    Text(
                        text = "The creator hasn't added online songs to this public playlist yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                    )
                }
            } else {
                items(tracks, key = { "pub_${playlist.id}_${it.id}" }) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = track.id == currentPlayingId,
                        isFavorite = favoriteIds.contains(track.id),
                        isDownloaded = downloadedIds.contains(track.id),
                        onClick = { onTrackClick(track, tracks) },
                        onMoreClick = { onTrackMoreClick(track) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}
