package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.EmeraldSuccess

/**
 * Compact, auto-updating corner pill badge displaying how many users are actively using
 * JH Music right now. Uses a pulsing live indicator and smooth animated number transitions.
 */
@Composable
fun LiveActiveUsersBadge(
    activeCount: Int?,
    onClickWhenSignedOut: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalGlassUiEnabled.current
    val pulseTransition = rememberInfiniteTransition(label = "live_users_pulse")
    val haloScale by pulseTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "live_dot_halo_scale",
    )
    val haloAlpha by pulseTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "live_dot_halo_alpha",
    )

    val pillShape = RoundedCornerShape(50)
    val labelDesc = if (activeCount != null) {
        stringResource(R.string.live_users_online_cd, activeCount)
    } else {
        stringResource(R.string.live_users_sign_in_cd)
    }

    val containerBg = if (glassEnabled) {
        Color(0xFF0A101E).copy(alpha = 0.66f)
    } else {
        Color.Black.copy(alpha = 0.56f)
    }
    val borderColor = if (activeCount != null) {
        EmeraldSuccess.copy(alpha = 0.42f)
    } else {
        Color.White.copy(alpha = 0.22f)
    }

    Row(
        modifier = modifier
            .clip(pillShape)
            .background(containerBg, pillShape)
            .border(width = 0.9.dp, color = borderColor, shape = pillShape)
            .then(
                if (activeCount == null && onClickWhenSignedOut != null) {
                    Modifier.clickable(onClick = onClickWhenSignedOut)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .semantics { contentDescription = labelDesc }
            .testTag("live_active_users_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier.size(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (activeCount != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .scale(haloScale)
                        .clip(CircleShape)
                        .background(EmeraldSuccess.copy(alpha = haloAlpha)),
                )
            }
            Box(
                modifier = Modifier
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(
                        if (activeCount != null) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
        }

        if (activeCount != null) {
            AnimatedContent(
                targetState = activeCount,
                transitionSpec = {
                    (slideInVertically { -it / 2 } + fadeIn(tween(220)))
                        .togetherWith(slideOutVertically { it / 2 } + fadeOut(tween(180)))
                },
                label = "live_users_count_anim",
            ) { count ->
                Text(
                    text = count.toString(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            Text(
                text = stringResource(R.string.live_users_online_suffix),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.80f),
                maxLines = 1,
            )
        } else {
            Text(
                text = stringResource(R.string.live_users_sign_in_short),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
            )
        }
    }
}
