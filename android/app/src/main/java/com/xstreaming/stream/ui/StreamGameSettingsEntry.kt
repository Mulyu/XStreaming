package com.xstreaming.stream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xstreaming.R
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.settings.GFN_RESOLUTIONS
import com.xstreaming.settings.Settings
import com.xstreaming.settings.parseGfnResolution
import com.xstreaming.stream.GameSettingsEditor
import com.xstreaming.stream.GameSettingsTarget
import com.xstreaming.stream.StreamGameSettings
import com.xstreaming.stream.StreamGameSettingsStore
import com.xstreaming.stream.StreamSettingRows
import com.xstreaming.stream.gfn.GfnCodecSupport

/** One option of a dialog row: its stored value and label. */
private data class Opt<T>(val value: T, val label: String)

/** How many per-game stream settings [target] overrides: the badge on the detail screen's provider row. */
fun streamGameSettingsOverrideCount(container: AppContainer, target: GameSettingsTarget): Int =
    GameSettingsEditor.overrideCount(GameSettingsEditor.load(StreamGameSettingsStore(container.keyValueStore), target))

/**
 * The detail screen's per-game stream settings dialog (resolution, frame rate, bitrate, codec for
 * GeForce NOW; resolution, codec for xCloud). Every row can follow the app-wide setting; only what
 * the player picks is stored, in the same per-game store the stream's side panel writes. [onSaved]
 * runs after a save so the caller can refresh what it shows.
 */
@Composable
fun StreamGameSettingsEntry(
    container: AppContainer,
    target: GameSettingsTarget,
    gameTitle: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val store = remember { StreamGameSettingsStore(container.keyValueStore) }
    val app = remember { container.settings.settings.value }
    var draft by remember { mutableStateOf(GameSettingsEditor.load(store, target)) }
    val isGfn = target is GameSettingsTarget.Gfn
    val autoLabel = stringResource(R.string.game_settings_auto)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.surface)
                .padding(18.dp),
        ) {
            Text(
                stringResource(R.string.game_settings_title, gameTitle),
                color = Palette.text,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(if (isGfn) R.string.game_settings_subtitle_gfn else R.string.game_settings_subtitle),
                color = Palette.textSoft,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
            )
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (isGfn) GfnRows(app, draft, autoLabel) { draft = it } else XcloudRows(app, draft, autoLabel) { draft = it }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogButton(stringResource(R.string.stream_settings_reset), Modifier.weight(1f), Palette.warning, onClick = { draft = StreamGameSettings() })
                DialogButton(stringResource(R.string.game_settings_cancel), Modifier.weight(1f), Palette.text, onClick = onDismiss)
                DialogButton(stringResource(R.string.game_settings_save), Modifier.weight(1f), Palette.onAccent, filled = true, onClick = {
                    GameSettingsEditor.save(store, target, draft)
                    onSaved()
                    onDismiss()
                })
            }
        }
    }
}

@Composable
private fun GfnRows(app: Settings, draft: StreamGameSettings, autoLabel: String, onChange: (StreamGameSettings) -> Unit) {
    val resolutions = GFN_RESOLUTIONS.map { Opt(it.value, it.label) }
    ChoiceRow(
        stringResource(R.string.stream_setting_resolution),
        appLabel = parseGfnResolution(app.gfnResolution)?.label ?: app.gfnResolution,
        options = resolutions,
        selected = draft.gfnResolution,
        onPick = { onChange(draft.copy(gfnResolution = it)) },
    )
    ChoiceRow(
        stringResource(R.string.stream_setting_fps),
        appLabel = "${app.gfnFps.toInt()} FPS",
        options = StreamSettingRows.GFN_FPS_CHOICES.map { Opt(it, "${it.toInt()} FPS") },
        selected = draft.gfnFps,
        onPick = { onChange(draft.copy(gfnFps = it)) },
    )
    BitrateRow(app, draft, autoLabel, onChange)
    val codecs = remember(app.gfnCodec) { GfnCodecSupport.offeredHere(app.gfnCodec) }
    if (codecs.size > 1) {
        ChoiceRow(
            stringResource(R.string.stream_setting_codec),
            appLabel = codecLabel(app.gfnCodec),
            options = codecs.map { Opt(it, codecLabel(it)) },
            selected = draft.gfnCodec,
            onPick = { onChange(draft.copy(gfnCodec = it)) },
        )
    }
}

