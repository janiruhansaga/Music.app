package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.LyricsState
import com.example.domain.model.Track
import com.example.ui.util.CardImageExporter
import com.example.ui.util.QuoteCardTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsQuoteCardSheet(
    track: Track,
    lyricsState: LyricsState,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val availableLines = remember(lyricsState) {
        when (lyricsState) {
            is LyricsState.Synced -> lyricsState.lines.map { it.text.trim() }.filter { it.isNotBlank() }
            is LyricsState.Plain -> lyricsState.text.lines().map { it.trim() }.filter { it.isNotBlank() }
            else -> emptyList()
        }
    }

    var selectedIndices by remember(availableLines) {
        mutableStateOf(
            when {
                availableLines.size >= 2 -> setOf(0, 1)
                availableLines.isNotEmpty() -> setOf(0)
                else -> emptySet()
            },
        )
    }
    var selectedTheme by remember { mutableStateOf(QuoteCardTheme.MIDNIGHT_VIOLET) }
    var isExporting by remember { mutableStateOf(false) }

    val selectedLines = remember(availableLines, selectedIndices) {
        selectedIndices.sorted().mapNotNull { availableLines.getOrNull(it) }.take(4)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1118),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(selectedTheme.accentColor)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Lyrics Quote Card",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Text(
                            text = "Pick 1 to 4 lines (${selectedLines.size}/4) to save or share",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("quote_card_close_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            // Live Card Preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(selectedTheme.startColor),
                                Color(selectedTheme.midColor),
                                Color(selectedTheme.endColor),
                            ),
                        ),
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(24.dp),
                    )
                    .padding(18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!track.thumbnailUrl.isNullOrBlank()) {
                                AlbumArtwork(
                                    url = track.thumbnailUrl,
                                    contentDescription = track.title,
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 10.dp,
                                    showSubtleBorder = false,
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(selectedTheme.textColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(selectedTheme.subTextColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Text(
                        text = if (selectedLines.isNotEmpty()) {
                            selectedLines.joinToString("\n")
                        } else {
                            "Tap lines below to create your card"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(selectedTheme.textColor),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(selectedTheme.accentColor)),
                        )
                        Text(
                            text = "JH MUSIC",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(selectedTheme.subTextColor),
                        )
                    }
                }
            }

            // Theme Picker
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(QuoteCardTheme.entries) { theme ->
                    val isSelected = theme == selectedTheme
                    Surface(
                        onClick = { selectedTheme = theme },
                        shape = RoundedCornerShape(14.dp),
                        color = Color(theme.startColor),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) Color(theme.accentColor) else Color.White.copy(alpha = 0.14f),
                        ),
                        modifier = Modifier.testTag("quote_theme_${theme.name.lowercase()}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(theme.accentColor)),
                            )
                            Text(
                                text = theme.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Lines Picker
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(availableLines) { index, line ->
                    val isSelected = index in selectedIndices
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            Color(selectedTheme.accentColor).copy(alpha = 0.22f)
                        } else {
                            Color(0xFF171B26)
                        },
                        border = if (isSelected) {
                            BorderStroke(1.dp, Color(selectedTheme.accentColor))
                        } else {
                            null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIndices = if (isSelected) {
                                    selectedIndices - index
                                } else if (selectedIndices.size < 4) {
                                    selectedIndices + index
                                } else {
                                    onMessage("Select up to 4 lines")
                                    selectedIndices
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = Color(selectedTheme.accentColor),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Share & Save Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        if (isExporting || selectedLines.isEmpty()) return@Button
                        isExporting = true
                        scope.launch {
                            val art = CardImageExporter.loadArtworkBitmap(context, track.thumbnailUrl)
                            val bmp = CardImageExporter.renderLyricsQuoteCardBitmap(
                                lines = selectedLines,
                                trackTitle = track.title,
                                artistName = track.artist,
                                theme = selectedTheme,
                                artwork = art,
                            )
                            val ok = CardImageExporter.shareBitmapCard(
                                context = context,
                                bitmap = bmp,
                                fileNamePrefix = "jh_lyrics_card",
                                shareTitle = "${track.title} - ${track.artist}",
                            )
                            isExporting = false
                            if (!ok) onMessage("Unable to open share sheet")
                        }
                    },
                    enabled = !isExporting && selectedLines.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(selectedTheme.accentColor),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("quote_card_share_button"),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share Story", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        if (isExporting || selectedLines.isEmpty()) return@OutlinedButton
                        isExporting = true
                        scope.launch {
                            val art = CardImageExporter.loadArtworkBitmap(context, track.thumbnailUrl)
                            val bmp = CardImageExporter.renderLyricsQuoteCardBitmap(
                                lines = selectedLines,
                                trackTitle = track.title,
                                artistName = track.artist,
                                theme = selectedTheme,
                                artwork = art,
                            )
                            val saved = CardImageExporter.saveBitmapToGallery(
                                context = context,
                                bitmap = bmp,
                                displayName = "JH_Lyrics_${track.title.take(20)}",
                            )
                            isExporting = false
                            onMessage(
                                if (saved) "Quote card saved to Gallery!"
                                else "Failed to save image",
                            )
                        }
                    },
                    enabled = !isExporting && selectedLines.isNotEmpty(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("quote_card_save_button"),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
