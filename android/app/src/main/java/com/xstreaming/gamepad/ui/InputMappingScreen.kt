package com.xstreaming.gamepad.ui

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.requestFocusSafely
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.core.ui.tvFocusRow
import com.xstreaming.input.KeyBindingTarget
import com.xstreaming.input.KeyLabels
import com.xstreaming.input.KeyMouseBindingDefaults
import com.xstreaming.input.KeyMouseBindingsRepository

/** The three tabs of the input-mapping screen (RN MappingTab). */
enum class MappingTab { GAMEPAD, KBM, VIRTUAL }

/** A plain header row: back arrow and title (RN's stack header). */
@Composable
internal fun GamepadHeader(title: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.tvFocusRing()) {
            Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.gamepad_back), tint = Palette.text)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.text)
    }
}

/**
 * Port of pages/input-mapping: the gamepad / keyboard-and-mouse / virtual
 * controller tabs. The keyboard-and-mouse tab edits [keyMouse] directly; the
 * other two open their own screens through [onOpenGamepadMap] and
 * [onOpenVirtualGamepad].
 */
@Composable
fun InputMappingScreen(
    keyMouse: KeyMouseBindingsRepository,
    /** Pushing the mouse up looks up on Xbox ("user.mouseLookReverseY.xbox"). */
    mouseLookUp: Boolean,
    onToggleMouseLook: () -> Unit,
    onResetMouseLook: () -> Unit,
    onOpenGamepadMap: () -> Unit,
    onOpenVirtualGamepad: () -> Unit,
    onBack: () -> Unit,
    initialTab: MappingTab = MappingTab.KBM,
) {
    var tab by remember { mutableStateOf(initialTab) }
    var editing by remember { mutableStateOf<KeyBindingTarget?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val bindings by keyMouse.bindings.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.bg),
    ) {
        GamepadHeader(stringResource(R.string.gamepad_title_input_mapping), onBack)
        TabRow(tab) { tab = it }
        when (tab) {
            MappingTab.GAMEPAD -> NoteAndAction(
                note = stringResource(R.string.gamepad_im_gamepad_note),
                action = stringResource(R.string.gamepad_im_open_gamepad),
                onAction = onOpenGamepadMap,
            )
            MappingTab.VIRTUAL -> NoteAndAction(
                note = stringResource(R.string.gamepad_im_virtual_note),
                action = stringResource(R.string.gamepad_im_open_virtual),
                onAction = onOpenVirtualGamepad,
            )
            MappingTab.KBM -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    item {
                        Text(
                            stringResource(R.string.gamepad_im_kbm_note),
                            color = Palette.textSoft,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(KeyMouseBindingDefaults.TARGET_ORDER, key = { KeyMouseBindingDefaults.targetName(it) }) { target ->
                        val (keys, mouse) = KeyMouseBindingDefaults.inputsFor(bindings, target)
                        val chips = keys.map { KeyLabels.label(it) } + mouse.map { mouseLabel(it) }
                        TargetRow(targetLabel(target), chips) { editing = target }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    // RN InputMappingView footer: the mouse-look switch, then reset.
                    Text(
                        stringResource(R.string.gamepad_im_mouse_look),
                        color = Palette.textSoft,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    OutlinedButton(onClick = onToggleMouseLook, modifier = Modifier.tvFocusBold()) {
                        Text(
                            stringResource(
                                if (mouseLookUp) R.string.gamepad_im_mouse_look_up else R.string.gamepad_im_mouse_look_down,
                            ),
                        )
                    }
                    OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.tvFocusBold()) {
                        Text(stringResource(R.string.gamepad_im_reset))
                    }
                }
            }
        }
    }

    editing?.let { target ->
        TargetEditDialog(
            target = target,
            keyMouse = keyMouse,
            onClose = { editing = null },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.gamepad_warning)) },
            text = { Text(stringResource(R.string.gamepad_im_reset_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        keyMouse.resetToDefaults()
                        onResetMouseLook()
                    },
                    modifier = Modifier.tvFocusRing(),
                ) { Text(stringResource(R.string.gamepad_confirm), color = Palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }, modifier = Modifier.tvFocusRing()) {
                    Text(stringResource(R.string.gamepad_cancel))
                }
            },
            containerColor = Palette.surface,
        )
    }
}

