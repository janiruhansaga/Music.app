package com.example.ui.components

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.data.update.AppUpdateChecker
import com.example.data.update.AppUpdateInfo
import com.example.security.SafeUrlValidator

@Composable
fun AppUpdateAvailableDialog(
    updateInfo: AppUpdateInfo,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme

    // Enforce allowlisted official HTTPS download URL (janiruportfolo.vercel.app or official GitHub Releases)
    val targetUrl = remember(updateInfo.downloadUrl) {
        val raw = updateInfo.downloadUrl.trim()
        if (!SafeUrlValidator.isAllowedUpdateDownloadUrl(raw)) {
            AppUpdateChecker.OFFICIAL_UPDATE_URL
        } else {
            raw
        }
    }
    val displayHost = remember(targetUrl) {
        SafeUrlValidator.parseCanonicalHttpsUrl(targetUrl)
            ?.host
            ?.removePrefix("www.")
            ?.ifBlank { "janiruportfolo.vercel.app" }
            ?: "janiruportfolo.vercel.app"
    }
    val isOfficialDomain = displayHost.equals("janiruportfolo.vercel.app", ignoreCase = true) ||
        displayHost.equals("janiruhansaga.com", ignoreCase = true) ||
        displayHost.equals("github.com", ignoreCase = true)
    val isDirectApkLink = targetUrl.endsWith(".apk", ignoreCase = true)
    val highlights = remember(updateInfo.releaseNotes) {
        parseReleaseHighlights(updateInfo.releaseNotes)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "update_popup_motion")
    val pulseFraction by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "halo_pulse",
    )
    val badgeFloatDp by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "emblem_float",
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = colorScheme.surfaceContainerLow,
            tonalElevation = 10.dp,
            shadowElevation = 24.dp,
            border = BorderStroke(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        colorScheme.primary.copy(alpha = 0.65f),
                        colorScheme.tertiary.copy(alpha = 0.35f),
                        colorScheme.outlineVariant.copy(alpha = 0.25f),
                    ),
                ),
            ),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 400.dp)
                .testTag("update_popup_card"),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Animated Aurora Hero Header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                        .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colorScheme.primaryContainer.copy(alpha = 0.72f),
                                    colorScheme.tertiaryContainer.copy(alpha = 0.38f),
                                    colorScheme.surfaceContainerLow,
                                ),
                            ),
                        ),
                ) {
                    val primaryColor = colorScheme.primary
                    val tertiaryColor = colorScheme.tertiary
                    val onSurfaceColor = colorScheme.onSurface

                    // Subtle animated concentric aurora ripples & sparkle particles
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width * 0.5f, size.height * 0.44f)
                        val baseRadius = size.minDimension * 0.30f

                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.30f + 0.12f * pulseFraction),
                                    tertiaryColor.copy(alpha = 0.12f),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = baseRadius * (1.85f + 0.25f * pulseFraction),
                            ),
                            center = center,
                            radius = baseRadius * (1.85f + 0.25f * pulseFraction),
                        )

                        drawCircle(
                            color = primaryColor.copy(alpha = 0.22f - 0.10f * pulseFraction),
                            radius = baseRadius * (1.12f + 0.20f * pulseFraction),
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )

                        drawCircle(
                            color = tertiaryColor.copy(alpha = 0.16f + 0.08f * pulseFraction),
                            radius = baseRadius * (1.48f + 0.16f * pulseFraction),
                            center = center,
                            style = Stroke(width = 1.dp.toPx()),
                        )

                        // Floating sparkle accents
                        val sparkles = listOf(
                            Offset(size.width * 0.18f, size.height * 0.28f) to 2.6.dp.toPx(),
                            Offset(size.width * 0.80f, size.height * 0.24f) to 3.dp.toPx(),
                            Offset(size.width * 0.25f, size.height * 0.68f) to 2.dp.toPx(),
                            Offset(size.width * 0.76f, size.height * 0.64f) to 2.4.dp.toPx(),
                        )
                        sparkles.forEachIndexed { idx, (pos, r) ->
                            val alpha = if (idx % 2 == 0) {
                                0.30f + 0.40f * pulseFraction
                            } else {
                                0.70f - 0.40f * pulseFraction
                            }
                            drawCircle(
                                color = onSurfaceColor.copy(alpha = alpha),
                                radius = r,
                                center = pos,
                            )
                        }
                    }

                    // Top-right close icon button (48dp touch target)
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(48.dp)
                            .testTag("update_close_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(colorScheme.surface.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.update_popup_close_desc),
                                tint = colorScheme.onSurface.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // Center Floating Update Emblem + Version Upgrade Pill
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(top = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .offset(y = badgeFloatDp.dp)
                                .size(68.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            colorScheme.primary,
                                            colorScheme.tertiary,
                                        ),
                                    ),
                                )
                                .border(
                                    width = 1.5.dp,
                                    color = colorScheme.onPrimary.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(22.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RocketLaunch,
                                contentDescription = null,
                                tint = colorScheme.onPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Version Upgrade Pill: v1.8.0 -> v1.8.1 [NEW]
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = colorScheme.primary.copy(alpha = 0.35f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "v${updateInfo.latestVersionName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colorScheme.primary)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_popup_new_tag),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            letterSpacing = 0.6.sp,
                                        ),
                                        color = colorScheme.onPrimary,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Body Content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                        .padding(top = 6.dp, bottom = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.update_popup_headline),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.update_popup_subtitle, updateInfo.latestVersionName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (highlights.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 185.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.update_popup_whats_new),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            letterSpacing = 1.1.sp,
                                        ),
                                        color = colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }

                                highlights.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(15.dp),
                                        )
                                        Text(
                                            text = item,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurface.copy(alpha = 0.92f),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Verified Official Destination Pill
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = colorScheme.secondary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    updateInfo.isSignatureVerified && isDirectApkLink -> "Signed direct APK • $displayHost"
                                    updateInfo.isSignatureVerified -> "Signed official release • $displayHost"
                                    isDirectApkLink -> "Direct APK • $displayHost"
                                    isOfficialDomain -> stringResource(R.string.update_popup_official_source, displayHost)
                                    else -> "Download source • $displayHost"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Full-width Luminous Gradient Update CTA Button
                    Button(
                        onClick = {
                            openUrlInBrowser(context, targetUrl)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Transparent,
                            contentColor = colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("update_download_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            colorScheme.primary,
                                            colorScheme.tertiary,
                                        ),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = colorScheme.onPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                                Text(
                                    text = stringResource(R.string.update_download_action),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onPrimary,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    TextButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("update_later_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.update_later_action),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

private fun parseReleaseHighlights(rawNotes: String): List<String> {
    val trimmed = rawNotes.trim()
    if (trimmed.isBlank()) return emptyList()

    // If author already formatted notes with newlines or bullets, split cleanly on those
    val lineSplit = trimmed
        .split('\n')
        .map { it.trim().trimStart('•', '-', '*', '·').trim() }
        .filter { it.isNotBlank() }
    if (lineSplit.size > 1) return lineSplit.take(6)

    // Strip leading "JH Music vX.Y.Z — " header prefix if present
    val body = trimmed
        .replace(Regex("""^JH\s+Music\s+v[\d.]+\s*[—\-:]\s*""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { trimmed }

    // Split a long comma-separated summary into clean scannable highlights
    val clauses = body
        .split(Regex("""\s*•\s*|\s*;\s*|,\s+(?:and\s+)?"""))
        .map { it.trim().trimEnd('.', '!').replaceFirstChar { ch -> ch.uppercaseChar() } }
        .filter { it.length >= 6 }

    return if (clauses.size > 1) clauses.take(6) else listOf(body)
}
