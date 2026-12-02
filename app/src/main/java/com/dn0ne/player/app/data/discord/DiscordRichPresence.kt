package com.dn0ne.player.app.data.discord

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dn0ne.player.R
import androidx.media3.common.MediaItem
import com.dn0ne.player.app.data.remote.lyrics.LyricsProvider
import com.dn0ne.player.app.data.repository.LyricsRepository
import com.dn0ne.player.app.domain.result.Result
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.core.data.DiscordCredentials
import com.dn0ne.player.core.data.Settings
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream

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
    private val lyricsRepository: LyricsRepository,
    private val lyricsProvider: LyricsProvider,
) {
    private data class NowPlaying(
        val title: String,
        val artist: String?,
        val album: String?,
        val positionMs: Long,
        val durationMs: Long?,
        val isPlaying: Boolean,
        val artwork: ByteArray?,
        val mediaUri: Uri?,
        val capturedAt: Long = System.currentTimeMillis()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val assets = DiscordAssetResolver(httpClient)
    private val gateway = DiscordGateway(
        scope = scope,
        onAuthFailed = { scope.launch { handleRejectedToken() } }
    )

    @Volatile private var lastForcedRefreshAt = 0L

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
            isPlaying = player.isPlaying,
            artwork = metadata.artworkData,
            mediaUri = item.localConfiguration?.uri,
        )
    }

    @OptIn(FlowPreview::class)
    private fun observe() {
        scope.launch {
            combine(
                settings.discordRpcEnabled,
                settings.discordCredentials,
                settings.discordLoginRejected,
                settings.discordShowLyrics,
                nowPlaying.debounce(1_000)
            ) { enabled, credentials, loginRejected, showLyrics, track ->
                State(enabled && !loginRejected, credentials, track, showLyrics)
            }.collectLatest { state ->
                val credentials = state.credentials
                if (!state.enabled || credentials == null) {
                    DiscordStatus.set(if (credentials == null) "Not signed in" else "Off")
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

                // Renew the token ahead of expiry; saving it restarts this flow
                if (credentials.expiresWithin(REFRESH_AHEAD_MS) && refreshCredentials(credentials)) {
                    return@collectLatest
                }

                gateway.connect(credentials.accessToken, credentials.applicationId)
                val activity = buildActivity(track, credentials)
                gateway.setActivity(activity)

                val lines = if (state.showLyrics) syncedLyricsFor(track) else null
                if (!lines.isNullOrEmpty()) {
                    // Follow the song and swap in the current line; the gateway
                    // sends at most one update every few seconds
                    var lastIndex = -2
                    while (true) {
                        val elapsed = (System.currentTimeMillis() - track.capturedAt) *
                                settings.playbackSpeed.value
                        val position = track.positionMs + elapsed.toLong()
                        val index = lines.indexOfLast { it.first <= position }
                        if (index != lastIndex) {
                            lastIndex = index
                            val line = lines.getOrNull(index)?.second
                                ?.takeIf { it.isNotBlank() } ?: "♪"
                            gateway.setActivity(withLyricLine(activity, track, line))
                        }
                        delay(250)
                    }
                }
            }
        }
    }

    private data class State(
        val enabled: Boolean,
        val credentials: DiscordCredentials?,
        val track: NowPlaying?,
        val showLyrics: Boolean,
    )

    // track uri -> synced lines (empty list = none found)
    private val lyricsCache = android.util.LruCache<String, List<Pair<Int, String>>>(50)

    private suspend fun syncedLyricsFor(track: NowPlaying): List<Pair<Int, String>>? {
        val uri = track.mediaUri ?: return null
        val key = uri.toString()
        lyricsCache.get(key)?.let { return it }

        val cached = runCatching { lyricsRepository.getLyricsByUri(key) }.getOrNull()
        val lyrics = cached ?: run {
            if (track.artist == null || track.durationMs == null) return@run null
            val result = lyricsProvider.getLyrics(
                Track(
                    uri = uri,
                    mediaItem = MediaItem.fromUri(uri),
                    coverArtUri = Uri.EMPTY,
                    duration = track.durationMs.toInt(),
                    size = 0,
                    dateModified = 0,
                    data = "",
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                )
            )
            when (result) {
                is Result.Success -> result.data.also {
                    runCatching { lyricsRepository.insertLyrics(it) }
                }
                is Result.Error -> null
            }
        }

        val lines = lyrics?.synced.orEmpty()
        lyricsCache.put(key, lines)
        return lines
    }

    /** Title and artist on the first line, the current lyric on the second. */
    private fun withLyricLine(base: JsonObject, track: NowPlaying, line: String): JsonObject =
        JsonObject(base.toMutableMap().apply {
            put("details", JsonPrimitive(fit(listOfNotNull(track.title, track.artist).joinToString(" · "))))
            put("state", JsonPrimitive(fit(line)))
            put("status_display_type", JsonPrimitive(STATUS_DISPLAY_DETAILS))
        })

    /** Returns true if new credentials were saved. */
    private suspend fun refreshCredentials(credentials: DiscordCredentials): Boolean {
        val refreshToken = credentials.refreshToken ?: return false
        return try {
            DiscordStatus.set("Renewing Discord sign-in…")
            val renewed = DiscordOAuth.refresh(httpClient, credentials.applicationId, refreshToken)
            settings.updateDiscordCredentials(renewed)
            DiscordStatus.set("Discord sign-in renewed")
            true
        } catch (e: DiscordOAuth.InvalidGrantException) {
            DiscordStatus.set("Discord sign-in expired, sign in again")
            settings.updateDiscordLoginRejected(true)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiscordStatus.set("Couldn't renew sign-in: ${e.message}")
            false
        }
    }

    private suspend fun handleRejectedToken() {
        val credentials = settings.discordCredentials.value ?: return
        val now = System.currentTimeMillis()
        // Try renewing once; if Discord rejects the fresh token too, stop
        if (now - lastForcedRefreshAt > 10 * 60_000L) {
            lastForcedRefreshAt = now
            if (refreshCredentials(credentials)) return
        }
        settings.updateDiscordLoginRejected(true)
    }

    private suspend fun buildActivity(
        track: NowPlaying,
        credentials: DiscordCredentials,
    ): JsonObject {
        val applicationId = credentials.applicationId
        val cover = assets.findCoverUrl(track.artist, track.album, track.title)
            ?: if (settings.discordUploadArtwork.value) {
                loadArtworkJpeg(track)?.let { assets.uploadArtwork(it) }
            } else null
        val converted = assets.toDiscordAssets(
            applicationId = applicationId,
            token = credentials.accessToken,
            urls = listOfNotNull(cover, APP_ICON_URL)
        )
        val largeImage = cover?.let { converted[it] }
        val smallImage = converted[APP_ICON_URL]

        return buildJsonObject {
            put("name", APP_NAME)
            put("type", ACTIVITY_TYPE_LISTENING)
            put("application_id", applicationId)
            // Show "Listening to <artist>" instead of the app name
            put("status_display_type", if (track.artist != null) STATUS_DISPLAY_STATE else STATUS_DISPLAY_NAME)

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

    /** The track's own cover, scaled down to at most 512 px, as JPEG. */
    private fun loadArtworkJpeg(track: NowPlaying): ByteArray? = try {
        val bitmap = track.artwork?.let { bytes ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= ARTWORK_SIZE &&
                bounds.outHeight / (sample * 2) >= ARTWORK_SIZE
            ) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } ?: track.mediaUri?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q }?.let {
            // Folder or MediaStore album art when nothing is embedded
            context.contentResolver.loadThumbnail(it, Size(ARTWORK_SIZE, ARTWORK_SIZE), null)
        }

        bitmap?.let {
            val scale = ARTWORK_SIZE.toFloat() / maxOf(it.width, it.height)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    it, (it.width * scale).toInt(), (it.height * scale).toInt(), true
                )
            } else it
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Discord requires activity strings to be 2..128 characters long. */
    private fun fit(text: String): String {
        val trimmed = if (text.length > 128) text.take(127) + "…" else text
        return trimmed.padEnd(2, '⠀')
    }

    private companion object {
        const val APP_NAME = "Lotus"
        const val ACTIVITY_TYPE_LISTENING = 2
        const val ARTWORK_SIZE = 512
        const val STATUS_DISPLAY_NAME = 0
        const val STATUS_DISPLAY_STATE = 1
        const val STATUS_DISPLAY_DETAILS = 2
        const val REFRESH_AHEAD_MS = 24 * 60 * 60_000L
        const val IDLE_DISCONNECT_DELAY_MS = 10 * 60_000L
        const val APP_ICON_URL =
            "https://raw.githubusercontent.com/dn0ne/lotus/master/fastlane/metadata/android/en-US/images/icon.png"
    }
}
