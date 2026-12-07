package com.xstreaming.stream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.requestFocusSafely
import com.xstreaming.core.ui.tvFocusRing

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

private val ButtonShape = RoundedCornerShape(9.dp)
private val SegmentShape = RoundedCornerShape(7.dp)
private val CloseShape = RoundedCornerShape(8.dp)

/**
 * Port of StreamControlRail: a 200dp panel on the right over a dimmed
 * stream, every action carrying its icon like the RN rail (icon segments for
 * input mode and screen position, icon + label buttons for the rest).
 * Tapping outside closes it. Before the stream is live it only offers
 * Disconnect.
 */
@Composable
internal fun StreamControlRail(state: RailState, actions: RailActions, autoFocus: Boolean) {
    val accent = if (state.isGfn) Palette.Provider.gfn else Palette.Provider.xbox
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .background(Palette.scrim.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.close() },
        )
        val firstFocus = remember { FocusRequester() }
        Row(
            Modifier.align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(RAIL_WIDTH_DP.dp)
                .background(Palette.scrim.copy(alpha = 0.92f)),
        ) {
            Box(Modifier.fillMaxHeight().width(1.dp).background(Palette.text.copy(alpha = 0.14f)))
            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 14.dp)) {
                CloseButton(actions::close)
                // The contents scroll: on a short screen (a TV) the groups no longer fit.
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (state.connected) {
                        ConnectedGroups(state, actions, accent, firstFocus)
                    } else {
                        RailGroup(null) {
                            RailButton(
                                RailIcons.Power,
                                stringResource(R.string.stream_disconnect),
                                accent = accent,
                                danger = true,
                                modifier = Modifier.focusRequester(firstFocus),
                            ) { actions.disconnect() }
                        }
                    }
                }
            }
        }
        LaunchedEffect(state.connected, autoFocus) {
            // D-pad / pad users (TV, or the rail opened from a controller) start on the first row.
            if (autoFocus) firstFocus.requestFocusSafely("rail-first")
        }
    }
}

@Composable
private fun ColumnScope.ConnectedGroups(state: RailState, actions: RailActions, accent: Color, firstFocus: FocusRequester) {
    RailGroup(stringResource(R.string.stream_group_input)) {
        val modes = buildList {
            add(Segment(RailIcons.InputOff, stringResource(R.string.stream_input_off), state.inputMode == StreamInputMode.OFF) {
                actions.setInputMode(StreamInputMode.OFF)
            })
            add(Segment(RailIcons.Gamepad, stringResource(R.string.stream_input_gamepad), state.inputMode == StreamInputMode.GAMEPAD) {
                actions.setInputMode(StreamInputMode.GAMEPAD)
            })
            if (state.isGfn) {
                add(Segment(RailIcons.Mouse, stringResource(R.string.stream_input_mouse), state.inputMode == StreamInputMode.MOUSE) {
                    actions.setInputMode(StreamInputMode.MOUSE)
                })
            }
            // Native touch: GFN and xCloud alike, as in the RN rail.
            add(Segment(RailIcons.Touch, stringResource(R.string.stream_input_touch), state.inputMode == StreamInputMode.TOUCH) {
                actions.setInputMode(StreamInputMode.TOUCH)
            })
        }
        SegmentRow(modes, accent, firstFocus)
        if (state.inputMode == StreamInputMode.GAMEPAD) {
            RailButton(RailIcons.Edit, stringResource(R.string.stream_edit_gamepad), accent = accent) { actions.editVirtualGamepad() }
        }
        if (state.isGfn && state.inputMode == StreamInputMode.MOUSE) {
            RailSlider(
                label = stringResource(R.string.stream_mouse_sensitivity),
                value = state.mouseSensitivity,
                range = 0.5f..3f,
                steps = 24,
                display = String.format(java.util.Locale.ROOT, "%.1fx", state.mouseSensitivity),
                accent = accent,
                onChange = actions::setMouseSensitivity,
            )
        }
        RailButton(
            if (state.vibration) RailIcons.Vibration else RailIcons.VibrationOff,
            stringResource(R.string.stream_vibration),
            active = state.vibration,
            toggle = true,
            accent = accent,
        ) { actions.setVibration(!state.vibration) }
        if (state.isGfn && state.inputMode == StreamInputMode.TOUCH) {
            RailButton(
                RailIcons.Keyboard,
                stringResource(R.string.stream_keyboard),
                active = state.keyboardOpen,
                toggle = true,
                accent = accent,
            ) { actions.setKeyboard(!state.keyboardOpen) }
        }
    }

    RailGroup(stringResource(R.string.stream_group_audio)) {
        if (state.showMic) {
            RailButton(
                if (state.micOn) RailIcons.Mic else RailIcons.MicOff,
                stringResource(R.string.stream_microphone),
                active = state.micOn,
                toggle = true,
                accent = accent,
            ) { actions.setMic(!state.micOn) }
        }
        RailSlider(
            label = stringResource(R.string.stream_volume),
            value = state.volume,
            range = 0f..1f,
            steps = 9,
            display = "${(state.volume * 100).toInt()}%",
            accent = accent,
            icon = RailIcons.Volume,
            onChange = actions::setVolume,
        )
    }

    RailGroup(stringResource(R.string.stream_group_display)) {
        RailButton(
            RailIcons.Chart,
            stringResource(R.string.stream_perf_stats),
            active = state.showPerf,
            toggle = true,
            accent = accent,
        ) { actions.setShowPerf(!state.showPerf) }
        if (state.coverAvailable) {
            RailButton(
                RailIcons.Image,
                stringResource(R.string.stream_cover_controls),
                active = state.coverOn,
                toggle = true,
                accent = accent,
            ) { actions.setCoverControls(!state.coverOn) }
        }
    }

    RailGroup(stringResource(R.string.stream_screen_position)) {
        val positions = ScreenPosition.values().map { position ->
            Segment(
                railPositionIcon(position),
                stringResource(
                    when (position) {
                        ScreenPosition.TOP -> R.string.stream_position_top
                        ScreenPosition.CENTER -> R.string.stream_position_center
                        ScreenPosition.BOTTOM -> R.string.stream_position_bottom
                    },
                ),
                state.screenPosition == position,
            ) { actions.setScreenPosition(position) }
        }
        SegmentRow(positions, accent, null)
        RailButton(RailIcons.AspectRatio, videoFormatLabel(state.videoFormat), accent = accent) { actions.cycleVideoFormat() }
        RailButton(RailIcons.AutoFix, stringResource(R.string.stream_fsr), active = state.fsr, toggle = true, accent = accent) {
            actions.setFsr(!state.fsr)
        }
    }

    RailGroup(stringResource(R.string.stream_group_session)) {
        RailButton(RailIcons.Nexus, stringResource(R.string.stream_press_nexus), accent = accent) { actions.pressNexus() }
        RailButton(RailIcons.Power, stringResource(R.string.stream_disconnect), accent = accent, danger = true) {
            actions.disconnect()
        }
    }
}