@Composable
private fun XcloudRows(app: Settings, draft: StreamGameSettings, autoLabel: String, onChange: (StreamGameSettings) -> Unit) {
    val resolutions = StreamSettingRows.XCLOUD_RESOLUTIONS.map { Opt(it.first, it.second) }
    ChoiceRow(
        stringResource(R.string.stream_setting_resolution),
        appLabel = resolutions.firstOrNull { it.value == app.resolution }?.label ?: "${app.resolution.toInt()}p",
        options = resolutions,
        selected = draft.resolution,
        onPick = { onChange(draft.copy(resolution = it)) },
    )
    val codecs = StreamSettingRows.XCLOUD_CODECS.map { Opt(it.first, if (it.first.isEmpty()) autoLabel else it.second) }
    ChoiceRow(
        stringResource(R.string.stream_setting_codec),
        appLabel = codecs.firstOrNull { it.value == app.codec }?.label ?: autoLabel,
        options = codecs,
        selected = draft.codec,
        onPick = { onChange(draft.copy(codec = it)) },
    )
}

@Composable
private fun BitrateRow(app: Settings, draft: StreamGameSettings, autoLabel: String, onChange: (StreamGameSettings) -> Unit) {
    val steps = GameSettingsEditor.bitrateSteps
    val appLabel = if (app.gfnBitrateMode == "custom") "${app.gfnBitrate.toInt()} Mbps" else autoLabel
    val mode = draft.gfnBitrateMode
    ChoiceRow(
        stringResource(R.string.stream_setting_bitrate),
        appLabel = appLabel,
        options = listOf(Opt("auto", autoLabel), Opt("custom", stringResource(R.string.game_settings_custom))),
        selected = mode,
        onPick = { picked -> onChange(GameSettingsEditor.withBitrate(draft, picked, draft.gfnBitrate ?: app.gfnBitrate.takeIf { app.gfnBitrateMode == "custom" })) },
    ) {
        if (mode == "custom") {
            val current = draft.gfnBitrate ?: 50.0
            val index = steps.indexOfFirst { it >= current }.let { if (it < 0) steps.lastIndex else it }
            Slider(
                value = index.toFloat(),
                onValueChange = { onChange(draft.copy(gfnBitrate = steps[it.toInt().coerceIn(0, steps.lastIndex)])) },
                valueRange = 0f..steps.lastIndex.toFloat(),
                steps = steps.size - 2,
                colors = SliderDefaults.colors(thumbColor = Palette.accent, activeTrackColor = Palette.accent),
            )
            Text("${steps[index].toInt()} Mbps", color = Palette.textSoft, fontSize = 12.sp)
        }
    }
}

/** One setting: a "follow app settings" chip plus one chip per option; [extra] sits under the chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(
    label: String,
    appLabel: String,
    options: List<Opt<T>>,
    selected: T?,
    onPick: (T?) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (selected == null) stringResource(R.string.game_settings_app_value, appLabel) else stringResource(R.string.game_settings_this_game),
                color = Palette.textSoft,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(R.string.game_settings_follow_app), selected == null) { onPick(null) }
            options.forEach { Chip(it.label, selected == it.value) { onPick(it.value) } }
        }
        extra()
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Text(
        label,
        color = if (selected) Palette.onAccent else Palette.text,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .tvFocusBold(shape)
            .clip(shape)
            .background(if (selected) Palette.accent else Palette.surfaceHigh)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@Composable
private fun DialogButton(
    label: String,
    modifier: Modifier,
    color: androidx.compose.ui.graphics.Color,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    Text(
        label,
        color = color,
        fontSize = 13.sp,
        fontWeight = if (filled) FontWeight.Bold else FontWeight.Normal,
        maxLines = 2,
        modifier = modifier
            .tvFocusBold(shape)
            .clip(shape)
            .background(if (filled) Palette.accent else Palette.surfaceHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 11.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

private fun codecLabel(raw: String): String = when (raw.uppercase()) {
    "H265" -> "H.265"
    "AV1" -> "AV1"
    else -> "H.264"
}
