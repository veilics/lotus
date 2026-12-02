package com.dn0ne.player.app.presentation.components.stats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.dn0ne.player.R
import com.dn0ne.player.app.domain.stats.ListeningStats
import com.dn0ne.player.app.domain.stats.StatsCalculator
import com.dn0ne.player.app.domain.stats.Streak
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.presentation.components.CoverArt
import com.dn0ne.player.app.presentation.components.topbar.LazyColumnWithCollapsibleTopBar
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun StatsScreen(
    stats: ListeningStats,
    libraryTracks: List<Track>,
    autoMostPlayed: Boolean,
    onAutoMostPlayedChange: (Boolean) -> Unit,
    onPlayTracks: (tracks: List<Track>, start: Track) -> Unit,
    onSaveAsPlaylist: (List<Track>) -> Unit,
    onWrappedClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var collapseFraction by remember { mutableFloatStateOf(0f) }

    BackHandler { onBackClick() }

    val byUri = remember(libraryTracks) { libraryTracks.associateBy { it.uri.toString() } }
    val topTracks = remember(stats, byUri) {
        StatsCalculator.topTracks(stats, 10).mapNotNull { (uri, plays) ->
            byUri[uri]?.let { it to plays }
        }
    }
    val unlockedInLibrary = remember(stats, byUri) { stats.unlocks.keys.count { it in byUri } }
    val recentUnlocks = remember(stats, byUri) {
        stats.unlocks.values.sortedByDescending { it.unlockedAt }
            .mapNotNull { byUri[it.uri] }
            .take(5)
    }

    LazyColumnWithCollapsibleTopBar(
        topBarContent = {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBackIosNew,
                    contentDescription = context.resources.getString(R.string.back)
                )
            }

            Text(
                text = context.resources.getString(R.string.stats),
                fontSize = lerp(
                    MaterialTheme.typography.titleLarge.fontSize,
                    MaterialTheme.typography.displaySmall.fontSize,
                    collapseFraction
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center)
            )
        },
        collapseFraction = { collapseFraction = it },
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        contentVerticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        item(key = "streak") {
            StreakCard(streak = stats.streak)
        }

        item(key = "time") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NumberCard(
                    label = context.resources.getString(R.string.this_week),
                    value = (stats.listenedThisWeekMs / 60_000).toInt(),
                    unit = context.resources.getString(R.string.minutes_unit),
                    modifier = Modifier.weight(1f)
                )
                NumberCard(
                    label = context.resources.getString(R.string.all_time),
                    value = (stats.totalListenedMs / 3_600_000).toInt(),
                    unit = context.resources.getString(R.string.hours_unit),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item(key = "wrapped") {
            WrappedEntryCard(year = LocalDate.now().year, onClick = onWrappedClick)
        }

        item(key = "unlocks") {
            StatsCard {
                CardHeader(
                    icon = { Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
                    title = context.resources.getString(R.string.unlocks)
                )
                Spacer(Modifier.height(12.dp))

                val total = libraryTracks.size.coerceAtLeast(1)
                val progress by animateFloatAsState(
                    targetValue = unlockedInLibrary.toFloat() / total,
                    animationSpec = tween(900, easing = FastOutSlowInEasing),
                    label = "unlock-progress"
                )
                Text(
                    text = context.resources.getString(
                        R.string.unlocks_progress, unlockedInLibrary, libraryTracks.size
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                )

                if (recentUnlocks.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = context.resources.getString(R.string.unlocks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    recentUnlocks.forEach { track ->
                        TrackRow(
                            track = track,
                            leading = null,
                            trailing = {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = { onPlayTracks(recentUnlocks, track) }
                        )
                    }
                }
            }
        }

        item(key = "most-played") {
            StatsCard {
                CardHeader(
                    icon = {
                        Text(
                            text = "#1",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    title = context.resources.getString(R.string.most_played)
                )

                if (topTracks.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = context.resources.getString(R.string.most_played_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    val tracks = topTracks.map { it.first }
                    topTracks.forEachIndexed { index, (track, plays) ->
                        TrackRow(
                            track = track,
                            leading = {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (index < 3) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.width(28.dp)
                                )
                            },
                            trailing = {
                                Text(
                                    text = context.resources.getString(R.string.plays_count, plays),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            },
                            onClick = { onPlayTracks(tracks, track) }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onPlayTracks(tracks, tracks.first()) }) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(context.resources.getString(R.string.play))
                        }
                        FilledTonalButton(onClick = { onSaveAsPlaylist(tracks) }) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(context.resources.getString(R.string.save_as_playlist))
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = context.resources.getString(R.string.keep_most_played_playlist),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = context.resources.getString(R.string.keep_most_played_playlist_explain),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = autoMostPlayed, onCheckedChange = onAutoMostPlayedChange)
                }
            }
        }

        item(key = "bottom-space") { Spacer(Modifier.height(120.dp)) }
    }
}

@Composable
private fun StatsCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(20.dp)
    ) {
        content()
    }
}

@Composable
private fun CardHeader(icon: @Composable () -> Unit, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(10.dp))
        Text(text = title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StreakCard(streak: Streak, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val active = streak.listenedToday

    // Count up when the screen opens
    val count = remember { Animatable(0f) }
    LaunchedEffect(streak.current) {
        count.animateTo(streak.current.toFloat(), tween(900, easing = FastOutSlowInEasing))
    }

    val glow = rememberInfiniteTransition(label = "flame-glow")
    val flameScale by glow.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.08f else 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "flame-scale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            )
            .padding(24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .scale(flameScale)
                    .clip(CircleShape)
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalFireDepartment,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.width(20.dp))
            Column {
                Text(
                    text = count.value.toInt().toString(),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = context.resources.getString(R.string.day_streak),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = context.resources.getString(R.string.best_streak, streak.best),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        Spacer(Modifier.height(20.dp))

        // Last seven days
        val today = LocalDate.now()
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            streak.lastSevenDays.forEachIndexed { index, listened ->
                val day = today.minusDays((6 - index).toLong())
                val isToday = index == 6
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (listened) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                            .then(
                                if (isToday && !listened) Modifier.border(
                                    2.dp, MaterialTheme.colorScheme.primary, CircleShape
                                ) else Modifier
                            )
                    ) {
                        if (listened) {
                            Icon(
                                Icons.Rounded.LocalFireDepartment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = context.resources.getString(
                when {
                    streak.current == 0 -> R.string.streak_start
                    active -> R.string.streak_done_today
                    else -> R.string.streak_keep_going
                }
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NumberCard(label: String, value: Int, unit: String, modifier: Modifier = Modifier) {
    val animated by animateIntAsState(
        targetValue = value,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "number"
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(20.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = animated.toString(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun WrappedEntryCard(year: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.tertiary,
                        MaterialTheme.colorScheme.primary
                    )
                )
            )
            .clickable(onClick = onClick)
            .padding(24.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = context.resources.getString(R.string.wrapped_entry_title, year),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Text(
                text = context.resources.getString(R.string.wrapped_entry_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f)
            )
        }
        Icon(
            Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary
        )
    }
}

@Composable
private fun TrackRow(
    track: Track,
    leading: (@Composable () -> Unit)?,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeDefaults.Medium)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        leading?.let {
            it()
            Spacer(Modifier.width(8.dp))
        }
        CoverArt(
            uri = track.coverArtUri,
            modifier = Modifier
                .size(48.dp)
                .clip(ShapeDefaults.Small)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title ?: context.resources.getString(R.string.unknown_title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist ?: context.resources.getString(R.string.unknown_artist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}
