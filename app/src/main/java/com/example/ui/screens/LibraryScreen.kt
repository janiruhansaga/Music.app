package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.PlaylistWithSongs
import com.example.data.spotify.SpotifyImportProgress
import com.example.domain.model.Track
import com.example.ui.components.AlbumArtwork
import com.example.ui.components.TrackRowItem
import com.example.ui.viewmodel.LibraryUiState

enum class LibrarySection(val labelRes: Int) {
    PLAYLISTS(R.string.library_tab_playlists),
    FAVORITES(R.string.library_tab_favorites),
    DOWNLOADS(R.string.library_tab_downloads),
    LOCAL(R.string.library_tab_local),
    HISTORY(R.string.library_tab_history),
}

@Composable
fun LibraryScreen(
    libraryState: LibraryUiState,
    currentPlayingId: String?,
    spotifyImportProgress: SpotifyImportProgress?,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onPlayQueue: (List<Track>, Int) -> Unit,
    onCreatePlaylist: (String, String) -> Unit,
    onRenamePlaylist: (Long, String, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveFromPlaylist: (Long, String) -> Unit,
    onScanLocalAudio: () -> Unit,
    onClearHistory: () -> Unit,
    onStartSpotifyImport: (String) -> Unit,
    onDismissSpotifyImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeSection by remember { mutableStateOf(LibrarySection.PLAYLISTS) }
    var selectedPlaylistId by remember { mutableStateOf<Long?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistWithSongs?>(null) }
    var showSpotifyDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) onScanLocalAudio()
    }

    LaunchedEffect(activeSection, hasAudioPermission) {
        if (activeSection == LibrarySection.LOCAL && hasAudioPermission && libraryState.localTracks.isEmpty()) {
            onScanLocalAudio()
        }
    }

    val selectedPlaylist = libraryState.playlists.find { it.playlist.playlistId == selectedPlaylistId }
    if (selectedPlaylist != null) {
        BackHandler { selectedPlaylistId = null }
        PlaylistDetailView(
            playlistWithSongs = selectedPlaylist,
            currentPlayingId = currentPlayingId,
            favoriteIds = libraryState.favoriteIds,
            downloadedIds = libraryState.downloadedIds,
            onBack = { selectedPlaylistId = null },
            onPlayAll = { tracks -> if (tracks.isNotEmpty()) onPlayQueue(tracks, 0) },
            onShuffleAll = { tracks -> if (tracks.isNotEmpty()) onPlayQueue(tracks.shuffled(), 0) },
            onTrackClick = onTrackClick,
            onTrackMoreClick = onTrackMoreClick,
            onRemoveSong = { songId -> onRemoveFromPlaylist(selectedPlaylist.playlist.playlistId, songId) },
            onEditPlaylist = { editingPlaylist = selectedPlaylist },
            onDeletePlaylist = {
                onDeletePlaylist(selectedPlaylist.playlist.playlistId)
                selectedPlaylistId = null
            },
            modifier = modifier,
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("library_screen"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { showSpotifyDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("import_spotify_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.library_import_spotify),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    IconButton(
                        onClick = { showCreatePlaylistDialog = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("create_playlist_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.library_new_playlist),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(LibrarySection.entries) { section ->
                    FilterChip(
                        selected = activeSection == section,
                        onClick = { activeSection = section },
                        label = { Text(stringResource(section.labelRes)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("library_tab_${section.name.lowercase()}"),
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeSection) {
                    LibrarySection.PLAYLISTS -> PlaylistsTabContent(
                        playlists = libraryState.playlists,
                        onPlaylistClick = { selectedPlaylistId = it.playlist.playlistId },
                        onCreatePlaylist = { showCreatePlaylistDialog = true },
                        onImportSpotify = { showSpotifyDialog = true },
                    )

                    LibrarySection.FAVORITES -> TrackListTabContent(
                        tracks = libraryState.favorites,
                        emptyMessage = stringResource(R.string.library_no_favorites),
                        currentPlayingId = currentPlayingId,
                        favoriteIds = libraryState.favoriteIds,
                        downloadedIds = libraryState.downloadedIds,
                        onTrackClick = onTrackClick,
                        onTrackMoreClick = onTrackMoreClick,
                        onPlayAll = { onPlayQueue(libraryState.favorites, 0) },
                    )

                    LibrarySection.DOWNLOADS -> TrackListTabContent(
                        tracks = libraryState.downloads,
                        emptyMessage = stringResource(R.string.library_no_downloads),
                        currentPlayingId = currentPlayingId,
                        favoriteIds = libraryState.favoriteIds,
                        downloadedIds = libraryState.downloadedIds,
                        onTrackClick = onTrackClick,
                        onTrackMoreClick = onTrackMoreClick,
                        onPlayAll = { onPlayQueue(libraryState.downloads, 0) },
                    )

                    LibrarySection.LOCAL -> LocalAudioTabContent(
                        hasPermission = hasAudioPermission,
                        isScanning = libraryState.isScanningLocal,
                        tracks = libraryState.localTracks,
                        currentPlayingId = currentPlayingId,
                        favoriteIds = libraryState.favoriteIds,
                        downloadedIds = libraryState.downloadedIds,
                        onRequestPermission = { audioPermissionLauncher.launch(audioPermission) },
                        onScanNow = onScanLocalAudio,
                        onTrackClick = onTrackClick,
                        onTrackMoreClick = onTrackMoreClick,
                    )

                    LibrarySection.HISTORY -> TrackListTabContent(
                        tracks = libraryState.history,
                        emptyMessage = stringResource(R.string.library_no_history),
                        currentPlayingId = currentPlayingId,
                        favoriteIds = libraryState.favoriteIds,
                        downloadedIds = libraryState.downloadedIds,
                        onTrackClick = onTrackClick,
                        onTrackMoreClick = onTrackMoreClick,
                        onPlayAll = { onPlayQueue(libraryState.history, 0) },
                        secondaryActionLabel = if (libraryState.history.isNotEmpty()) "Clear" else null,
                        onSecondaryAction = onClearHistory,
                    )
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        PlaylistEditorDialog(
            title = stringResource(R.string.playlist_create_title),
            initialName = "",
            initialDescription = "",
            confirmLabel = stringResource(R.string.playlist_create_action),
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name, desc ->
                onCreatePlaylist(name, desc)
                showCreatePlaylistDialog = false
            },
        )
    }

    editingPlaylist?.let { target ->
        PlaylistEditorDialog(
            title = stringResource(R.string.playlist_rename),
            initialName = target.playlist.name,
            initialDescription = target.playlist.description,
            confirmLabel = stringResource(R.string.save),
            onDismiss = { editingPlaylist = null },
            onConfirm = { name, desc ->
                onRenamePlaylist(target.playlist.playlistId, name, desc)
                editingPlaylist = null
            },
        )
    }

    if (showSpotifyDialog || spotifyImportProgress != null) {
        SpotifyImportDialog(
            progress = spotifyImportProgress,
            onDismiss = {
                showSpotifyDialog = false
                onDismissSpotifyImport()
            },
            onStartImport = { url -> onStartSpotifyImport(url) },
        )
    }
}

@Composable
private fun PlaylistsTabContent(
    playlists: List<PlaylistWithSongs>,
    onPlaylistClick: (PlaylistWithSongs) -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportSpotify: () -> Unit,
) {
    if (playlists.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.library_no_playlists),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onCreatePlaylist) {
                    Text(stringResource(R.string.library_new_playlist))
                }
                OutlinedButton(onClick = onImportSpotify) {
                    Text(stringResource(R.string.library_import_spotify))
                }
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(playlists, key = { it.playlist.playlistId }) { entry ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlaylistClick(entry) }
                    .testTag("playlist_card_${entry.playlist.playlistId}"),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AlbumArtwork(
                        url = entry.playlist.coverUrl ?: entry.songs.firstOrNull()?.thumbnailUrl,
                        contentDescription = entry.playlist.name,
                        modifier = Modifier.size(60.dp),
                        cornerRadius = 12.dp,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "${entry.songs.size} ${if (entry.songs.size == 1) "track" else "tracks"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (entry.playlist.description.isNotBlank()) {
                            Text(
                                text = entry.playlist.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackListTabContent(
    tracks: List<Track>,
    emptyMessage: String,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onPlayAll: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    if (tracks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 128.dp),
    ) {
        item(key = "header_actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onPlayAll) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Play all (${tracks.size})")
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    TextButton(onClick = onSecondaryAction) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
        items(tracks, key = { it.id }) { track ->
            TrackRowItem(
                track = track,
                isPlaying = track.id == currentPlayingId,
                isFavorite = favoriteIds.contains(track.id),
                isDownloaded = downloadedIds.contains(track.id),
                onClick = { onTrackClick(track, tracks) },
                onMoreClick = { onTrackMoreClick(track) },
            )
        }
    }
}

@Composable
private fun LocalAudioTabContent(
    hasPermission: Boolean,
    isScanning: Boolean,
    tracks: List<Track>,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    onRequestPermission: () -> Unit,
    onScanNow: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
) {
    if (!hasPermission) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.library_local_permission_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onRequestPermission,
                modifier = Modifier.testTag("grant_audio_permission_button"),
            ) {
                Text(stringResource(R.string.library_grant_audio_permission))
            }
        }
        return
    }

    if (isScanning) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 128.dp),
    ) {
        item(key = "local_scan_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${tracks.size} audio files found",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onScanNow,
                    modifier = Modifier.testTag("rescan_local_audio_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.library_scan_device))
                }
            }
        }

        if (tracks.isEmpty()) {
            item(key = "local_empty") {
                Text(
                    text = stringResource(R.string.library_no_local_files),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                )
            }
        } else {
            items(tracks, key = { it.id }) { track ->
                TrackRowItem(
                    track = track,
                    isPlaying = track.id == currentPlayingId,
                    isFavorite = favoriteIds.contains(track.id),
                    isDownloaded = downloadedIds.contains(track.id),
                    onClick = { onTrackClick(track, tracks) },
                    onMoreClick = { onTrackMoreClick(track) },
                )
            }
        }
    }
}

@Composable
private fun PlaylistDetailView(
    playlistWithSongs: PlaylistWithSongs,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    onBack: () -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffleAll: (List<Track>) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onRemoveSong: (String) -> Unit,
    onEditPlaylist: () -> Unit,
    onDeletePlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tracks = remember(playlistWithSongs) { playlistWithSongs.songs.map { it.toDomain() } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("playlist_detail_screen"),
        contentPadding = PaddingValues(bottom = 128.dp),
    ) {
        item(key = "playlist_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                Row {
                    IconButton(
                        onClick = onEditPlaylist,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.playlist_rename))
                    }
                    IconButton(
                        onClick = onDeletePlaylist,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.playlist_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        item(key = "playlist_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AlbumArtwork(
                    url = playlistWithSongs.playlist.coverUrl ?: tracks.firstOrNull()?.thumbnailUrl,
                    contentDescription = playlistWithSongs.playlist.name,
                    modifier = Modifier.size(180.dp),
                    cornerRadius = 20.dp,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = playlistWithSongs.playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                if (playlistWithSongs.playlist.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = playlistWithSongs.playlist.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onPlayAll(tracks) }, enabled = tracks.isNotEmpty()) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play")
                    }
                    FilledTonalButton(onClick = { onShuffleAll(tracks) }, enabled = tracks.isNotEmpty()) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item(key = "empty_playlist") {
                Text(
                    text = "No songs in this playlist yet. Use the menu on any song to add it here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                )
            }
        } else {
            items(tracks, key = { it.id }) { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackRowItem(
                        track = track,
                        isPlaying = track.id == currentPlayingId,
                        isFavorite = favoriteIds.contains(track.id),
                        isDownloaded = downloadedIds.contains(track.id),
                        onClick = { onTrackClick(track, tracks) },
                        onMoreClick = { onTrackMoreClick(track) },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onRemoveSong(track.id) },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RemoveCircleOutline,
                            contentDescription = "Remove from playlist",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistEditorDialog(
    title: String,
    initialName: String,
    initialDescription: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.playlist_name_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_name_input"),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.playlist_description_hint)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, description) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("playlist_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SpotifyImportDialog(
    progress: SpotifyImportProgress?,
    onDismiss: () -> Unit,
    onStartImport: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.spotify_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (progress) {
                    null -> {
                        Text(
                            text = "Paste any public Spotify playlist link. Hidara parses track names on-device and matches playable audio on YouTube Music.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            placeholder = { Text(stringResource(R.string.spotify_url_hint)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("spotify_url_input"),
                        )
                    }

                    SpotifyImportProgress.ParsingPlaylist -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Text("Reading public Spotify playlist…")
                        }
                    }

                    is SpotifyImportProgress.MatchingTracks -> {
                        Text(
                            text = "Matching \"${progress.playlistName}\"",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        LinearProgressIndicator(
                            progress = {
                                if (progress.total > 0) progress.processed.toFloat() / progress.total.toFloat() else 0f
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${progress.processed} / ${progress.total} processed • ${progress.matchedCount} matched",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is SpotifyImportProgress.Completed -> {
                        Text(
                            text = "Saved \"${progress.playlistName}\" with ${progress.matchedTracks.size} of ${progress.totalRequested} tracks!",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    is SpotifyImportProgress.Failed -> {
                        Text(
                            text = progress.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (progress) {
                null -> Button(
                    onClick = { onStartImport(url) },
                    enabled = url.isNotBlank(),
                    modifier = Modifier.testTag("spotify_import_confirm"),
                ) {
                    Text(stringResource(R.string.spotify_import_action))
                }
                is SpotifyImportProgress.Completed,
                is SpotifyImportProgress.Failed,
                -> Button(onClick = onDismiss) {
                    Text("Done")
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (progress !is SpotifyImportProgress.Completed) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
