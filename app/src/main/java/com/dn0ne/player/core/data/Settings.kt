package com.dn0ne.player.core.data

import android.content.Context
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.dn0ne.player.app.domain.sort.PlaylistSort
import com.dn0ne.player.app.domain.sort.SortOrder
import com.dn0ne.player.app.domain.sort.TrackSort
import com.dn0ne.player.app.presentation.components.settings.Theme
import com.dn0ne.player.app.presentation.components.topbar.Tab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Settings(context: Context) {
    private val sharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val discordTokenStore = DiscordTokenStore(context).also {
        // Earlier test builds kept the token unencrypted here
        sharedPreferences.edit().remove("discord-token").apply()
    }

    private val handleAudioFocusKey = "audio-focus"

    private val replaceSearchWithFilterKey = "replace-search-with-filter"

    private val appearanceKey = "appearance"
    private val useDynamicColorKey = "use-dynamic-color"
    private val useAlbumArtColorKey = "use-album-art-color"
    private val paletteStyleKey = "palette-style"
    private val amoledDarkThemeKey = "amoled-dark-theme"

    private val lyricsFontSizeKey = "lyrics-font-size"
    private val lyricsFontWeightKey = "lyrics-font-weight"
    private val lyricsLineHeightKey = "lyrics-line-height"
    private val lyricsLetterSpacingKey = "lyrics-letter-spacing"
    private val lyricsAlignmentKey = "lyrics-alignment"
    private val useDarkPaletteOnLyricsSheetKey = "dark-palette-on-lyrics-sheet"

    private val areRisksOfMetadataEditingAcceptedKey = "metadata-editing-dialog"

    private val matchDurationWhenSearchMetadataKey = "match-duration"

    private val trackSortKey = "track-sort-key"
    private val trackSortOrderKey = "track-sort-order-key"
    private val playlistSortKey = "playlist-sort-key"
    private val playlistSortOrderKey = "playlist-sort-order-key"

    private val isScanModeInclusiveKey = "is-scan-mode-inclusive"
    private val ignoreShortTracksKey = "exclude-short-tracks"
    private val scanMusicFolderKey = "scan-music-in-music"
    private val extraScanFoldersKey = "extra-scan-folders"
    private val excludedScanFoldersKey = "excluded-scan-folders"
    private val scanOnAppLaunchKey = "scan-on-app-launch"

    private val tabOrderKey = "tab-order"
    private val defaultTabKey = "default-tab"

    private val jumpToBeginningKey = "jump-to-beginning"

    private val gridPlaylistsKey = "grid-playlists"

    private val discordRpcEnabledKey = "discord-rpc-enabled"
    private val discordUsernameKey = "discord-username"
    private val discordUploadArtworkKey = "discord-upload-artwork"

    var handleAudioFocus: Boolean
        get() = sharedPreferences.getBoolean(handleAudioFocusKey, true)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(handleAudioFocusKey, value)
                apply()
            }
        }

    private val _replaceSearchWithFilter = MutableStateFlow(
        sharedPreferences.getBoolean(replaceSearchWithFilterKey, false)
    )
    val replaceSearchWithFilter = _replaceSearchWithFilter.asStateFlow()
    fun updateReplaceSearchWithFilter(value: Boolean) {
        _replaceSearchWithFilter.update { value  }
        with(sharedPreferences.edit()) {
            putBoolean(replaceSearchWithFilterKey, value)
            apply()
        }
    }

    private val _appearance = MutableStateFlow(
        Theme.Appearance.entries[sharedPreferences.getInt(appearanceKey, 0)]
    )
    val appearance = _appearance.asStateFlow()
    fun updateAppearance(appearance: Theme.Appearance) {
        _appearance.update {
            appearance
        }
        with(sharedPreferences.edit()) {
            putInt(appearanceKey, appearance.ordinal)
            apply()
        }
    }

    private val _useDynamicColor = MutableStateFlow(
        sharedPreferences.getBoolean(useDynamicColorKey, true)
    )
    val useDynamicColor = _useDynamicColor.asStateFlow()
    fun updateUseDynamicColor(value: Boolean) {
        _useDynamicColor.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(useDynamicColorKey, value)
            apply()
        }
    }

    private val _useAlbumArtColor = MutableStateFlow(
        sharedPreferences.getBoolean(useAlbumArtColorKey, true)
    )
    val useAlbumArtColor = _useAlbumArtColor.asStateFlow()
    fun updateUseAlbumArtColor(value: Boolean) {
        _useAlbumArtColor.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(useAlbumArtColorKey, value)
            apply()
        }
    }

    private val _paletteStyle = MutableStateFlow(
        Theme.PaletteStyle.entries[sharedPreferences.getInt(paletteStyleKey, 0)]
    )
    val paletteStyle = _paletteStyle.asStateFlow()
    fun updatePaletteStyle(paletteStyle: Theme.PaletteStyle) {
        _paletteStyle.update {
            paletteStyle
        }
        with(sharedPreferences.edit()) {
            putInt(paletteStyleKey, paletteStyle.ordinal)
            apply()
        }
    }

    private val _amoledDarkTheme = MutableStateFlow(
        sharedPreferences.getBoolean(amoledDarkThemeKey, false)
    )
    val amoledDarkTheme = _amoledDarkTheme.asStateFlow()
    fun updateAmoledDarkTheme(value: Boolean) {
        _amoledDarkTheme.update {
            value
        }
        with(sharedPreferences.edit()) {
            putBoolean(amoledDarkThemeKey, value)
            apply()
        }
    }

    var lyricsFontSize: TextUnit
        get() = sharedPreferences.getFloat(lyricsFontSizeKey, 28f).sp
        set(value) {
            with(sharedPreferences.edit()) {
                putFloat(lyricsFontSizeKey, value.value)
                apply()
            }
        }

    var lyricsFontWeight: Int
        get() = sharedPreferences.getInt(lyricsFontWeightKey, 600)
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(lyricsFontWeightKey, value)
                apply()
            }
        }

    var lyricsLineHeight: TextUnit
        get() = sharedPreferences.getFloat(lyricsLineHeightKey, 32f).sp
        set(value) {
            with(sharedPreferences.edit()) {
                putFloat(lyricsLineHeightKey, value.value)
                apply()
            }
        }

    var lyricsLetterSpacing: TextUnit
        get() = sharedPreferences.getFloat(lyricsLetterSpacingKey, 0f).sp
        set(value) {
            with(sharedPreferences.edit()) {
                putFloat(lyricsLetterSpacingKey, value.value)
                apply()
            }
        }

    var lyricsAlignment: TextAlign
        get() = when (sharedPreferences.getInt(lyricsAlignmentKey, 0)) {
            1 -> TextAlign.Center
            2 -> TextAlign.End
            else -> TextAlign.Start
        }
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(
                    lyricsAlignmentKey,
                    when (value) {
                        TextAlign.Center -> 1
                        TextAlign.End -> 2
                        else -> 0
                    }
                )
                apply()
            }
        }

    fun resetLyricsStyle() {
        with(sharedPreferences.edit()) {
            remove(lyricsFontSizeKey)
            remove(lyricsFontWeightKey)
            remove(lyricsLineHeightKey)
            remove(lyricsLetterSpacingKey)
            remove(lyricsAlignmentKey)
            apply()
        }
    }

    var useDarkPaletteOnLyricsSheet: Boolean
        get() = sharedPreferences.getBoolean(useDarkPaletteOnLyricsSheetKey, true)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(useDarkPaletteOnLyricsSheetKey, value)
                apply()
            }
        }

    var areRisksOfMetadataEditingAccepted: Boolean
        get() = sharedPreferences.getBoolean(areRisksOfMetadataEditingAcceptedKey, false)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(areRisksOfMetadataEditingAcceptedKey, value)
                apply()
            }
        }

    var matchDurationWhenSearchMetadata: Boolean
        get() = sharedPreferences.getBoolean(matchDurationWhenSearchMetadataKey, true)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(matchDurationWhenSearchMetadataKey, value)
                apply()
            }
        }

    var trackSort: TrackSort
        get() = TrackSort.entries[sharedPreferences.getInt(trackSortKey, 0)]
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(trackSortKey, value.ordinal)
                apply()
            }
        }

    var trackSortOrder: SortOrder
        get() = SortOrder.entries[sharedPreferences.getInt(trackSortOrderKey, 0)]
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(trackSortOrderKey, value.ordinal)
                apply()
            }
        }

    var playlistSort: PlaylistSort
        get() = PlaylistSort.entries[sharedPreferences.getInt(playlistSortKey, 0)]
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(playlistSortKey, value.ordinal)
                apply()
            }
        }

    var playlistSortOrder: SortOrder
        get() = SortOrder.entries[sharedPreferences.getInt(playlistSortOrderKey, 0)]
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(playlistSortOrderKey, value.ordinal)
                apply()
            }
        }

    private val _isScanModeInclusive = MutableStateFlow(
        sharedPreferences.getBoolean(isScanModeInclusiveKey, true)
    )
    val isScanModeInclusive = _isScanModeInclusive.asStateFlow()
    fun updateIsScanModeInclusive(value: Boolean) {
        _isScanModeInclusive.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(isScanModeInclusiveKey, value)
            apply()
        }
    }

    var ignoreShortTracks: Boolean
        get() = sharedPreferences.getBoolean(ignoreShortTracksKey, true)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(ignoreShortTracksKey, value)
                apply()
            }
        }

    private val _scanMusicFolder = MutableStateFlow(
        sharedPreferences.getBoolean(scanMusicFolderKey, true)
    )
    val scanMusicFolder = _scanMusicFolder.asStateFlow()
    fun updateScanMusicFolder(value: Boolean) {
        _scanMusicFolder.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(scanMusicFolderKey, value)
            apply()
        }
    }

    private val _extraScanFolders = MutableStateFlow(
        sharedPreferences.getStringSet(extraScanFoldersKey, setOf<String>()) ?: setOf<String>()
    )
    val extraScanFolders = _extraScanFolders.asStateFlow()
    fun updateExtraScanFolders(value: Set<String>) {
        _extraScanFolders.update { value }
        with(sharedPreferences.edit()) {
            putStringSet(extraScanFoldersKey, value)
            apply()
        }
    }

    private val _excludedScanFolders = MutableStateFlow(
        sharedPreferences.getStringSet(excludedScanFoldersKey, setOf<String>()) ?: setOf<String>()
    )
    val excludedScanFolders = _excludedScanFolders.asStateFlow()
    fun updateExcludedScanFolders(value: Set<String>) {
        _excludedScanFolders.update { value }
        with(sharedPreferences.edit()) {
            putStringSet(excludedScanFoldersKey, value)
            apply()
        }
    }

    private val _scanOnAppLaunch = MutableStateFlow(
        sharedPreferences.getBoolean(scanOnAppLaunchKey, true)
    )
    val scanOnAppLaunch = _scanOnAppLaunch.asStateFlow()
    fun updateScanOnAppLaunch(value: Boolean) {
        _scanOnAppLaunch.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(scanOnAppLaunchKey, value)
            apply()
        }
    }

    private val _tabs = MutableStateFlow(
        sharedPreferences.getString(tabOrderKey, null)?.let {
            it.split(";").map {
                Tab.valueOf(it)
            }
        } ?: Tab.entries.toList()
    )
    val tabs = _tabs.asStateFlow()
    fun updateTabOrder(tabs: List<Tab>) {
        _tabs.update { tabs }
        with(sharedPreferences.edit()) {
            putString(tabOrderKey, tabs.map { it.name }.joinToString(";"))
            apply()
        }
    }

    var defaultTab: Tab
        get() = Tab.entries[sharedPreferences.getInt(defaultTabKey, 1)]
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(defaultTabKey, value.ordinal)
                apply()
            }
        }

    var jumpToBeginning: Boolean
        get() = sharedPreferences.getBoolean(jumpToBeginningKey, true)
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(jumpToBeginningKey, value)
                apply()
            }
        }

    private val _gridPlaylist = MutableStateFlow(
        sharedPreferences.getBoolean(gridPlaylistsKey, true)
    )
    val gridPlaylists = _gridPlaylist.asStateFlow()
    fun updateGridPlaylists(value: Boolean) {
        _gridPlaylist.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(gridPlaylistsKey, value)
            apply()
        }
    }

    private val _discordRpcEnabled = MutableStateFlow(
        sharedPreferences.getBoolean(discordRpcEnabledKey, false)
    )
    val discordRpcEnabled = _discordRpcEnabled.asStateFlow()
    fun updateDiscordRpcEnabled(value: Boolean) {
        _discordRpcEnabled.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(discordRpcEnabledKey, value)
            apply()
        }
    }

    private val _discordCredentials = MutableStateFlow(
        discordTokenStore.read()?.let {
            runCatching { Json.decodeFromString<DiscordCredentials>(it) }.getOrNull()
        }
    )
    val discordCredentials = _discordCredentials.asStateFlow()

    /** Saves the sign-in (encrypted). Only cleared when the user logs out. */
    fun updateDiscordCredentials(value: DiscordCredentials?) {
        _discordCredentials.update { value }
        discordTokenStore.write(value?.let { Json.encodeToString(it) })
        _discordLoginRejected.update { false }
    }

    /** OAuth state between opening Discord's sign-in page and its callback. */
    var discordPendingLogin: String?
        get() = discordTokenStore.readPending()
        set(value) = discordTokenStore.writePending(value)

    private val _discordUploadArtwork = MutableStateFlow(
        sharedPreferences.getBoolean(discordUploadArtworkKey, false)
    )
    val discordUploadArtwork = _discordUploadArtwork.asStateFlow()
    fun updateDiscordUploadArtwork(value: Boolean) {
        _discordUploadArtwork.update { value }
        with(sharedPreferences.edit()) {
            putBoolean(discordUploadArtworkKey, value)
            apply()
        }
    }

    private val _discordUsername = MutableStateFlow(
        sharedPreferences.getString(discordUsernameKey, null)
    )
    val discordUsername = _discordUsername.asStateFlow()
    fun updateDiscordUsername(value: String?) {
        _discordUsername.update { value }
        with(sharedPreferences.edit()) {
            if (value == null) remove(discordUsernameKey) else putString(discordUsernameKey, value)
            apply()
        }
    }

    /**
     * Set when Discord refuses the saved login. Kept in memory only, so the
     * saved login is tried again the next time the app starts.
     */
    private val _discordLoginRejected = MutableStateFlow(false)
    val discordLoginRejected = _discordLoginRejected.asStateFlow()
    fun updateDiscordLoginRejected(value: Boolean) {
        _discordLoginRejected.update { value }
    }


    // --- Player extras -------------------------------------------------------

    private fun boolFlow(key: String, default: Boolean) =
        MutableStateFlow(sharedPreferences.getBoolean(key, default))

    private fun putBool(key: String, value: Boolean) =
        sharedPreferences.edit().putBoolean(key, value).apply()

    private fun putFloat(key: String, value: Float) =
        sharedPreferences.edit().putFloat(key, value).apply()

    private fun putInt(key: String, value: Int) =
        sharedPreferences.edit().putInt(key, value).apply()

    /** 0 = default, 1 = breathing, 2 = vinyl */
    private val _coverStyle = MutableStateFlow(sharedPreferences.getInt("cover-style", COVER_STYLE_DEFAULT))
    val coverStyle = _coverStyle.asStateFlow()
    fun updateCoverStyle(value: Int) {
        _coverStyle.update { value }
        putInt("cover-style", value)
    }

    /** Playback speed; pitch follows speed like a record (slowed / nightcore). */
    private val _playbackSpeed = MutableStateFlow(sharedPreferences.getFloat("playback-speed", 1f))
    val playbackSpeed = _playbackSpeed.asStateFlow()
    fun updatePlaybackSpeed(value: Float) {
        _playbackSpeed.update { value }
        putFloat("playback-speed", value)
    }

    /** Reverb send level, 0..1. */
    private val _reverbLevel = MutableStateFlow(sharedPreferences.getFloat("reverb-level", 0f))
    val reverbLevel = _reverbLevel.asStateFlow()
    fun updateReverbLevel(value: Float) {
        _reverbLevel.update { value }
        putFloat("reverb-level", value)
    }

    /** Crossfade length in seconds, 0 = off (gapless). */
    private val _crossfadeSeconds = MutableStateFlow(sharedPreferences.getInt("crossfade-seconds", 0))
    val crossfadeSeconds = _crossfadeSeconds.asStateFlow()
    fun updateCrossfadeSeconds(value: Int) {
        _crossfadeSeconds.update { value }
        putInt("crossfade-seconds", value)
    }

    private val _autoMostPlayedPlaylist = boolFlow("auto-most-played-playlist", false)
    val autoMostPlayedPlaylist = _autoMostPlayedPlaylist.asStateFlow()
    fun updateAutoMostPlayedPlaylist(value: Boolean) {
        _autoMostPlayedPlaylist.update { value }
        putBool("auto-most-played-playlist", value)
    }

    private val _discordShowLyrics = boolFlow("discord-show-lyrics", false)
    val discordShowLyrics = _discordShowLyrics.asStateFlow()
    fun updateDiscordShowLyrics(value: Boolean) {
        _discordShowLyrics.update { value }
        putBool("discord-show-lyrics", value)
    }

    private val _showUnlocks = boolFlow("show-unlocks", true)
    val showUnlocks = _showUnlocks.asStateFlow()
    fun updateShowUnlocks(value: Boolean) {
        _showUnlocks.update { value }
        putBool("show-unlocks", value)
    }

    companion object {
        /**
         * Lotus' Discord application (Social SDK enabled, Public Client,
         * redirect lotus-auth://discord/callback).
         */
        const val DISCORD_APPLICATION_ID = "1547988142965915658"

        const val COVER_STYLE_DEFAULT = 0
        const val COVER_STYLE_BREATHING = 1
        const val COVER_STYLE_VINYL = 2
    }
}
