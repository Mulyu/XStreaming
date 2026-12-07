package com.xstreaming.gamepad.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.requestFocusSafely
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.input.AndroidGamepadReader
import com.xstreaming.input.GamepadMapping
import com.xstreaming.input.JoyConRemap

/**
 * Port of pages/native-game-map: which Android key code each gamepad button
 * of a connected controller sends. [map] is the unsaved draft (button name ->
 * key code); tapping a row opens the detail screen that waits for a press.
 */
@Composable
fun GameMapScreen(
    map: Map<String, Int>,
    onOpenButton: (String) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val names = remember { GamepadMapping.GAME_MAP_ORDER.map { GamepadMapping.nameOf(it) } }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.bg),
    ) {
        GamepadHeader(stringResource(R.string.gamepad_title_game_map), onBack)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            items(names, key = { it }) { name ->
                MapItem(name = name, value = map[name], onClick = { onOpenButton(name) })
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 20.dp, top = 10.dp),
        ) {
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth().tvFocusBold()) {
                Text(stringResource(R.string.gamepad_save_mapping))
            }
            OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth().tvFocusBold()) {
                Text(stringResource(R.string.gamepad_reset))
            }
        }
    }
}

/** RN entities/gamepad MapItem: button icon -> key code, on a white card. */
@Composable
private fun MapItem(name: String, value: Int?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(10.dp)
            .fillMaxWidth()
            .tvFocusBold(shape)
            .background(Palette.Pad.paper, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .height(66.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f)) {
            ButtonIcon(name, 30.0)
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.Pad.ink)
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f)) {
            Text(value?.toString() ?: "", color = Palette.Pad.steel)
        }
    }
}

/** A button's own artwork at a fixed size (RN's SvgXml of the pad icon). */
@Composable
private fun ButtonIcon(name: String, sizeDp: Double) {
    val (w, h) = com.xstreaming.gamepad.model.GamepadLayout.baseSize(name)
    PadButtonFace(name = name, scale = sizeDp / maxOf(w, h))
}

/**
 * Port of pages/game-map-detail: waits for the next button press of a
 * controller and reports its key code. A d-pad that arrives as a hat axis
 * (most Bluetooth pads) is reported as the matching DPAD key code, the same
 * codes AndroidGamepadReader (S8) uses.
 */
@Composable
fun GameMapDetailScreen(button: String, onMapped: (button: String, keyCode: Int) -> Unit, onBack: () -> Unit) {
    val mapped by rememberUpdatedState { code: Int -> onMapped(button, code) }
    val focus = remember { FocusRequester() }
    val view = LocalView.current
    DisposableEffect(view) {
        var done = false
        val listener = View.OnGenericMotionListener { _, event ->
            if (done || !isFromController(event)) return@OnGenericMotionListener false
            val codes = AndroidGamepadReader.hatKeyCodes(event)
            if (codes.isEmpty()) return@OnGenericMotionListener false
            done = true
            mapped.invoke(codes.first())
            true
        }
        view.setOnGenericMotionListener(listener)
        onDispose { view.setOnGenericMotionListener(null) }
    }
    LaunchedEffect(Unit) { focus.requestFocusSafely("gamemap") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Pad.paper)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                val native = e.nativeKeyEvent
                // Joy-Con report some buttons by scan code only. The stream remaps
                // them (JoyConRemap), so store the remapped code, as RN did by
                // running handleRemapping() before it reported the key.
                val joyCon = JoyConRemap.remap(native.device, native.scanCode)
                if (joyCon == null && !isControllerKey(native)) return@onPreviewKeyEvent false
                if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                    mapped.invoke(joyCon?.keyCode ?: native.keyCode)
                }
                true
            }
            .focusable(),
    ) {
        GamepadHeader(stringResource(R.string.gamepad_title_game_map), onBack)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(10.dp)
                .fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.gamepad_map_detail_press),
                color = Palette.Pad.ink,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            ButtonIcon(button, 50.0)
            Text(
                stringResource(R.string.gamepad_map_detail_after),
                color = Palette.Pad.ink,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
    }
}

private fun isControllerKey(event: KeyEvent): Boolean {
    val code = event.keyCode
    if (KeyEvent.isGamepadButton(code)) return true
    val isDpad = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
        code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
    if (!isDpad) return false
    // A TV remote's arrows are SOURCE_DPAD only; a controller's d-pad also reports gamepad/joystick.
    val sources = event.device?.sources ?: event.source
    return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
        (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
}

private fun isFromController(event: MotionEvent): Boolean =
    event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.isFromSource(InputDevice.SOURCE_GAMEPAD)
