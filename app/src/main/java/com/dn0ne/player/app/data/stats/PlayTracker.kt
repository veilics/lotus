package com.dn0ne.player.app.data.stats

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dn0ne.player.app.domain.stats.ListenEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Records how long each track is actually listened to. Attach to the player
 * on the main thread.
 */
class PlayTracker(private val repository: StatsRepository) {
    // Not cancelled on release so the last session is still written
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Session(
        val uri: String,
        val startedAt: Long,
        var title: String? = null,
        var artist: String? = null,
        var album: String? = null,
        var durationMs: Long = 0,
        var listenedMs: Long = 0,
        var playingSince: Long? = null,
    )

    private var player: Player? = null
    private var session: Session? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            val player = player ?: return
            finish(reachedEnd = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            start(player)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // e.g. replaying after the queue ended
            if (isPlaying && session == null) player?.let { start(it) }
            val current = session ?: return
            if (isPlaying) {
                if (current.playingSince == null) current.playingSince = SystemClock.elapsedRealtime()
            } else {
                pause(current)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                finish(reachedEnd = true)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val current = session ?: return
            if (events.containsAny(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                val metadata = player.mediaMetadata
                metadata.title?.toString()?.takeIf { it.isNotBlank() }?.let { current.title = it }
                (metadata.artist ?: metadata.albumArtist)?.toString()?.takeIf { it.isNotBlank() }
                    ?.let { current.artist = it }
                metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { current.album = it }
                player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { current.durationMs = it }
            }
        }
    }

    fun attach(player: Player) {
        this.player = player
        player.addListener(listener)
        start(player)
    }

    fun release() {
        finish(reachedEnd = false)
        player?.removeListener(listener)
        player = null
    }

    private fun start(player: Player) {
        val item = player.currentMediaItem ?: run {
            session = null
            return
        }
        val uri = item.localConfiguration?.uri?.toString() ?: item.mediaId
        session = Session(uri = uri, startedAt = System.currentTimeMillis()).apply {
            val metadata = player.mediaMetadata
            title = metadata.title?.toString()
            artist = (metadata.artist ?: metadata.albumArtist)?.toString()
            album = metadata.albumTitle?.toString()
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
            if (player.isPlaying) playingSince = SystemClock.elapsedRealtime()
        }
    }

    private fun pause(current: Session) {
        current.playingSince?.let {
            current.listenedMs += SystemClock.elapsedRealtime() - it
        }
        current.playingSince = null
    }

    private fun finish(reachedEnd: Boolean) {
        val current = session ?: return
        session = null
        pause(current)

        val listened = current.listenedMs
        if (listened < MIN_RECORDED_MS) return

        val duration = current.durationMs
        val counted = if (duration > 0) {
            listened >= minOf(COUNTED_MS, duration / 2)
        } else listened >= COUNTED_MS
        val completed = duration > 0 && (
                listened >= duration * 9 / 10 ||
                        (reachedEnd && listened >= duration * 7 / 10)
                )

        val event = ListenEvent(
            uri = current.uri,
            title = current.title,
            artist = current.artist,
            album = current.album,
            startedAt = current.startedAt,
            listenedMs = listened,
            counted = counted,
            completed = completed,
        )
        scope.launch {
            runCatching { repository.record(event) }
        }
    }

    private companion object {
        const val MIN_RECORDED_MS = 10_000L
        const val COUNTED_MS = 30_000L
    }
}