/** Which glyph stands for each game-screen position. */
internal fun railPositionIcon(position: ScreenPosition): ImageVector = when (position) {
    ScreenPosition.TOP -> RailIcons.AlignTop
    ScreenPosition.CENTER -> RailIcons.AlignCenter
    ScreenPosition.BOTTOM -> RailIcons.AlignBottom
}

@Composable
private fun videoFormatLabel(format: String): String = when (format.trim()) {
    VideoFormat.AUTO -> stringResource(R.string.stream_aspect_ratio)
    VideoFormat.STRETCH -> stringResource(R.string.stream_stretch)
    VideoFormat.ZOOM -> stringResource(R.string.stream_zoom)
    else -> format.trim()
}

private class Segment(val icon: ImageVector, val label: String, val active: Boolean, val onClick: () -> Unit)

@Composable
private fun RailGroup(title: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                title.uppercase(),
                color = Palette.textDim,
                fontSize = 9.sp,
                letterSpacing = 0.6.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        content()
    }
}

@Composable
private fun ColumnScope.CloseButton(onClose: () -> Unit) {
    Box(
        Modifier.align(Alignment.End)
            .size(26.dp)
            .tvFocusRing(CloseShape)
            .background(Palette.white.copy(alpha = 0.06f), CloseShape)
            .clickable(role = Role.Button, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Icon(RailIcons.Close, stringResource(R.string.library_close), tint = Palette.textSoft, modifier = Modifier.size(16.dp))
    }
}

/** A pill of icon-only options (input mode, screen position); the active one is filled with the accent. */
@Composable
private fun SegmentRow(options: List<Segment>, accent: Color, firstFocus: FocusRequester?) {
    Row(
        Modifier.fillMaxWidth()
            .background(Palette.black.copy(alpha = 0.3f), RoundedCornerShape(9.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, option ->
            val focusModifier = if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier
            Box(
                Modifier.weight(1f)
                    .height(34.dp)
                    .then(focusModifier)
                    .tvFocusRing(SegmentShape)
                    .background(if (option.active) accent else Color.Transparent, SegmentShape)
                    .semantics { selected = option.active }
                    .clickable(role = Role.RadioButton, onClick = option.onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    option.icon,
                    option.label,
                    tint = if (option.active) Palette.onAccent else Palette.textSoft,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** Icon + label button; [active] tints the icon with the accent and lifts the fill (RN AppButton). */
@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    danger: Boolean = false,
    toggle: Boolean = false,
    onClick: () -> Unit,
) {
    val iconColor = when {
        danger -> Palette.danger
        active -> accent
        else -> Palette.textSoft
    }
    Row(
        modifier.fillMaxWidth()
            .tvFocusRing(ButtonShape)
            .background(Palette.white.copy(alpha = if (active && !danger) 0.07f else 0.03f), ButtonShape)
            .then(
                if (toggle) {
                    Modifier.toggleable(value = active, role = Role.Switch, onValueChange = { onClick() })
                } else {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                },
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = iconColor, modifier = Modifier.size(18.dp))
        Text(
            label,
            color = if (danger) Palette.danger else Palette.text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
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
    accent: Color,
    onChange: (Float) -> Unit,
    icon: ImageVector? = null,
) {
    // Follow the finger locally; store (and send) when it lets go, like the RN slider.
    var local by remember { mutableStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) local = value }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) Icon(icon, null, tint = Palette.textSoft, modifier = Modifier.size(14.dp))
            Text(label, color = Palette.textSoft, fontSize = 9.5.sp, modifier = Modifier.weight(1f))
            Text(display, color = Palette.textSoft, fontSize = 9.5.sp)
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
            modifier = Modifier.height(28.dp).fillMaxWidth().tvFocusRing(SegmentShape),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Palette.white.copy(alpha = 0.14f),
            ),
        )
    }
}

private const val RAIL_WIDTH_DP = 200
