package com.dn0ne.player.app.presentation.components.playback

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.presentation.components.CoverArt
import com.dn0ne.player.core.data.Settings
import kotlinx.coroutines.isActive
import kotlin.math.atan2

/**
 * The large cover on the player: plain, gently breathing while music plays,
 * or a spinning vinyl record you can drag to scrub.
 */
@Composable
fun PlayerCoverArt(
    track: Track,
    style: Int,
    isPlaying: Boolean,
    position: Long,
    onSeekTo: (Long) -> Unit,
    onCoverArtLoaded: (ImageBitmap?) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    when (style) {
        Settings.COVER_STYLE_BREATHING -> BreathingCover(track, isPlaying, onCoverArtLoaded, shape, modifier)
        Settings.COVER_STYLE_VINYL -> VinylCover(track, isPlaying, position, onSeekTo, onCoverArtLoaded, modifier)
        else -> CoverArt(
            uri = track.coverArtUri,
            onCoverArtLoaded = onCoverArtLoaded,
            modifier = modifier.clip(shape)
        )
    }
}

@Composable
private fun BreathingCover(
    track: Track,
    isPlaying: Boolean,
    onCoverArtLoaded: (ImageBitmap?) -> Unit,
    shape: Shape,
    modifier: Modifier
) {
    // Breathe in and out while playing, settle smoothly when paused
    val phase = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (isActive) {
                phase.animateTo(1f, tween(2600, easing = FastOutSlowInEasing))
                phase.animateTo(0f, tween(2600, easing = FastOutSlowInEasing))
            }
        } else {
            phase.animateTo(0f, tween(700, easing = FastOutSlowInEasing))
        }
    }
    val pausedScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.94f,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "paused-scale"
    )

    Box(
        modifier = modifier.graphicsLayer {
            val s = pausedScale * (1f + 0.035f * phase.value)
            scaleX = s
            scaleY = s
        }
    ) {
        CoverArt(
            uri = track.coverArtUri,
            onCoverArtLoaded = onCoverArtLoaded,
            modifier = Modifier
                .fillMaxWidth()
                .shadow((8 + 16 * phase.value).dp, shape)
                .clip(shape)
        )
    }
}

@Composable
private fun VinylCover(
    track: Track,
    isPlaying: Boolean,
    position: Long,
    onSeekTo: (Long) -> Unit,
    onCoverArtLoaded: (ImageBitmap?) -> Unit,
    modifier: Modifier
) {
    val haptics = LocalHapticFeedback.current
    val currentPosition by rememberUpdatedState(position)
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)

    var rotation by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    // Spin up and wind down like a turntable
    val speed = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        speed.animateTo(
            targetValue = if (isPlaying) 1f else 0f,
            animationSpec = tween(if (isPlaying) 600 else 1400, easing = if (isPlaying) LinearEasing else FastOutSlowInEasing)
        )
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (last != 0L && !isDragging) {
                    val dt = (now - last) / 1_000_000_000f
                    rotation = (rotation + DEGREES_PER_SECOND * dt * speed.value) % 360f
                }
                last = now
            }
        }
    }

    var scrubPosition by remember { mutableFloatStateOf(0f) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(track) {
                var lastAngle = 0f
                var lastTick = 0
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        lastAngle = angleOf(offset, size.width / 2f, size.height / 2f)
                        scrubPosition = currentPosition.toFloat()
                        lastTick = 0
                    },
                    onDragEnd = {
                        isDragging = false
                        currentOnSeekTo(scrubPosition.toLong().coerceIn(0L, track.duration.toLong()))
                    },
                    onDragCancel = { isDragging = false },
                    onDrag = { change, _ ->
                        change.consume()
                        val angle = angleOf(change.position, size.width / 2f, size.height / 2f)
                        var delta = angle - lastAngle
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        lastAngle = angle
                        rotation = (rotation + delta + 360f) % 360f

                        // One full turn scrubs ten seconds
                        scrubPosition = (scrubPosition + delta / 360f * MS_PER_TURN)
                            .coerceIn(0f, track.duration.toFloat())

                        // A light tick every quarter second scrubbed
                        val tick = (scrubPosition / 250f).toInt()
                        if (tick != lastTick) {
                            lastTick = tick
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                )
            }
    ) {
        val grooveColor = Color.White.copy(alpha = 0.06f)
        val sheen = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)

        // The record
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .shadow(16.dp, CircleShape)
                .clip(CircleShape)
        ) {
            val radius = size.minDimension / 2f
            drawCircle(Color(0xFF111111), radius)
            // Grooves
            var r = radius * 0.98f
            while (r > radius * 0.36f) {
                drawCircle(grooveColor, r, style = Stroke(width = 1.dp.toPx()))
                r -= radius * 0.028f
            }
            // Light catching the vinyl, turning with the record
            rotate(rotation) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, sheen, Color.Transparent, sheen, Color.Transparent)
                    ),
                    radius = radius
                )
            }
        }

        // The label (cover art)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize(0.62f)
                .graphicsLayer { rotationZ = rotation }
                .clip(CircleShape)
        ) {
            CoverArt(
                uri = track.coverArtUri,
                onCoverArtLoaded = onCoverArtLoaded,
                modifier = Modifier.fillMaxSize()
            )
            // Spindle hole
            Canvas(modifier = Modifier.fillMaxSize(0.08f)) {
                drawCircle(Color(0xFF111111))
                drawCircle(Color.White.copy(alpha = .25f), style = Stroke(1.dp.toPx()))
            }
        }
    }
}

private fun angleOf(point: Offset, cx: Float, cy: Float): Float =
    Math.toDegrees(atan2((point.y - cy).toDouble(), (point.x - cx).toDouble())).toFloat()

/** About 7 seconds per revolution: slower than a real 33⅓ rpm, easier on the eyes. */
private const val DEGREES_PER_SECOND = 50f
private const val MS_PER_TURN = 10_000f
