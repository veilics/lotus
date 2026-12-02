package com.dn0ne.player.app.presentation.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dn0ne.player.R
import com.dn0ne.player.core.data.Settings
import kotlin.math.abs
import kotlin.math.roundToInt

private data class SoundPreset(val labelRes: Int, val speed: Float, val reverb: Float)

private val soundPresets = listOf(
    SoundPreset(R.string.preset_off, 1f, 0f),
    SoundPreset(R.string.preset_slowed, 0.8f, 0.5f),
    SoundPreset(R.string.preset_nightcore, 1.25f, 0f),
)

@Composable
private fun SettingHeader(icon: ImageVector, title: String, supportingText: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SegmentedChoice(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
}

/** Default / breathing / vinyl cover on the player. */
@Composable
fun CoverStyleSetting(settings: Settings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val style by settings.coverStyle.collectAsState()
    Column(modifier = modifier.fillMaxWidth()) {
        SettingHeader(
            icon = Icons.Rounded.Album,
            title = context.resources.getString(R.string.cover_style),
            supportingText = context.resources.getString(R.string.cover_style_explain)
        )
        Spacer(Modifier.height(12.dp))
        SegmentedChoice(
            labels = listOf(
                context.resources.getString(R.string.cover_style_default),
                context.resources.getString(R.string.cover_style_breathing),
                context.resources.getString(R.string.cover_style_vinyl),
            ),
            selectedIndex = style,
            onSelect = settings::updateCoverStyle
        )
    }
}

@Composable
fun UnlocksSetting(settings: Settings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val showUnlocks by settings.showUnlocks.collectAsState()
    SettingSwitch(
        title = context.resources.getString(R.string.show_unlocks),
        supportingText = context.resources.getString(R.string.show_unlocks_explain),
        icon = Icons.Rounded.AutoAwesome,
        isChecked = showUnlocks,
        onCheckedChange = settings::updateShowUnlocks,
        modifier = modifier.fillMaxWidth()
    )
}

/** Slowed + reverb, nightcore, or custom speed and reverb. */
@Composable
fun SoundEffectsSettings(settings: Settings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val speed by settings.playbackSpeed.collectAsState()
    val reverb by settings.reverbLevel.collectAsState()
    val selected = soundPresets.indexOfFirst {
        abs(it.speed - speed) < 0.001f && abs(it.reverb - reverb) < 0.001f
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingHeader(
            icon = Icons.Rounded.GraphicEq,
            title = context.resources.getString(R.string.sound_effects),
            supportingText = context.resources.getString(R.string.sound_effects_explain)
        )
        SegmentedChoice(
            labels = soundPresets.map { context.resources.getString(it.labelRes) },
            selectedIndex = selected,
            onSelect = {
                settings.updatePlaybackSpeed(soundPresets[it].speed)
                settings.updateReverbLevel(soundPresets[it].reverb)
            }
        )
        SettingSlider(
            title = context.resources.getString(R.string.speed),
            value = speed,
            valueToShow = "%.2f×".format(speed),
            onValueChange = { settings.updatePlaybackSpeed((it * 20).roundToInt() / 20f) },
            onValueChangeFinished = {},
            steps = 19,
            valueRange = 0.5f..1.5f,
            modifier = Modifier.fillMaxWidth()
        )
        SettingSlider(
            title = context.resources.getString(R.string.reverb),
            value = reverb,
            valueToShow = "${(reverb * 100).roundToInt()}%",
            onValueChange = { settings.updateReverbLevel((it * 20).roundToInt() / 20f) },
            onValueChangeFinished = {},
            steps = 19,
            valueRange = 0f..1f,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun CrossfadeSetting(settings: Settings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val seconds by settings.crossfadeSeconds.collectAsState()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingHeader(
            icon = Icons.Rounded.SwapHoriz,
            title = context.resources.getString(R.string.crossfade),
            supportingText = context.resources.getString(R.string.crossfade_explain)
        )
        SettingSlider(
            title = context.resources.getString(R.string.crossfade_length),
            value = seconds.toFloat(),
            valueToShow = if (seconds == 0) {
                context.resources.getString(R.string.crossfade_off)
            } else context.resources.getString(R.string.seconds_short, seconds),
            onValueChange = { settings.updateCrossfadeSeconds(it.roundToInt()) },
            onValueChangeFinished = {},
            steps = 11,
            valueRange = 0f..12f,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
