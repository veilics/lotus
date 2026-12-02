package com.dn0ne.player.app.data.playback

import android.media.audiofx.PresetReverb
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.dn0ne.player.core.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Speed/pitch (slowed, nightcore), reverb and crossfade for the player.
 * Gapless playback is ExoPlayer's default and stays on when crossfade is off.
 */
@OptIn(UnstableApi::class)
class PlayerEffects(private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reverb: PresetReverb? = null
    private var player: ExoPlayer? = null

    // Fade-in after an automatic track change
    private var fadeInStartedAt = 0L
    private var fadeInDurationMs = 0L

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val fadeMs = settings.crossfadeSeconds.value * 1000L
            if (fadeMs > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                fadeInStartedAt = SystemClock.elapsedRealtime()
                // Shorter than the fade-out so the gap between songs stays small
                fadeInDurationMs = fadeMs / 2
            } else {
                fadeInDurationMs = 0
            }
        }
    }

    fun attach(player: ExoPlayer) {
        this.player = player
        player.addListener(listener)

        scope.launch {
            settings.playbackSpeed.collect { speed ->
                // Pitch follows speed like a turntable: below 1 = slowed, above 1 = nightcore
                player.playbackParameters = PlaybackParameters(speed, speed)
            }
        }

        scope.launch {
            settings.reverbLevel.collect { level -> applyReverb(player, level) }
        }

        scope.launch {
            while (isActive) {
                updateCrossfadeVolume(player)
                delay(50)
            }
        }
    }

    fun release() {
        player?.removeListener(listener)
        player?.clearAuxEffectInfo()
        player = null
        reverb?.release()
        reverb = null
        scope.cancel()
    }

    private fun applyReverb(player: ExoPlayer, level: Float) {
        try {
            if (level <= 0f) {
                player.clearAuxEffectInfo()
                reverb?.release()
                reverb = null
                return
            }
            // Auxiliary effects live on the global output mix (session 0)
            val effect = reverb ?: PresetReverb(1, 0).apply {
                preset = PresetReverb.PRESET_LARGEHALL
                enabled = true
            }.also { reverb = it }
            player.setAuxEffectInfo(AuxEffectInfo(effect.id, level.coerceIn(0f, 1f)))
        } catch (e: Exception) {
            Log.w(TAG, "Reverb isn't available on this device: ${e.message}")
            reverb?.release()
            reverb = null
        }
    }

    private fun updateCrossfadeVolume(player: ExoPlayer) {
        val fadeMs = settings.crossfadeSeconds.value * 1000L
        if (fadeMs <= 0) {
            if (player.volume != 1f) player.volume = 1f
            return
        }

        var volume = 1f

        val duration = player.duration
        val canFadeOut = player.isPlaying &&
                duration != C.TIME_UNSET &&
                duration > fadeMs * 2 &&
                player.repeatMode != Player.REPEAT_MODE_ONE &&
                player.hasNextMediaItem()
        if (canFadeOut) {
            val remaining = duration - player.currentPosition
            if (remaining < fadeMs) {
                volume = (remaining.toFloat() / fadeMs).coerceIn(0f, 1f)
            }
        }

        if (fadeInDurationMs > 0) {
            val elapsed = SystemClock.elapsedRealtime() - fadeInStartedAt
            if (elapsed < fadeInDurationMs) {
                volume = minOf(volume, elapsed.toFloat() / fadeInDurationMs)
            } else {
                fadeInDurationMs = 0
            }
        }

        // Ease so the fade sounds even to the ear
        val eased = volume * volume
        if (kotlin.math.abs(player.volume - eased) > 0.005f) player.volume = eased
    }

    private companion object {
        const val TAG = "PlayerEffects"
    }
}
