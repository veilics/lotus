package com.dn0ne.player.app.presentation.components.stats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dn0ne.player.R
import com.dn0ne.player.app.presentation.Celebration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** Uris of songs that have been played all the way through. */
val LocalUnlockedTracks = compositionLocalOf { emptySet<String>() }

/** Shows celebrations one at a time as a small pill at the top of the screen. */
@Composable
fun CelebrationHost(
    celebrations: Flow<Celebration>,
    modifier: Modifier = Modifier
) {
    var current by remember { mutableStateOf<Celebration?>(null) }
    var visible by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(celebrations) {
        celebrations.collect {
            current = it
            visible = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(2_800)
            visible = false
            delay(400)
        }
    }

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 12.dp)
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) { -it } +
                    scaleIn(initialScale = .85f) + fadeIn(),
            exit = slideOutVertically { -it } + scaleOut(targetScale = .9f) + fadeOut()
        ) {
            current?.let { CelebrationPill(it) }
        }
    }
}

@Composable
private fun CelebrationPill(celebration: Celebration) {
    val context = LocalContext.current
    val (icon, title, subtitle) = when (celebration) {
        is Celebration.Unlocked -> Triple(
            Icons.Rounded.AutoAwesome,
            context.resources.getString(R.string.celebration_unlocked),
            listOfNotNull(celebration.title, celebration.artist).joinToString(" · ")
        )
        is Celebration.StreakDay -> Triple(
            Icons.Rounded.LocalFireDepartment,
            context.resources.getString(R.string.celebration_streak, celebration.days),
            context.resources.getString(R.string.streak_done_today)
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = 420.dp)
            .shadow(12.dp, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.inverseSurface)
            .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.inverseOnSurface
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = .8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
