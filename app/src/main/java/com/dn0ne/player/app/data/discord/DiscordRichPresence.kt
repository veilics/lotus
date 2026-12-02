package com.dn0ne.player.app.data.discord

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dn0ne.player.R
import com.dn0ne.player.core.data.Settings
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Mirrors the player state to the user's Discord profile as a
 * "Listening to" activity with cover art, artist and a progress bar.
 *
 * Must be attached to the player from the main thread.
 */
class DiscordRichPresence(
    private val context: Context,
    private val settings: Settings,
    private val httpClient: HttpClient,
) {
    private data class NowPlaying(
        val title: String,
        val artist: String?,
        val album: String?,
        val positionMs: Long,
        val durationMs: Long?,
        val isPlaying: Boolean,
        val capturedAt: Long = System.currentTimeMillis()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val assets = DiscordAssetResolver(httpClient)
    private val gateway = DiscordGateway(
        scope = scope,
        onAuthFailed = {
            // Keep the saved login (only the user logs out), but stop using it
            // until the app restarts so a bad token isn't retried over and over
            settings.updateDiscordLoginRejected(true)
            settings.discordToken.value?.let { token ->
                scope.launch {
                    val result = DiscordAccount.check(httpClient, token)
                    DiscordStatus.set("Login check after rejection: $result")
                }
            }
        }
    )

    private val nowPlaying = MutableStateFlow<NowPlaying?>(null)
    private var player: Player? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                capture(player)
            }
        }
    }

    init {
        observe()
    }

    fun attach(player: Player) {
        this.player?.removeListener(listener)
        this.player = player
        player.addListener(listener)
        capture(player)
    }

    fun release() {
        player?.removeListener(listener)
        player = null
        gateway.close()
        scope.cancel()
    }

    private fun capture(player: Player) {
        val item = player.currentMediaItem
        if (item == null) {
            nowPlaying.value = null
            return
        }

        val metadata = player.mediaMetadata
        nowPlaying.value = NowPlaying(
            title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
                ?: metadata.displayTitle?.toString()?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.unknown_title),
            artist = (metadata.artist ?: metadata.albumArtist)?.toString()
                ?.takeIf { it.isNotBlank() },
            album = metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() },
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 },
            isPlaying = player.isPlaying
        )
    }

    @OptIn(FlowPreview::class)
    private fun observe() {
        scope.launch {
            combine(
                settings.discordRpcEnabled,
                settings.discordToken,
                settings.discordApplicationId,
                settings.discordLoginRejected,
                nowPlaying.debounce(1_000)
            ) { enabled, token, applicationId, loginRejected, track ->
                State(enabled && !loginRejected, token, applicationId, track)
            }.collectLatest { state ->
                val token = state.token
                if (!state.enabled || token.isNullOrBlank()) {
                    DiscordStatus.set(
                        when {
                            token.isNullOrBlank() -> "Not logged in"
                            else -> "Off"
                        }
                    )
                    gateway.setActivity(null)
                    gateway.disconnect()
                    return@collectLatest
                }

                val track = state.track
                if (track == null || !track.isPlaying) {
                    if (!gateway.isConnected) DiscordStatus.set("Waiting for a song to play")
                    gateway.setActivity(null)
                    // Keep the session around for a bit in case playback resumes
                    delay(IDLE_DISCONNECT_DELAY_MS)
                    gateway.disconnect()
                    return@collectLatest
                }

                gateway.connect(token)
                val applicationId = state.applicationId.takeIf { it.matches(SNOWFLAKE) } ?: ""
                gateway.setActivity(buildActivity(track, token, applicationId))
            }
        }
    }

    private data class State(
        val enabled: Boolean,
        val token: String?,
        val applicationId: String,
        val track: NowPlaying?
    )

    private suspend fun buildActivity(
        track: NowPlaying,
        token: String,
        applicationId: String
    ): JsonObject {
        val images = if (applicationId.isNotBlank()) {
            val cover = assets.findCoverUrl(track.artist, track.album, track.title)
            assets.toDiscordAssets(
                applicationId = applicationId,
                token = token,
                urls = listOfNotNull(cover, APP_ICON_URL)
            ).let { converted ->
                (cover?.let { converted[it] }) to converted[APP_ICON_URL]
            }
        } else {
            null to null
        }
        val (largeImage, smallImage) = images

        return buildJsonObject {
            put("name", APP_NAME)
            put("type", ACTIVITY_TYPE_LISTENING)
            // Show "Listening to <artist>" in the member list
            put("status_display_type", if (track.artist != null) 1 else 0)
            if (applicationId.isNotBlank()) {
                put("application_id", applicationId)
            }

            put("details", fit(track.title))
            track.artist?.let { put("state", fit(it)) }

            track.durationMs?.let { duration ->
                val start = track.capturedAt - track.positionMs
                put("timestamps", buildJsonObject {
                    put("start", start)
                    put("end", start + duration)
                })
            }

            if (largeImage != null || smallImage != null) {
                put("assets", buildJsonObject {
                    if (largeImage != null) {
                        put("large_image", largeImage)
                        track.album?.let { put("large_text", fit(it)) }
                        smallImage?.let {
                            put("small_image", it)
                            put("small_text", APP_NAME)
                        }
                    } else if (smallImage != null) {
                        put("large_image", smallImage)
                        track.album?.let { put("large_text", fit(it)) }
                    }
                })
            }
        }
    }

    /** Discord requires activity strings to be 2..128 characters long. */
    private fun fit(text: String): String {
        val trimmed = if (text.length > 128) text.take(127) + "…" else text
        return trimmed.padEnd(2, '⠀')
    }

    private companion object {
        const val APP_NAME = "Lotus"
        const val ACTIVITY_TYPE_LISTENING = 2
        val SNOWFLAKE = Regex("\\d{17,20}")
        const val IDLE_DISCONNECT_DELAY_MS = 10 * 60_000L
        const val APP_ICON_URL =
            "https://raw.githubusercontent.com/dn0ne/lotus/master/fastlane/metadata/android/en-US/images/icon.png"
    }
}
