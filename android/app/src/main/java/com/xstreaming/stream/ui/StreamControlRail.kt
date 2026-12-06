package com.xstreaming.stream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusRow

/** What the rail shows; plain values so the rail stays a dumb view. */
internal data class RailState(
    val connected: Boolean,
    val isGfn: Boolean,
    val inputMode: StreamInputMode,
    val keyboardOpen: Boolean = false,
    val mouseSensitivity: Float,
    val vibration: Boolean,
    val showMic: Boolean,
    val micOn: Boolean,
    val volume: Float,
    val showPerf: Boolean,
    /** The foldable's cover display can show the cover buttons now. */
    val coverAvailable: Boolean = false,
    val coverOn: Boolean = false,
    val screenPosition: ScreenPosition,
    val videoFormat: String,
    val fsr: Boolean,
)

internal interface RailActions {
    fun close()
    fun setInputMode(mode: StreamInputMode)
    fun editVirtualGamepad()
    fun setMouseSensitivity(value: Float)
    fun setKeyboard(open: Boolean) = Unit
    fun setVibration(enabled: Boolean)
    fun setMic(enabled: Boolean)
    fun setVolume(value: Float)
    fun setShowPerf(enabled: Boolean)
    fun setCoverControls(enabled: Boolean)
    fun setScreenPosition(position: ScreenPosition)
    fun cycleVideoFormat()
    fun setFsr(enabled: Boolean)
    fun pressNexus()
    fun disconnect()
}

private val RailShape = RoundedCornerShape(8.dp)

/**
 * Port of StreamControlRail: a 200dp panel on the right over a dimmed
 * stream. Tapping outside closes it. Before the stream is live it only
 * offers Disconnect.
 */
@Composable
internal fun StreamControlRail(state: RailState, actions: RailActions, autoFocus: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .background(Palette.scrim.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.close() },
        )
        val firstFocus = remember { FocusRequester() }
        Column(
            Modifier.align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(RAIL_WIDTH_DP.dp)
                .background(Palette.bg.copy(alpha = 0.92f))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            if (state.connected) {
                Group(stringResource(R.string.stream_group_input))
                RailRow(
                    stringResource(R.string.stream_input_off),
                    selected = state.inputMode == StreamInputMode.OFF,
                    modifier = Modifier.focusRequester(firstFocus),
                ) { actions.setInputMode(StreamInputMode.OFF) }
                RailRow(stringResource(R.string.stream_input_gamepad), selected = state.inputMode == StreamInputMode.GAMEPAD) {
                    actions.setInputMode(StreamInputMode.GAMEPAD)
                }
                if (state.isGfn) {
                    RailRow(stringResource(R.string.stream_input_mouse), selected = state.inputMode == StreamInputMode.MOUSE) {
                        actions.setInputMode(StreamInputMode.MOUSE)
                    }
                }
                // Native touch: GFN and xCloud alike, as in the RN rail.
                RailRow(stringResource(R.string.stream_input_touch), selected = state.inputMode == StreamInputMode.TOUCH) {
                    actions.setInputMode(StreamInputMode.TOUCH)
                }
                if (state.isGfn) {
                    if (state.inputMode == StreamInputMode.MOUSE) {
                        RailSlider(
                            label = stringResource(R.string.stream_mouse_sensitivity),
                            value = state.mouseSensitivity,
                            range = 0.5f..3f,
                            steps = 24,
                            display = String.format(java.util.Locale.ROOT, "%.1fx", state.mouseSensitivity),
                            onChange = actions::setMouseSensitivity,
                        )
                    }
                }
                if (state.inputMode == StreamInputMode.GAMEPAD) {
                    RailRow(stringResource(R.string.stream_edit_gamepad), selected = false) { actions.editVirtualGamepad() }
                }
                RailToggle(stringResource(R.string.stream_vibration), state.vibration, actions::setVibration)
                if (state.isGfn && state.inputMode == StreamInputMode.TOUCH) {
                    RailToggle(stringResource(R.string.stream_keyboard), state.keyboardOpen, actions::setKeyboard)
                }

                Group(stringResource(R.string.stream_group_audio))
                if (state.showMic) {
                    RailToggle(stringResource(R.string.stream_microphone), state.micOn, actions::setMic)
                }
                RailSlider(
                    label = stringResource(R.string.stream_volume),
                    value = state.volume,
                    range = 0f..1f,
                    steps = 9,
                    display = "${(state.volume * 100).toInt()}%",
                    onChange = actions::setVolume,
                )

                Group(stringResource(R.string.stream_group_display))
                RailToggle(stringResource(R.string.stream_perf_stats), state.showPerf, actions::setShowPerf)
                if (state.coverAvailable) {
                    RailToggle(stringResource(R.string.stream_cover_controls), state.coverOn, actions::setCoverControls)
                }
                Text(
                    stringResource(R.string.stream_screen_position),
                    color = Palette.textSoft,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
                )
                Row(Modifier.fillMaxWidth()) {
                    ScreenPosition.values().forEach { position ->
                        val label = stringResource(
                            when (position) {
                                ScreenPosition.TOP -> R.string.stream_position_top
                                ScreenPosition.CENTER -> R.string.stream_position_center
                                ScreenPosition.BOTTOM -> R.string.stream_position_bottom
                            },
                        )
                        Chip(label, state.screenPosition == position, Modifier.weight(1f)) {
                            actions.setScreenPosition(position)
                        }
                    }
                }
                RailRow(videoFormatLabel(state.videoFormat), selected = false) { actions.cycleVideoFormat() }
                RailToggle(stringResource(R.string.stream_fsr), state.fsr, actions::setFsr)

                Group(stringResource(R.string.stream_group_session))
                RailRow(stringResource(R.string.stream_press_nexus), selected = false) { actions.pressNexus() }
                RailRow(stringResource(R.string.stream_disconnect), selected = false, color = Palette.danger) { actions.disconnect() }
            } else {
                Group(stringResource(R.string.stream_group_session))
                RailRow(
                    stringResource(R.string.stream_disconnect),
                    selected = false,
                    color = Palette.danger,
                    modifier = Modifier.focusRequester(firstFocus),
                ) { actions.disconnect() }
            }
        }
        LaunchedEffect(state.connected, autoFocus) {
            // D-pad / pad users (TV, or the rail opened from a controller) start on the first row.
            if (autoFocus) runCatching { firstFocus.requestFocus() }
        }
    }
}