@Composable
private fun TabRow(selected: MappingTab, onSelect: (MappingTab) -> Unit) {
    val tabs = listOf(
        MappingTab.GAMEPAD to stringResource(R.string.gamepad_im_tab_gamepad),
        MappingTab.KBM to stringResource(R.string.gamepad_im_tab_kbm),
        MappingTab.VIRTUAL to stringResource(R.string.gamepad_im_tab_virtual),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .background(Palette.text.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(3.dp),
    ) {
        tabs.forEach { (value, label) ->
            val active = value == selected
            val shape = RoundedCornerShape(11.dp)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .tvFocusRing(shape)
                    .background(if (active) Palette.accent else Palette.white.copy(alpha = 0f), shape)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 6.dp),
            ) {
                Text(
                    label,
                    color = if (active) Palette.onAccent else Palette.text,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 13.sp,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun NoteAndAction(note: String, action: String, onAction: () -> Unit) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(note, color = Palette.textSoft, fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp))
        Button(onClick = onAction, modifier = Modifier.tvFocusBold()) {
            Text(action)
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun TargetRow(label: String, chips: List<String>, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .tvFocusRow()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        Text(label, color = Palette.text, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chips.isEmpty()) {
                Text(stringResource(R.string.gamepad_im_unbound), color = Palette.textDim, fontSize = 13.sp)
            } else {
                chips.forEach { Chip(it) }
            }
        }
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textSoft)
    }
}

@Composable
private fun Chip(label: String, selected: Boolean = false) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = label,
        color = if (selected) Palette.onAccent else Palette.text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(if (selected) Palette.accent else Palette.white.copy(alpha = 0.08f), shape)
            .border(1.dp, if (selected) Palette.accent else Palette.outline, shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun targetLabel(target: KeyBindingTarget): String =
    stringResource(targetLabelRes(KeyMouseBindingDefaults.targetName(target)))

private fun targetLabelRes(name: String): Int = when (name) {
    "StickUp" -> R.string.gamepad_target_StickUp
    "StickLeft" -> R.string.gamepad_target_StickLeft
    "StickDown" -> R.string.gamepad_target_StickDown
    "StickRight" -> R.string.gamepad_target_StickRight
    "A" -> R.string.gamepad_target_A
    "B" -> R.string.gamepad_target_B
    "X" -> R.string.gamepad_target_X
    "Y" -> R.string.gamepad_target_Y
    "LeftShoulder" -> R.string.gamepad_target_LeftShoulder
    "RightShoulder" -> R.string.gamepad_target_RightShoulder
    "LeftTrigger" -> R.string.gamepad_target_LeftTrigger
    "RightTrigger" -> R.string.gamepad_target_RightTrigger
    "LeftThumb" -> R.string.gamepad_target_LeftThumb
    "RightThumb" -> R.string.gamepad_target_RightThumb
    "View" -> R.string.gamepad_target_View
    "Menu" -> R.string.gamepad_target_Menu
    "Nexus" -> R.string.gamepad_target_Nexus
    "DPadUp" -> R.string.gamepad_target_DPadUp
    "DPadDown" -> R.string.gamepad_target_DPadDown
    "DPadLeft" -> R.string.gamepad_target_DPadLeft
    else -> R.string.gamepad_target_DPadRight
}

@Composable
private fun mouseLabel(button: Int): String = stringResource(
    when (button) {
        0 -> R.string.gamepad_mouse_0
        1 -> R.string.gamepad_mouse_1
        2 -> R.string.gamepad_mouse_2
        3 -> R.string.gamepad_mouse_3
        else -> R.string.gamepad_mouse_4
    },
)

/**
 * The per-target editor: the keys bound to it (tap one to remove it), "add a
 * key" which waits for the next physical keyboard key, and the mouse buttons
 * (not for a stick direction: the mouse can't move the stick).
 */
@Composable
private fun TargetEditDialog(target: KeyBindingTarget, keyMouse: KeyMouseBindingsRepository, onClose: () -> Unit) {
    val bindings by keyMouse.bindings.collectAsState()
    var capturing by remember { mutableStateOf(false) }
    val (keys, _) = KeyMouseBindingDefaults.inputsFor(bindings, target)
    val captureFocus = remember { FocusRequester() }
    EditorDialog(onDismiss = onClose, title = targetLabel(target)) {
        BoldText(stringResource(R.string.gamepad_im_keys), Modifier.padding(top = 4.dp, bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (keys.isEmpty()) {
                Text(stringResource(R.string.gamepad_im_unbound), color = Palette.textDim, fontSize = 13.sp)
            }
            keys.forEach { code ->
                val label = KeyLabels.label(code)
                val removeLabel = stringResource(R.string.gamepad_im_remove)
                val shape = RoundedCornerShape(6.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .tvFocusBold(shape)
                        .background(Palette.white.copy(alpha = 0.08f), shape)
                        .border(1.dp, Palette.outline, shape)
                        .clickable { keyMouse.unbindKey(code) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(label, color = Palette.text, fontSize = 13.sp)
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "$label $removeLabel",
                        tint = Palette.textSoft,
                        modifier = Modifier.padding(start = 4.dp).heightIn(max = 14.dp),
                    )
                }
            }
        }
        if (capturing) {
            LaunchedEffect(Unit) { captureFocus.requestFocusSafely("mapping-capture") }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .focusRequester(captureFocus)
                    .onPreviewKeyEvent { e ->
                        val native = e.nativeKeyEvent
                        if (!isPhysicalKeyboard(native) || native.isSystem) return@onPreviewKeyEvent false
                        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                            keyMouse.assignKey(native.keyCode, target)
                            capturing = false
                        }
                        true
                    }
                    .focusable(),
            ) {
                Text(stringResource(R.string.gamepad_im_press_key), color = Palette.accent, modifier = Modifier.weight(1f))
                TextButton(onClick = { capturing = false }, modifier = Modifier.tvFocusRing()) {
                    Text(stringResource(R.string.gamepad_cancel))
                }
            }
        } else {
            OutlinedButton(onClick = { capturing = true }, modifier = Modifier.padding(top = 10.dp).tvFocusBold()) {
                Text(stringResource(R.string.gamepad_im_add_key))
            }
        }
        if (target is KeyBindingTarget.Button) {
            BoldText(stringResource(R.string.gamepad_im_mouse), Modifier.padding(top = 14.dp, bottom = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KeyMouseBindingDefaults.MOUSE_BUTTON_IDS.forEach { button ->
                    val boundTo = bindings.mouse[button]
                    val bound = boundTo == target.control
                    val elsewhere = boundTo != null && !bound
                    val shape = RoundedCornerShape(6.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusRow(shape)
                            .background(if (bound) Palette.accent.copy(alpha = 0.22f) else Palette.white.copy(alpha = 0f), shape)
                            .clickable {
                                if (bound) keyMouse.unbindMouse(button) else keyMouse.assignMouse(button, target.control)
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            mouseLabel(button),
                            color = when {
                                bound -> Palette.accent
                                elsewhere -> Palette.textDim
                                else -> Palette.text
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (boundTo != null && !bound) {
                            Text(
                                stringResource(targetLabelRes(KeyMouseBindingDefaults.targetName(KeyBindingTarget.Button(boundTo)))),
                                color = Palette.textDim,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
        DialogActions {
            Button(onClick = onClose, modifier = Modifier.tvFocusBold()) { Text(stringResource(R.string.gamepad_close)) }
        }
    }
}

/** Same test as PhysicalInput.isPhysicalKeyboard: a real alphabetic keyboard, not a gamepad. */
internal fun isPhysicalKeyboard(event: KeyEvent): Boolean {
    val device = event.device ?: return false
    if (device.isVirtual) return false
    if ((event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return false
    return (device.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
        device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
}
