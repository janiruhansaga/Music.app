package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BedtimeOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.R
import com.example.data.update.AppUpdateInfo
import com.example.domain.model.Track
import com.example.player.AudioEffectsState
import com.example.player.SpatialAudioState
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.formatDuration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

fun shareTrack(context: Context, track: Track) {
    val shareText = if (track.isLocal) {
        "Listening to ${track.title} — ${track.artist} on JH Music"
    } else {
        "${track.title} — ${track.artist}\nhttps://music.youtube.com/watch?v=${track.id}"
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, track.title)
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, "Share via"))
    }
}

fun openUrlInBrowser(context: Context, url: String) {
    val safeUrl = url.trim()
    if (!com.example.security.SecureEndpointVault.isSafeHttpsUrl(safeUrl)) {
        Toast.makeText(context, "Only verified HTTPS links are allowed", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "No browser found to open update link", Toast.LENGTH_SHORT).show()
    }
}

fun formatCacheSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    remainingMs: Long?,
    endOfTrack: Boolean,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
) {
    val isActive = remainingMs != null || endOfTrack
    val durations = listOf(15, 30, 45, 60)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("sleep_timer_sheet"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sleep_timer_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (isActive) {
                        Text(
                            text = if (endOfTrack) {
                                "Active • Stops after current song"
                            } else {
                                "Active • ${formatDuration(remainingMs ?: 0L)} remaining"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontFamily = MonoFontFamily,
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            durations.forEach { minutes ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onSelectMinutes(minutes)
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .testTag("sleep_timer_${minutes}m"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$minutes minutes",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        onSelectEndOfTrack()
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 14.dp)
                    .testTag("sleep_timer_end_of_track"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.sleep_timer_end_of_track),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (endOfTrack) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (isActive) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onCancelTimer()
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .testTag("sleep_timer_cancel"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BedtimeOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.sleep_timer_cancel),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioEffectsBottomSheet(
    audioEffectsState: AudioEffectsState,
    spatialAudioState: SpatialAudioState,
    playbackSpeed: Float,
    onDismiss: () -> Unit,
    onToggleEqualizer: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onSlowedSpeedChange: (Float) -> Unit,
    onReverbAmountChange: (Float) -> Unit,
    onToggleAudio8d: (Boolean) -> Unit,
    onAudio8dSpeedChange: (Float) -> Unit,
) {
    val speedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
                .testTag("audio_effects_sheet"),
        ) {
            // --- Real-Time Audio Vibe Studio: Slowed + Reverb & 8D Spatial Audio ---
            SpatialVibeStudioSection(
                state = spatialAudioState,
                onToggleSlowedReverb = onToggleSlowedReverb,
                onSlowedSpeedChange = onSlowedSpeedChange,
                onReverbAmountChange = onReverbAmountChange,
                onToggleAudio8d = onToggleAudio8d,
                onAudio8dSpeedChange = onAudio8dSpeedChange,
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            // Header + Master Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Equalizer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.eq_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = if (audioEffectsState.isSupported) {
                            "5-band hardware audio engine • ${audioEffectsState.activePreset}"
                        } else {
                            "Start playback to activate hardware EQ"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = audioEffectsState.isEnabled,
                    onCheckedChange = onToggleEqualizer,
                    modifier = Modifier.testTag("eq_master_switch"),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Preset Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(AudioEffectsState.PRESETS) { preset ->
                    val selected = audioEffectsState.activePreset == preset
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("eq_preset_${preset.lowercase().replace(" ", "_")}"),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 5-Band Sliders
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    audioEffectsState.bands.forEach { band ->
                        val dbValue = band.levelMb / 100f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = band.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                modifier = Modifier.width(54.dp),
                            )
                            Slider(
                                value = band.levelMb.toFloat(),
                                onValueChange = { onBandLevelChange(band.bandIndex, it.roundToInt()) },
                                valueRange = audioEffectsState.minBandLevelMb.toFloat()..audioEffectsState.maxBandLevelMb.toFloat(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("eq_band_${band.bandIndex}"),
                            )
                            Text(
                                text = if (dbValue >= 0f) "+%.1f".format(dbValue) else "%.1f".format(dbValue),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(42.dp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Bass Boost Slider
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.eq_bass_boost),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "${(audioEffectsState.bassBoostStrength / 10)}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = audioEffectsState.bassBoostStrength.toFloat(),
                    onValueChange = { onBassBoostChange(it.roundToInt()) },
                    valueRange = 0f..1000f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("eq_bass_boost_slider"),
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // Playback Speed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.eq_playback_speed),
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(speedOptions) { speed ->
                    val selected = kotlin.math.abs(playbackSpeed - speed) < 0.01f
                    FilterChip(
                        selected = selected,
                        onClick = { onPlaybackSpeedChange(speed) },
                        label = {
                            Text(
                                text = "${speed}x",
                                fontFamily = MonoFontFamily,
                                maxLines = 1,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        modifier = Modifier.testTag("speed_${speed}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SpatialVibeStudioSection(
    state: SpatialAudioState,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onSlowedSpeedChange: (Float) -> Unit,
    onReverbAmountChange: (Float) -> Unit,
    onToggleAudio8d: (Boolean) -> Unit,
    onAudio8dSpeedChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.audio_fx_vibe_studio_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        // 1. Slowed + Reverb Card
        val slowedAccent = Color(0xFFA855F7)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (state.slowedReverbEnabled) {
                slowedAccent.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (state.slowedReverbEnabled) {
                        slowedAccent.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .testTag("slowed_reverb_card"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFA855F7), Color(0xFFEC4899)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.audio_fx_slowed_reverb),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (state.slowedReverbEnabled) {
                                "${"%.2f".format(state.slowedSpeed)}x tape pitch • ${(state.reverbAmount * 100).roundToInt()}% hall reverb"
                            } else {
                                "Dreamy slowed tempo, deep pitch & lush hall echo"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.slowedReverbEnabled,
                        onCheckedChange = onToggleSlowedReverb,
                        modifier = Modifier.testTag("slowed_reverb_switch"),
                    )
                }

                if (state.slowedReverbEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // Quick Slowed Presets
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        listOf(
                            "Deep" to 0.78f,
                            "Dreamy" to 0.85f,
                            "Subtle" to 0.91f,
                        ).forEach { (label, presetSpeed) ->
                            val selected = kotlin.math.abs(state.slowedSpeed - presetSpeed) < 0.02f
                            FilterChip(
                                selected = selected,
                                onClick = { onSlowedSpeedChange(presetSpeed) },
                                label = { Text("$label ${"%.2f".format(presetSpeed)}x", maxLines = 1) },
                                modifier = Modifier.testTag("slowed_preset_${label.lowercase()}"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Slowed Speed & Pitch", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "${"%.2f".format(state.slowedSpeed)}x",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = slowedAccent,
                        )
                    }
                    Slider(
                        value = state.slowedSpeed,
                        onValueChange = onSlowedSpeedChange,
                        valueRange = 0.72f..0.96f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slowed_speed_slider"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Reverb Echo Depth", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "${(state.reverbAmount * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = slowedAccent,
                        )
                    }
                    Slider(
                        value = state.reverbAmount,
                        onValueChange = onReverbAmountChange,
                        valueRange = 0.10f..1.0f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reverb_depth_slider"),
                    )
                }
            }
        }

        // 2. 8D Spatial Audio Card
        val spatialAccent = Color(0xFF06B6D4)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (state.audio8dEnabled) {
                spatialAccent.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (state.audio8dEnabled) {
                        spatialAccent.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .testTag("audio_8d_card"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SurroundSound,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.audio_fx_8d_spatial),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (state.audio8dEnabled) {
                                "360° binaural orbit active • Best with headphones"
                            } else {
                                "360° rotating concert soundstage around your head"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.audio8dEnabled,
                        onCheckedChange = onToggleAudio8d,
                        modifier = Modifier.testTag("audio_8d_switch"),
                    )
                }

                if (state.audio8dEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // Animated 360° Orbit Visualizer + Rotation Speed Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SpatialOrbitVisualizer(
                            speedHz = state.audio8dSpeedHz,
                            accentColor = spatialAccent,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Orbit Speed", style = MaterialTheme.typography.labelMedium)
                                val orbitSeconds = (1f / state.audio8dSpeedHz.coerceAtLeast(0.05f))
                                Text(
                                    text = "${"%.1f".format(orbitSeconds)}s / turn",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    color = spatialAccent,
                                )
                            }
                            Slider(
                                value = state.audio8dSpeedHz,
                                onValueChange = onAudio8dSpeedChange,
                                valueRange = 0.08f..0.36f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("audio_8d_speed_slider"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpatialOrbitVisualizer(
    speedHz: Float,
    accentColor: Color,
) {
    val cycleMs = (1000f / speedHz.coerceIn(0.08f, 0.36f)).roundToInt().coerceIn(2500, 12500)
    val transition = rememberInfiniteTransition(label = "8d_orbit")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = cycleMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "8d_orbit_phase",
    )

    Box(
        modifier = Modifier.size(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(56.dp)) {
            val radius = size.minDimension * 0.42f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = accentColor.copy(alpha = 0.30f),
                radius = radius,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
            val dotX = center.x + sin(phase) * radius
            val dotY = center.y - cos(phase) * radius
            drawCircle(
                color = accentColor.copy(alpha = 0.35f),
                radius = 8.dp.toPx(),
                center = Offset(dotX, dotY),
            )
            drawCircle(
                color = Color.White,
                radius = 4.dp.toPx(),
                center = Offset(dotX, dotY),
            )
        }
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = "8D Headphones",
            tint = accentColor,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun AppUpdateAvailableDialog(
    updateInfo: AppUpdateInfo,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
            )
        },
        title = {
            Text(
                text = "${stringResource(R.string.update_available_title)} (v${updateInfo.latestVersionName})",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "A newer version of JH Music is ready to download.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (updateInfo.releaseNotes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = updateInfo.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    openUrlInBrowser(context, updateInfo.downloadUrl)
                    onDismiss()
                },
                modifier = Modifier.testTag("update_download_button"),
            ) {
                Text(stringResource(R.string.update_download_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("update_later_button"),
            ) {
                Text(stringResource(R.string.update_later_action))
            }
        },
    )
}