@Composable
private fun videoFormatLabel(format: String): String = when (format.trim()) {
    VideoFormat.AUTO -> stringResource(R.string.stream_aspect_ratio)
    VideoFormat.STRETCH -> stringResource(R.string.stream_stretch)
    VideoFormat.ZOOM -> stringResource(R.string.stream_zoom)
    else -> format.trim()
}

@Composable
private fun Group(title: String) {
    Text(
        title,
        color = Palette.textDim,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun RailRow(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Palette.text,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth()
            .tvFocusRow(RailShape)
            .background(if (selected) Palette.accentContainer else Color.Transparent, RailShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).background(Palette.accent, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = if (selected) Palette.onAccentContainer else color, fontSize = 14.sp)
    }
}

@Composable
private fun RailToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .tvFocusRow(RailShape)
            .clickable { onChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Palette.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.accent, checkedThumbColor = Palette.onAccent),
        )
    }
}

@Composable
private fun RailSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: String,
    onChange: (Float) -> Unit,
) {
    // Follow the finger locally; store (and send) when it lets go, like the RN slider.
    var local by remember { mutableStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) local = value }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Palette.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(display, color = Palette.textSoft, fontSize = 12.sp)
        }
        Slider(
            value = local,
            onValueChange = {
                dragging = true
                local = it
            },
            onValueChangeFinished = {
                dragging = false
                onChange(local)
            },
            valueRange = range,
            steps = steps,
            modifier = Modifier.height(32.dp).tvFocusRow(RailShape),
            colors = SliderDefaults.colors(thumbColor = Palette.accent, activeTrackColor = Palette.accent),
        )
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(2.dp)
            .tvFocusRow(RailShape)
            .background(if (selected) Palette.accentContainer else Palette.surfaceHigh, RailShape)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Palette.onAccentContainer else Palette.textSoft, fontSize = 12.sp)
    }
}

private const val RAIL_WIDTH_DP = 200
