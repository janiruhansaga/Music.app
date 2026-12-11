package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.ArtistItem
import com.example.domain.model.Track
import com.example.ui.components.ArtistRowItem
import com.example.ui.components.LocalBottomDockClearance
import com.example.ui.components.TrackRowItem
import com.example.ui.viewmodel.LibraryUiState
import java.util.Locale

data class LibraryArtistGroup(
    val artist: ArtistItem,
    val tracks: List<Track>,
)

fun buildLibraryArtistGroups(libraryState: LibraryUiState): List<LibraryArtistGroup> {
    val allUniqueTracks = LinkedHashMap<String, Track>()
    libraryState.favorites.forEach { allUniqueTracks.putIfAbsent(it.id, it) }
    libraryState.downloads.forEach { allUniqueTracks.putIfAbsent(it.id, it) }
    libraryState.localTracks.forEach { allUniqueTracks.putIfAbsent(it.id, it) }
    libraryState.playlists.forEach { playlist ->
        playlist.songs.forEach { entity ->
            val track = entity.toDomain()
            allUniqueTracks.putIfAbsent(track.id, track)
        }
    }
    libraryState.history.forEach { allUniqueTracks.putIfAbsent(it.id, it) }

    val byArtist = LinkedHashMap<String, MutableList<Track>>()
    val canonicalNames = HashMap<String, String>()
    for (track in allUniqueTracks.values) {
        val primaryArtist = track.artist
            .split(Regex("\\s*(?:,|&|feat\\.?|ft\\.?|•|·)\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
            .ifBlank { track.artist.trim() }
            .ifBlank { "Unknown Artist" }

        val key = primaryArtist.lowercase(Locale.US)
        canonicalNames.putIfAbsent(key, primaryArtist)
        byArtist.getOrPut(key) { mutableListOf() }.add(track)
    }

    return byArtist.entries
        .map { (key, tracks) ->
            val displayName = canonicalNames[key] ?: key
            val artwork = tracks.firstNotNullOfOrNull { it.thumbnailUrl?.takeIf(String::isNotBlank) }
            LibraryArtistGroup(
                artist = ArtistItem(
                    browseId = "",
                    name = displayName,
                    subscribers = if (tracks.size == 1) "1 song in library" else "${tracks.size} songs in library",
                    thumbnailUrl = artwork,
                ),
                tracks = tracks,
            )
        }
        .sortedWith(
            compareByDescending<LibraryArtistGroup> { it.tracks.size }
                .thenBy { it.artist.name.lowercase(Locale.US) },
        )
}

@Composable
fun LibraryArtistsTabContent(
    artistGroups: List<LibraryArtistGroup>,
    onArtistClick: (LibraryArtistGroup) -> Unit,
) {
    if (artistGroups.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.library_no_artists),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        val bottomDockClearance = LocalBottomDockClearance.current
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("library_artists_list"),
            contentPadding = PaddingValues(
                start = 8.dp,
                end = 8.dp,
                top = 8.dp,
                bottom = 16.dp + bottomDockClearance,
            ),
        ) {
            items(
                items = artistGroups,
                key = { "lib_artist_${it.artist.name.lowercase(Locale.US)}" },
            ) { group ->
                ArtistRowItem(
                    artist = group.artist,
                    onClick = { onArtistClick(group) },
                )
            }
        }
    }
}

@Composable
fun LibraryArtistDetailView(
    group: LibraryArtistGroup,
    currentPlayingId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    onBack: () -> Unit,
    onPlayQueue: (List<Track>, Int) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onExploreOnline: (ArtistItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val songCountLabel = remember(group.tracks.size) {
        if (group.tracks.size == 1) "1 song in your library" else "${group.tracks.size} songs in your library"
    }

    val bottomDockClearance = LocalBottomDockClearance.current
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("library_artist_detail"),
        contentPadding = PaddingValues(bottom = 24.dp + bottomDockClearance),
    ) {
        item(key = "lib_artist_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.settings_back),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = group.artist.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "lib_artist_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(96.dp),
                ) {
                    if (!group.artist.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = group.artist.thumbnailUrl,
                            contentDescription = group.artist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = group.artist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = songCountLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onPlayQueue(group.tracks, 0) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play All")
                    }
                    FilledTonalButton(
                        onClick = { onPlayQueue(group.tracks.shuffled(), 0) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onExploreOnline(group.artist) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_artist_explore_online_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.artist_explore_online))
                }
            }
        }

        items(group.tracks, key = { "lib_artist_track_${it.id}" }) { track ->
            TrackRowItem(
                track = track,
                isPlaying = track.id == currentPlayingId,
                isFavorite = favoriteIds.contains(track.id),
                isDownloaded = downloadedIds.contains(track.id),
                onClick = { onTrackClick(track, group.tracks) },
                onMoreClick = { onTrackMoreClick(track) },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}
