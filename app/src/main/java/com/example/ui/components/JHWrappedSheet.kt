package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.ListeningSessionEntity
import com.example.domain.model.Track
import com.example.ui.util.CardImageExporter
import com.example.ui.util.WrappedTopItem
import kotlinx.coroutines.launch

enum class WrappedPeriod(val label: String, val windowMs: Long?) {
    WEEK("This Week", 7L * 24L * 60L * 60L * 1000L),
    MONTH("This Month", 30L * 24L * 60L * 60L * 1000L),
    ALL_TIME("All Time", null),
}

private data class SongStatAgg(
    val songId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val totalMs: Long,
    val playCount: Int,
)

private data class ArtistStatAgg(
    val artist: String,
    val totalMs: Long,
    val playCount: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JHWrappedSheet(
    sessions: List<ListeningSessionEntity>,
    onPlayTrack: (Track) -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPeriod by remember { mutableStateOf(WrappedPeriod.WEEK) }
    var isExporting by remember { mutableStateOf(false) }

    val filteredSessions = remember(sessions, selectedPeriod) {
        val cutoff = selectedPeriod.windowMs?.let { System.currentTimeMillis() - it } ?: 0L
        sessions.filter { it.playedAt >= cutoff }
    }

    val totalMs = remember(filteredSessions) { filteredSessions.sumOf { it.listenedMs } }
    val totalMinutes = (totalMs / 60_000L).toInt()
    val totalHours = totalMinutes / 60
    val remMins = totalMinutes % 60
    val totalSessions = filteredSessions.size

    val topSongs = remember(filteredSessions) {
        filteredSessions.groupBy { it.songId }
            .values
            .map { group ->
                val latest = group.first()
                SongStatAgg(
                    songId = latest.songId,
                    title = latest.title,
                    artist = latest.artist,
                    thumbnailUrl = latest.thumbnailUrl,
                    totalMs = group.sumOf { it.listenedMs },
                    playCount = group.size,
                )
            }
            .sortedByDescending { it.totalMs }
            .take(8)
    }

    val topArtists = remember(filteredSessions) {
        filteredSessions.groupBy { it.artist.ifBlank { "Unknown Artist" } }
            .map { (artist, group) ->
                ArtistStatAgg(
                    artist = artist,
                    totalMs = group.sumOf { it.listenedMs },
                    playCount = group.size,
                )
            }
            .sortedByDescending { it.totalMs }
            .take(6)
    }

    val uniqueArtistsCount = remember(filteredSessions) {
        filteredSessions.map { it.artist.lowercase() }.toSet().size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1118),
        dragHandle = null,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF1DB954), Color(0xFFA855F7)),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "JH Wrapped",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                            )
                            Text(
                                text = "Your real listening insights & story card",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("wrapped_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close JH Wrapped",
                            tint = Color.White,
                        )
                    }
                }
            }

            // Period filter chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WrappedPeriod.entries.forEach { period ->
                        FilterChip(
                            selected = selectedPeriod == period,
                            onClick = { selectedPeriod = period },
                            label = { Text(period.label, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF1DB954),
                                selectedLabelColor = Color(0xFF0A0D12),
                            ),
                            modifier = Modifier.testTag("wrapped_period_${period.name.lowercase()}"),
                        )
                    }
                }
            }

            // Hero Listening Card
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF163229),
                                    Color(0xFF1D1538),
                                    Color(0xFF121520),
                                ),
                            ),
                        )
                        .padding(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "${selectedPeriod.label.uppercase()} LISTENING TIME",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF86EFAC),
                        )
                        Text(
                            text = if (totalHours > 0) "${totalHours}h ${remMins}m" else "$remMins mins",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WrappedKpiPill(
                                icon = Icons.Rounded.GraphicEq,
                                label = "Sessions",
                                value = "$totalSessions",
                                modifier = Modifier.weight(1f),
                            )
                            WrappedKpiPill(
                                icon = Icons.Rounded.Person,
                                label = "Artists",
                                value = "$uniqueArtistsCount",
                                modifier = Modifier.weight(1f),
                            )
                            WrappedKpiPill(
                                icon = Icons.Rounded.Schedule,
                                label = "Top Tracks",
                                value = "${topSongs.size}",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Share / Save Story Card Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            if (isExporting) return@Button
                            isExporting = true
                            scope.launch {
                                val bmp = CardImageExporter.renderWrappedStoryCardBitmap(
                                    periodLabel = selectedPeriod.label,
                                    totalMinutes = totalMinutes,
                                    totalPlays = totalSessions,
                                    uniqueArtists = uniqueArtistsCount,
                                    topSongs = topSongs.map {
                                        WrappedTopItem(it.title, it.artist, (it.totalMs / 60_000L).toInt().coerceAtLeast(1))
                                    },
                                    topArtists = topArtists.map {
                                        WrappedTopItem(it.artist, "${it.playCount} plays", (it.totalMs / 60_000L).toInt().coerceAtLeast(1))
                                    },
                                )
                                val ok = CardImageExporter.shareBitmapCard(
                                    context = context,
                                    bitmap = bmp,
                                    fileNamePrefix = "jh_wrapped",
                                    shareTitle = "My JH Wrapped (${selectedPeriod.label})",
                                )
                                isExporting = false
                                if (!ok) onMessage("Could not share story card")
                            }
                        },
                        enabled = !isExporting && filteredSessions.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1DB954),
                            contentColor = Color(0xFF0A0D12),
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("wrapped_share_card_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share Story Card", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            if (isExporting) return@OutlinedButton
                            isExporting = true
                            scope.launch {
                                val bmp = CardImageExporter.renderWrappedStoryCardBitmap(
                                    periodLabel = selectedPeriod.label,
                                    totalMinutes = totalMinutes,
                                    totalPlays = totalSessions,
                                    uniqueArtists = uniqueArtistsCount,
                                    topSongs = topSongs.map {
                                        WrappedTopItem(it.title, it.artist, (it.totalMs / 60_000L).toInt().coerceAtLeast(1))
                                    },
                                    topArtists = topArtists.map {
                                        WrappedTopItem(it.artist, "${it.playCount} plays", (it.totalMs / 60_000L).toInt().coerceAtLeast(1))
                                    },
                                )
                                val saved = CardImageExporter.saveBitmapToGallery(
                                    context = context,
                                    bitmap = bmp,
                                    displayName = "JH_Wrapped_${selectedPeriod.name}",
                                )
                                isExporting = false
                                onMessage(
                                    if (saved) "JH Wrapped Story Card saved to Gallery!"
                                    else "Failed to save story card",
                                )
                            }
                        },
                        enabled = !isExporting && filteredSessions.isNotEmpty(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("wrapped_save_card_button"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (filteredSessions.isEmpty()) {
                item {
                    Surface(
                        color = Color(0xFF171C28),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = null,
                                tint = Color(0xFF1DB954),
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "No listening stats yet for ${selectedPeriod.label}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(
                                text = "Play your favorite tracks in JH Music and your top songs, artists, and hours will appear here automatically!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                // Top Artists Bar Chart
                item {
                    Text(
                        text = "Top Artists",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }

                item {
                    val maxArtistMs = topArtists.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
                    Surface(
                        color = Color(0xFF161A24),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            topArtists.forEachIndexed { index, artist ->
                                val fraction = (artist.totalMs.toFloat() / maxArtistMs.toFloat()).coerceIn(0.08f, 1f)
                                val mins = (artist.totalMs / 60_000L).toInt().coerceAtLeast(1)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${index + 1}. ${artist.artist}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${mins}m",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFF86EFAC),
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.White.copy(alpha = 0.08f)),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(fraction)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color(0xFF1DB954), Color(0xFFA855F7)),
                                                    ),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Top Songs List
                item {
                    Text(
                        text = "Top Songs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }

                itemsIndexed(topSongs, key = { _, item -> item.songId }) { index, song ->
                    val mins = (song.totalMs / 60_000L).toInt().coerceAtLeast(1)
                    Surface(
                        color = Color(0xFF161A24),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPlayTrack(
                                    Track(
                                        id = song.songId,
                                        title = song.title,
                                        artist = song.artist,
                                        thumbnailUrl = song.thumbnailUrl,
                                    ),
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "#${index + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (index < 3) Color(0xFF1DB954) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(28.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF23293A)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!song.thumbnailUrl.isNullOrBlank()) {
                                    AlbumArtwork(
                                        url = song.thumbnailUrl,
                                        contentDescription = song.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 10.dp,
                                        showSubtleBorder = false,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.6f),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${song.artist}  •  ${mins} min listened",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play ${song.title}",
                                tint = Color(0xFF1DB954),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedKpiPill(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color(0xFF86EFAC),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}
