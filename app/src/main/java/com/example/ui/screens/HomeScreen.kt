package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.chat.Friendship
import com.example.commute.CommuteAlarmState
import com.example.commute.formatCommuteDistance
import com.example.commute.formatCommuteEta
import com.example.data.cloud.ListeningPresence
import androidx.compose.ui.text.font.FontWeight
import com.example.data.cloud.PublicPlaylist
import com.example.data.update.UpdateCheckResult
import com.example.domain.model.AutoVibePlaylist
import com.example.domain.model.Track
import com.example.jam.JamSession
import com.example.ui.components.AdaptiveGlassCard
import com.example.ui.components.AlbumArtwork
import com.example.ui.components.FriendsListeningStrip
import com.example.ui.components.LiveActiveUsersBadge
import com.example.ui.components.LocalBottomDockClearance
import com.example.ui.components.LocalGlassUiEnabled
import com.example.ui.components.PublicPlaylistSquareCard
import com.example.ui.components.TrackRowItem
import com.example.ui.components.TrackSquareCard
import com.example.ui.components.VibeMixCarouselCard
import com.example.ui.components.liquidGlass
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.HomeMood
import com.example.ui.viewmodel.HomeUiState

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    recentHistory: List<Track>,
    currentUserId: String?,
    friendships: List<Friendship>,
    friendsListening: Map<String, ListeningPresence>,
    publicPlaylists: List<PublicPlaylist>,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    updateState: UpdateCheckResult,
    commuteAlarmState: CommuteAlarmState,
    onRefresh: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCommuteAlarm: () -> Unit,
    onOpenUpdateBanner: () -> Unit,
    onSelectMood: (HomeMood) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onPlayFriendSong: (ListeningPresence) -> Unit,
    onOpenFriendChat: (Friendship) -> Unit,
    onOpenPublicPlaylist: (PublicPlaylist) -> Unit,
    onOpenWrapped: () -> Unit = {},
    onOpenSongFinder: () -> Unit = {},
    isDualEarbudPlaying: Boolean = false,
    onOpenDualEarbud: () -> Unit = {},
    activeJamSession: JamSession? = null,
    availableFriendJamsCount: Int = 0,
    onOpenGroupJam: () -> Unit = {},
    liveActiveUsersCount: Int? = null,
    autoVibePlaylists: List<AutoVibePlaylist> = emptyList(),
    onOpenVibeMix: (AutoVibePlaylist) -> Unit = {},
    onPlayVibeMix: (AutoVibePlaylist) -> Unit = {},
    onOpenIsrcFinder: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val bottomDockClearance = LocalBottomDockClearance.current
    val listState = rememberLazyListState()
    var isHeaderToolsExpanded by rememberSaveable { mutableStateOf(false) }

    // Auto-collapse the floating quick-tools pill when scrolling so the hero banner stays clean
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && isHeaderToolsExpanded) {
            isHeaderToolsExpanded = false
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = PaddingValues(bottom = 24.dp + bottomDockClearance),
    ) {
        // Festive New Year JH Music Hero Header
        item(key = "hero_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 256.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.img_new_year_hero_banner),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            // Smooth bottom opacity fade so the banner melts naturally into the app background
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.Black,
                                        0.48f to Color.Black,
                                        0.66f to Color.Black.copy(alpha = 0.80f),
                                        0.80f to Color.Black.copy(alpha = 0.38f),
                                        0.91f to Color.Black.copy(alpha = 0.12f),
                                        1.00f to Color.Transparent,
                                    ),
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
                // Gentle top-only veil for status bar and quick-tools contrast without darkening the banner art
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color(0xFF070B16).copy(alpha = 0.28f),
                                    0.22f to Color(0xFF070B16).copy(alpha = 0.08f),
                                    0.44f to Color.Transparent,
                                    1.00f to Color.Transparent,
                                ),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Clean icon-only JH Music brand mark on Home screen
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF040A16),
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.24f)),
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .size(46.dp)
                                .testTag("home_brand_icon"),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.img_jh_logo_1797057362162),
                                contentDescription = stringResource(R.string.app_name),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // Collapsible Frosted-Glass Quick-Tools Capsule — stays neatly folded so the banner shines
                        val jamHighlight = activeJamSession != null || availableFriendJamsCount > 0
                        val hasAnyActiveFeature = jamHighlight || isDualEarbudPlaying || commuteAlarmState.isActive
                        val toolsPillShape = RoundedCornerShape(24.dp)

                        Surface(
                            shape = toolsPillShape,
                            color = Color(0xFF0A1020).copy(alpha = if (isHeaderToolsExpanded) 0.80f else 0.52f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isHeaderToolsExpanded) {
                                    Color.White.copy(alpha = 0.26f)
                                } else {
                                    Color.White.copy(alpha = 0.20f)
                                },
                            ),
                            shadowElevation = if (isHeaderToolsExpanded) 12.dp else 6.dp,
                            modifier = Modifier
                                .padding(start = 10.dp)
                                .then(
                                    if (glassEnabled) {
                                        Modifier.liquidGlass(shape = toolsPillShape, strong = isHeaderToolsExpanded)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
                            ) {
                                AnimatedVisibility(
                                    visible = isHeaderToolsExpanded,
                                    enter = expandHorizontally(
                                        expandFrom = Alignment.End,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    ) + fadeIn(),
                                    exit = shrinkHorizontally(
                                        shrinkTowards = Alignment.End,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ) + fadeOut(),
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .horizontalScroll(rememberScrollState())
                                            .padding(start = 2.dp, end = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenGroupJam()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (activeJamSession != null) {
                                                        Color(0xFF8B5CF6).copy(alpha = 0.90f)
                                                    } else if (availableFriendJamsCount > 0) {
                                                        Color(0xFF7C3AED).copy(alpha = 0.72f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                )
                                                .testTag("home_group_jam_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Groups,
                                                contentDescription = stringResource(R.string.jam_title),
                                                tint = if (jamHighlight) Color.White else Color(0xFFD8B4FE),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenDualEarbud()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isDualEarbudPlaying) {
                                                        Color(0xFF38BDF8).copy(alpha = 0.90f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                )
                                                .testTag("home_dual_earbud_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Headphones,
                                                contentDescription = stringResource(R.string.dual_earbud_title),
                                                tint = if (isDualEarbudPlaying) Color(0xFF06101B) else Color(0xFF38BDF8),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenWrapped()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("home_wrapped_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.BarChart,
                                                contentDescription = stringResource(R.string.jh_wrapped_title),
                                                tint = Color(0xFF86EFAC),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenCommuteAlarm()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (commuteAlarmState.isActive) {
                                                        EmeraldSuccess.copy(alpha = 0.85f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                )
                                                .testTag("home_commute_alarm_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DirectionsBus,
                                                contentDescription = stringResource(R.string.commute_title),
                                                tint = if (commuteAlarmState.isActive) Color.Black else Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenIsrcFinder()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("home_isrc_finder_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tag,
                                                contentDescription = "Instagram ISRC Finder",
                                                tint = Color(0xFFF472B6),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onRefresh()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("home_refresh_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = stringResource(R.string.home_refresh),
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                isHeaderToolsExpanded = false
                                                onOpenSettings()
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("home_settings_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Settings,
                                                contentDescription = stringResource(R.string.settings_title),
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }

                                Box(contentAlignment = Alignment.Center) {
                                    IconButton(
                                        onClick = { isHeaderToolsExpanded = !isHeaderToolsExpanded },
                                        modifier = Modifier
                                            .size(42.dp)
                                            .testTag("home_quick_tools_toggle"),
                                    ) {
                                        Icon(
                                            imageVector = if (isHeaderToolsExpanded) Icons.Rounded.Close else Icons.Rounded.Apps,
                                            contentDescription = stringResource(
                                                if (isHeaderToolsExpanded) {
                                                    R.string.home_quick_tools_close
                                                } else {
                                                    R.string.home_quick_tools_open
                                                },
                                            ),
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    if (!isHeaderToolsExpanded && hasAnyActiveFeature) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 7.dp, end = 7.dp)
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        activeJamSession != null -> Color(0xFFA78BFA)
                                                        isDualEarbudPlaying -> Color(0xFF38BDF8)
                                                        else -> EmeraldSuccess
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Compact live active users count tucked cleanly in top-right corner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 32.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        LiveActiveUsersBadge(
                            activeCount = liveActiveUsersCount,
                            onClickWhenSignedOut = onOpenSettings,
                        )
                    }

                    // Quick search pill cue inside hero
                    val searchPillShape = RoundedCornerShape(26.dp)
                    Surface(
                        onClick = onOpenSearch,
                        shape = searchPillShape,
                        color = if (glassEnabled) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(
                                if (glassEnabled) {
                                    Modifier.liquidGlass(shape = searchPillShape, strong = true)
                                } else {
                                    Modifier
                                },
                            )
                            .testTag("home_search_pill"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.search_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalIconButton(
                                onClick = onOpenSongFinder,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    contentColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("home_song_finder_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = stringResource(R.string.song_finder_title),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Group Jam Banner (shown while hosting/participating in a Jam OR when a friend invited you)
        if (activeJamSession != null || availableFriendJamsCount > 0) {
            item(key = "group_jam_live_banner") {
                val isHosting = activeJamSession?.isHost(currentUserId) == true
                val titleText = if (activeJamSession != null) {
                    stringResource(
                        if (isHosting) R.string.jam_home_banner_live_host else R.string.jam_home_banner_live_guest,
                        activeJamSession.name,
                        activeJamSession.memberUids.size,
                    )
                } else {
                    "Live Group Jam ($availableFriendJamsCount active)"
                }
                val subtitleText = if (activeJamSession != null) {
                    if (activeJamSession.currentTrackTitle.isNotBlank()) {
                        "♪ ${activeJamSession.currentTrackTitle} • Code ${activeJamSession.roomCode}"
                    } else {
                        stringResource(R.string.jam_home_banner_tap_open)
                    }
                } else {
                    "Your friends are jamming live — tap to join & add songs together!"
                }
                Surface(
                    onClick = onOpenGroupJam,
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF4C1D95).copy(alpha = 0.58f),
                    border = BorderStroke(
                        1.dp,
                        if (isHosting) Color(0xFFFBBF24).copy(alpha = 0.55f) else Color(0xFFA78BFA).copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("home_group_jam_live_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF8B5CF6).copy(alpha = 0.45f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = if (isHosting) Color(0xFFFDE68A) else Color.White,
                                modifier = Modifier.padding(8.dp).size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE9D5FF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Live Commute Stop Alarm Tracking Banner (shown while tracking a bus/train stop)
        if (commuteAlarmState.isActive && commuteAlarmState.targetStop != null) {
            item(key = "commute_active_banner") {
                val distText = commuteAlarmState.currentDistanceMeters?.let { formatCommuteDistance(it) }
                    ?: "Locating GPS…"
                val eta = formatCommuteEta(
                    commuteAlarmState.currentDistanceMeters,
                    commuteAlarmState.speedMetersPerSecond,
                )
                Surface(
                    onClick = onOpenCommuteAlarm,
                    shape = RoundedCornerShape(18.dp),
                    color = EmeraldSuccess.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("home_commute_active_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsBus,
                            contentDescription = null,
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stop Alarm: ${commuteAlarmState.targetStop.name}",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append("$distText away")
                                    if (eta != null) append(" • ~$eta")
                                    append(" • Auto-pause at ${commuteAlarmState.triggerRadiusMeters}m")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = EmeraldSuccess,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Update Available Banner (shown when a newer version is published)
        if (updateState is UpdateCheckResult.Available) {
            item(key = "update_available_banner") {
                Surface(
                    onClick = onOpenUpdateBanner,
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                    border = BorderStroke(
                        width = 1.dp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f),
                            ),
                        ),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("home_update_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.tertiary,
                                        ),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "JH Music v${updateState.info.latestVersionName} Ready",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Tap to see what's new & update",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Text(
                                text = "NEW",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        // Mood & Genre Quick Chips (YouTube Music style)
        item(key = "mood_chips") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("home_mood_chips"),
            ) {
                items(HomeMood.entries, key = { it.name }) { mood ->
                    val selected = homeState.selectedMood == mood
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectMood(mood) },
                        label = { Text(mood.label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("mood_chip_${mood.name.lowercase()}"),
                    )
                }
            }
        }

        // If a specific Mood / Genre chip is active, display its live curated tracks
        if (homeState.selectedMood != HomeMood.ALL) {
            item(key = "mood_header") {
                val (headerTitle, headerSubtitle) = when (homeState.selectedMood) {
                    HomeMood.NEW_RELEASES -> "New Releases" to "Latest singles & videos dropped today and this week"
                    HomeMood.SINHALA -> "Sinhala New & Trending" to "Brand-new Sinhala releases & trending hits"
                    else -> "${homeState.selectedMood.label} Mix" to "Hand-picked YouTube Music tracks for your vibe"
                }
                SectionHeader(
                    title = headerTitle,
                    subtitle = headerSubtitle,
                )
            }
            if (homeState.isMoodLoading) {
                item(key = "mood_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (homeState.moodTracks.isEmpty()) {
                item(key = "mood_empty") {
                    Text(
                        text = "No tracks loaded for ${homeState.selectedMood.label}. Tap again to retry.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                }
            } else {
                itemsIndexed(
                    items = homeState.moodTracks,
                    key = { idx, track -> "mood_${homeState.selectedMood.name}_${idx}_${track.id}" },
                ) { _, track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = track.id == currentPlayingId,
                        isFavorite = favoriteIds.contains(track.id),
                        isDownloaded = downloadedIds.contains(track.id),
                        onClick = { onTrackClick(track, homeState.moodTracks) },
                        onMoreClick = { onTrackMoreClick(track) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
            return@LazyColumn
        }

        // Friends Live Listening Activity Strip (Accepted Friends Only)
        if (!currentUserId.isNullOrBlank() && friendships.isNotEmpty()) {
            item(key = "friends_listening_header") {
                SectionHeader(
                    title = stringResource(R.string.friends_listening_title),
                    subtitle = stringResource(R.string.friends_listening_subtitle),
                )
            }
            item(key = "friends_listening_row") {
                FriendsListeningStrip(
                    currentUserId = currentUserId,
                    friendships = friendships,
                    friendsListening = friendsListening,
                    onPlayFriendSong = onPlayFriendSong,
                    onOpenFriendChat = onOpenFriendChat,
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }

        // Community Public Playlists Shelf (YouTube Music style)
        if (publicPlaylists.isNotEmpty()) {
            item(key = "public_playlists_header") {
                SectionHeader(
                    title = stringResource(R.string.public_playlists_title),
                    subtitle = stringResource(R.string.public_playlists_subtitle),
                )
            }
            item(key = "public_playlists_carousel") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.testTag("home_public_playlists_row"),
                ) {
                    itemsIndexed(publicPlaylists.take(15), key = { _, it -> "home_pub_pl_${it.id}" }) { idx, playlist ->
                        PublicPlaylistSquareCard(
                            playlist = playlist,
                            rankBadge = if (idx < 3) idx + 1 else null,
                            onClick = { onOpenPublicPlaylist(playlist) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        // Auto-Generated Vibe Playlists built from the user's listening vibes & previously played songs
        if (autoVibePlaylists.isNotEmpty()) {
            item(key = "vibe_mixes_header") {
                SectionHeader(
                    title = stringResource(R.string.vibe_mixes_title),
                    subtitle = stringResource(R.string.vibe_mixes_subtitle),
                )
            }
            item(key = "vibe_mixes_carousel") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.testTag("home_vibe_mixes_row"),
                ) {
                    items(autoVibePlaylists, key = { "vibe_card_${it.id}" }) { vibeMix ->
                        VibeMixCarouselCard(
                            vibeMix = vibeMix,
                            onClick = { onOpenVibeMix(vibeMix) },
                            onQuickPlay = { onPlayVibeMix(vibeMix) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Recently Played — Compact 2x3 Grid (up to 6 recent songs visible at a glance)
        if (recentHistory.isNotEmpty()) {
            val topSixRecent = recentHistory.take(6)
            item(key = "recent_header") {
                SectionHeader(
                    title = stringResource(R.string.home_recently_played),
                    subtitle = "Last ${topSixRecent.size} played • Jump right back in",
                )
            }
            item(key = "recent_grid_6") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("home_recent_grid"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    topSixRecent.chunked(2).forEach { rowPair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowPair.forEach { track ->
                                RecentCompactGridTile(
                                    track = track,
                                    isPlaying = track.id == currentPlayingId,
                                    onClick = { onTrackClick(track, recentHistory) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowPair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Personalized Suggestions matching the style/type of the previously played song
        val seedTrack = homeState.similarSeedTrack
        if (seedTrack != null && (homeState.isSimilarLoading || homeState.similarTracks.isNotEmpty())) {
            item(key = "similar_header") {
                SectionHeader(
                    title = "Similar to ${seedTrack.title}",
                    subtitle = "More songs matching ${seedTrack.artist}'s vibe",
                )
            }
            if (homeState.isSimilarLoading && homeState.similarTracks.isEmpty()) {
                item(key = "similar_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = homeState.similarTracks.take(8),
                    key = { idx, track -> "similar_${seedTrack.id}_${idx}_${track.id}" },
                ) { _, track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = track.id == currentPlayingId,
                        isFavorite = favoriteIds.contains(track.id),
                        isDownloaded = downloadedIds.contains(track.id),
                        onClick = { onTrackClick(track, homeState.similarTracks) },
                        onMoreClick = { onTrackMoreClick(track) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                item(key = "similar_spacer") {
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }

        // Loading / Error / Online YouTube Music Sections
        when {
            homeState.isLoading && homeState.sections.isEmpty() -> {
                item(key = "home_loading") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Curating YouTube Music picks…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            homeState.sections.isEmpty() && homeState.errorMessage != null -> {
                item(key = "home_error") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = homeState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("home_retry_button"),
                            ) {
                                Text(stringResource(R.string.home_retry))
                            }
                        }
                    }
                }
            }

            else -> {
                homeState.sections.forEachIndexed { sectionIndex, section ->
                    item(key = "section_header_$sectionIndex") {
                        SectionHeader(
                            title = section.title,
                            subtitle = section.subtitle,
                        )
                    }
                    if (sectionIndex == 0) {
                        // First section rendered as rich editorial track rows for instant one-tap playback
                        itemsIndexed(
                            items = section.tracks.take(8),
                            key = { idx, track -> "qp_${sectionIndex}_${idx}_${track.id}" },
                        ) { _, track ->
                            TrackRowItem(
                                track = track,
                                isPlaying = track.id == currentPlayingId,
                                isFavorite = favoriteIds.contains(track.id),
                                isDownloaded = downloadedIds.contains(track.id),
                                onClick = { onTrackClick(track, section.tracks) },
                                onMoreClick = { onTrackMoreClick(track) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                        item(key = "spacer_$sectionIndex") {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    } else {
                        // Subsequent shelves rendered as horizontal square art carousels
                        item(key = "carousel_$sectionIndex") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(
                                    items = section.tracks,
                                    key = { idx, track -> "card_${sectionIndex}_${idx}_${track.id}" },
                                ) { _, track ->
                                    TrackSquareCard(
                                        track = track,
                                        isPlaying = track.id == currentPlayingId,
                                        onClick = { onTrackClick(track, section.tracks) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentCompactGridTile(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AdaptiveGlassCard(
        cornerRadius = 14.dp,
        strongGlass = isPlaying,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 56.dp)
            .testTag("recent_grid_tile_${track.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArtwork(
                url = track.thumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(56.dp),
                cornerRadius = 12.dp,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String = "",
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
