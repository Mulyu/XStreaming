package com.xstreaming.gamepad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.xstreaming.R
import com.xstreaming.core.ui.PadSkin
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.core.ui.tvFocusRow
import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.model.GamepadLayout
import com.xstreaming.gamepad.model.GamepadProfileStore
import com.xstreaming.gamepad.model.MacroStep
import com.xstreaming.gamepad.model.PickableKey
import com.xstreaming.gamepad.model.SwipeConfig
import java.util.Locale
import kotlin.random.Random

/** What the editor hands back on Save (RN onSave's arguments; gyro aim was removed). */
data class GamepadEditorResult(
    val buttons: List<ButtonConfig>,
    val swipe: SwipeConfig,
    /** 0 = fixed, 1 = free (RN joystickMode). */
    val joystickMode: Int,
    /** The dp size of the surface the layout was edited on (0 when unknown). */
    val surfaceW: Double = 0.0,
    val surfaceH: Double = 0.0,
)

/** Writes everything the editor produced to [profile], as the RN pages do. */
fun GamepadProfileStore.saveEditorResult(profile: String, result: GamepadEditorResult) {
    saveLayout(profile, result.buttons, result.surfaceW to result.surfaceH)
    setSwipeConfig(profile, result.swipe)
    setJoystickMode(profile, result.joystickMode)
}

/**
 * Port of widgets/virtual-gamepad-editor: the touch-controller editor shared by
 * Settings (the default profile) and the in-game customization (a game's own
 * profile, S7). Drag a control to move it (its center snaps to a 20dp grid),
 * tap it for size / show / turbo / toggle-hold / macro options (the swipe-aim
 * pad and the sticks open their own options the same way). The toolbar opens
 * the skin chooser, the cover-screen layout and the GFN key picker; the grid is
 * always on. Nothing is written until Save; the cover layout keeps RN's
 * own Save in its overlay.
 *
 * The play surface is this composable's own size, read from its constraints;
 * like RN, the layout is loaded again whenever that size changes, so a
 * default layout is never laid out from a stale (portrait) size.
 */
@Composable
fun VirtualGamepadEditor(
    store: GamepadProfileStore,
    profileName: String,
    profileLabel: String? = null,
    onSave: (GamepadEditorResult) -> Unit,
    onCancel: () -> Unit,
    onResetToDefault: (() -> Unit)? = null,
    // Over a running stream: the game stays visible behind the layout (RN
    // overlay was black at 55%).
    translucent: Boolean = false,
    // The controller skin (the pad_skin setting); the layout is shown in it.
    skin: PadSkin = PadSkin.STANDARD,
    // Picking a skin in the toolbar's skin dialog; the caller writes the setting
    // and passes the new [skin] back, so the layout redraws at once.
    onSkinChange: ((PadSkin) -> Unit)? = null,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
            .background(if (translucent) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f) else Palette.bg),
    ) {
        val surfaceW = maxWidth.value.toDouble()
        val surfaceH = maxHeight.value.toDouble()
        EditorSurface(store, profileName, profileLabel, surfaceW, surfaceH, onSave, onCancel, onResetToDefault, skin, onSkinChange)
    }
}

private class MacroStepEdit(val index: Int, val step: MacroStep)

@Composable
private fun EditorSurface(
    store: GamepadProfileStore,
    profileName: String,
    profileLabel: String?,
    surfaceW: Double,
    surfaceH: Double,
    onSave: (GamepadEditorResult) -> Unit,
    onCancel: () -> Unit,
    onResetToDefault: (() -> Unit)?,
    skin: PadSkin,
    onSkinChange: ((PadSkin) -> Unit)?,
) {
    var buttons by remember { mutableStateOf<List<ButtonConfig>>(emptyList()) }
    var swipe by remember { mutableStateOf(SwipeConfig()) }
    var stickMode by remember { mutableStateOf(1) }
    var current by remember { mutableStateOf("") }
    var showButtonModal by remember { mutableStateOf(false) }
    var showSwipeModal by remember { mutableStateOf(false) }
    var showSkinModal by remember { mutableStateOf(false) }
    var coverMode by remember { mutableStateOf(false) }
    var keyPickerTarget by remember { mutableStateOf<String?>(null) }
    var editingStep by remember { mutableStateOf<MacroStepEdit?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    LaunchedEffect(profileName, surfaceW, surfaceH) {
        val saved = store.layout(profileName)
        val ref = store.layoutSurface(profileName)
        val fitted = if (saved != null && ref != null) {
            GamepadLayout.fitToSurface(saved, ref.first, ref.second, surfaceW, surfaceH)
        } else {
            saved
        }
        buttons = GamepadLayout.resolve(fitted, surfaceW, surfaceH)
        swipe = store.swipeConfig(profileName)
        stickMode = if (store.joystickMode(profileName) == 0) 0 else 1
    }

    if (coverMode) {
        CoverLayoutEditor(store = store, profileName = profileName, onClose = { coverMode = false })
        return
    }

    fun update(name: String, transform: (ButtonConfig) -> ButtonConfig) {
        buttons = buttons.map { if (it.name == name) transform(it) else it }
    }

    fun handleDrag(name: String, left: Double, top: Double, w: Double, h: Double) {
        val (sx, sy) = GamepadLayout.snapCenterToGrid(left, top, w, h)
        update(name) { it.copy(x = sx, y = sy) }
    }

    val currentButton = buttons.firstOrNull { it.name == current }

    Box(modifier = Modifier.fillMaxSize()) {
        // The grid is always on: every control snaps to it.
        GridBackground(GamepadLayout.SNAP_GRID.toFloat())

        buttons.forEach { button ->
            val hidden = !button.isShown
            when {
                button.name == GamepadLayout.SWIPE_AIM_NAME -> {
                    val w = button.width ?: 300.0
                    val h = button.height ?: 260.0
                    DraggableItem(
                        x = button.x,
                        y = button.y,
                        width = w,
                        height = h,
                        focusShape = RoundedCornerShape(12.dp),
                        onTap = {
                            current = button.name
                            showSwipeModal = true
                        },
                        onDragEnd = { l, t -> handleDrag(button.name, l, t, w, h) },
                    ) {
                        SwipePadFace(w, h, hidden)
                    }
                    // Bottom-right resize handle.
                    DraggableItem(
                        x = button.x + w - 14,
                        y = button.y + h - 14,
                        width = 28.0,
                        height = 28.0,
                        onTap = {},
                        onDragEnd = { l, t ->
                            update(button.name) {
                                it.copy(
                                    width = maxOf(GamepadLayout.SWIPE_AIM_MIN, GamepadLayout.snapToGrid(l + 14) - it.x),
                                    height = maxOf(GamepadLayout.SWIPE_AIM_MIN, GamepadLayout.snapToGrid(t + 14) - it.y),
                                )
                            }
                        },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(Palette.accent, RoundedCornerShape(4.dp))
                                .border(2.dp, Palette.onAccent, RoundedCornerShape(4.dp)),
                        )
                    }
                }
                button.isStick -> DraggableItem(
                    x = button.x,
                    y = button.y,
                    width = STICK_SIZE,
                    height = STICK_SIZE,
                    focusShape = CircleShape,
                    onTap = {
                        current = button.name
                        showButtonModal = true
                    },
                    onDragEnd = { l, t -> handleDrag(button.name, l, t, STICK_SIZE, STICK_SIZE) },
                ) {
                    Box(
                        modifier = Modifier
                            .size(STICK_SIZE.dp)
                            .background(
                                if (hidden) Palette.white.copy(alpha = HIDDEN_FILL_ALPHA) else Palette.white,
                                CircleShape,
                            )
                            .hiddenOutline(hidden, null),
                    )
                }
                else -> {
                    val scale = button.scale ?: 1.0
                    val (bw, bh) = if (button.isKey) {
                        (button.width ?: 50.0) to (button.height ?: 50.0)
                    } else {
                        GamepadLayout.baseSize(button.name)
                    }
                    DraggableItem(
                        x = button.x,
                        y = button.y,
                        width = bw * scale,
                        height = bh * scale,
                        onTap = {
                            current = button.name
                            showButtonModal = true
                        },
                        onDragEnd = { l, t -> handleDrag(button.name, l, t, bw * scale, bh * scale) },
                    ) {
                        // A hidden control stays here, faint with a dashed outline, so it can be tapped
                        // and shown again. The outline is drawn apart from the dimmed art: a skin's own
                        // lines are already thin and nearly vanish at low alpha.
                        Box(
                            modifier = Modifier.hiddenOutline(hidden, if (button.isKey) 8.dp else null),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.alpha(if (hidden) HIDDEN_ART_ALPHA else 1f)) {
                                if (button.isKey) {
                                    KeyChipFace(button.keyLabel ?: "?", bw, bh, scale)
                                } else {
                                    PadButtonFace(button.name, scale, skin = skin)
                                }
                            }
                        }
                    }
                }
            }
        }

        EditorToolbar(
            label = profileLabel ?: stringResource(R.string.gamepad_default_profile),
            onSkin = onSkinChange?.let { { showSkinModal = true } },
            onCover = { coverMode = true },
            onAddKey = { keyPickerTarget = NEW_KEY },
            resetLabel = stringResource(if (onResetToDefault != null) R.string.gamepad_reset_to_default else R.string.gamepad_reset),
            onReset = {
                if (onResetToDefault != null) {
                    confirmReset = true
                } else {
                    buttons = GamepadLayout.buildDefault(surfaceW, surfaceH)
                }
            },
            onSave = { onSave(GamepadEditorResult(buttons, swipe, stickMode, surfaceW, surfaceH)) },
            onCancel = onCancel,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .zIndex(10f),
        )
    }

    if (showButtonModal && currentButton != null) {
        ButtonOptionsDialog(
            button = currentButton,
            onDismiss = { showButtonModal = false },
            onChange = { next -> update(currentButton.name) { next } },
            stickMode = stickMode,
            onStickMode = { stickMode = it },
            onChangeKey = { keyPickerTarget = currentButton.name },
            onRemoveKey = {
                buttons = buttons.filter { it.name != currentButton.name }
                showButtonModal = false
            },
            onAddStep = {
                editingStep = MacroStepEdit(-1, MacroStep())
            },
            onEditStep = { index ->
                currentButton.macroSteps?.getOrNull(index)?.let { editingStep = MacroStepEdit(index, it) }
            },
        )
    }

    editingStep?.let { edit ->
        MacroStepDialog(
            edit = edit,
            onDismiss = { editingStep = null },
            onConfirm = { step ->
                val target = currentButton ?: return@MacroStepDialog
                val steps = target.macroSteps.orEmpty()
                val fallback = steps.firstOrNull()?.buttons?.firstOrNull() ?: "A"
                val normalized = GamepadLayout.normalizeStep(step, fallback)
                val next = steps.toMutableList()
                if (edit.index >= 0 && edit.index < next.size) next[edit.index] = normalized else next.add(normalized)
                update(target.name) { it.copy(macroSteps = next) }
                editingStep = null
            },
            onDelete = {
                val target = currentButton ?: return@MacroStepDialog
                val next = target.macroSteps.orEmpty().filterIndexed { i, _ -> i != edit.index }
                update(target.name) { it.copy(macroSteps = next) }
                editingStep = null
            },
        )
    }

    if (showSwipeModal) {
        SwipeDialog(
            swipe = swipe,
            shown = buttons.firstOrNull { it.name == GamepadLayout.SWIPE_AIM_NAME }?.isShown ?: true,
            onShown = { shown -> update(GamepadLayout.SWIPE_AIM_NAME) { it.copy(show = shown) } },
            onSwipe = { swipe = it },
            onDismiss = { showSwipeModal = false },
        )
    }

    if (showSkinModal && onSkinChange != null) {
        SkinDialog(skin = skin, onSkin = onSkinChange, onDismiss = { showSkinModal = false })
    }

    keyPickerTarget?.let { target ->
        KeyPickerDialog(
            onDismiss = { keyPickerTarget = null },
            onSelect = { picked: PickableKey ->
                if (target == NEW_KEY) {
                    val name = "KeyBtn_${System.currentTimeMillis()}_${Random.nextInt(1000)}"
                    buttons = buttons + ButtonConfig(
                        name = name,
                        kind = ButtonConfig.KIND_KEY,
                        keyVk = picked.vk,
                        keyLabel = picked.label,
                        x = GamepadLayout.snapToGrid(surfaceW / 2) - 25,
                        y = GamepadLayout.snapToGrid(surfaceH / 2) - 25,
                        show = true,
                        scale = 1.0,
                    )
                } else {
                    update(target) { it.copy(keyVk = picked.vk, keyLabel = picked.label) }
                }
                keyPickerTarget = null
            },
        )
    }

    if (confirmReset && onResetToDefault != null) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.gamepad_reset_to_default)) },
            text = { Text(stringResource(R.string.gamepad_reset_to_default_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetToDefault()
                    },
                    modifier = Modifier.tvFocusRing(),
                ) { Text(stringResource(R.string.gamepad_reset), color = Palette.danger) }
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

private const val STICK_SIZE = 100.0

/** A hidden control's art and fill in the editor: faint, but plainly there. */
private const val HIDDEN_ART_ALPHA = 0.5f
private const val HIDDEN_FILL_ALPHA = 0.3f

/**
 * A dashed outline around a control that is hidden in play, so the editor still shows where it
 * is (a [corner] of null draws a circle). Does nothing for a shown control.
 */
private fun Modifier.hiddenOutline(hidden: Boolean, corner: Dp?): Modifier =
    if (!hidden) {
        this
    } else {
        this.drawBehind {
            val stroke = Stroke(
                width = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
            val color = Palette.white.copy(alpha = 0.85f)
            if (corner == null) {
                drawCircle(color, size.minDimension / 2, style = stroke)
            } else {
                drawRoundRect(color, cornerRadius = CornerRadius(corner.toPx()), style = stroke)
            }
        }
    }
private const val NEW_KEY = "\u0000new"

@Composable
private fun SwipePadFace(w: Double, h: Double, hidden: Boolean) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(w.dp, h.dp)
            .background(Palette.accent.copy(alpha = if (hidden) 0.06f else 0.12f), shape)
            .border(1.5.dp, if (hidden) Palette.accent.copy(alpha = HIDDEN_ART_ALPHA) else Palette.accent, shape)
            .hiddenOutline(hidden, 12.dp),
    ) {
        Text(
            text = stringResource(R.string.gamepad_swipe_aim),
            color = Palette.accent,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun EditorToolbar(
    label: String,
    onSkin: (() -> Unit)?,
    onCover: () -> Unit,
    onAddKey: () -> Unit,
    resetLabel: String,
    onReset: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = 1200.dp)
            .fillMaxWidth(0.96f),
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f, fill = false)
                .background(Palette.black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = label,
                color = Palette.white,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 160.dp),
            )
            ToolbarDivider()
            if (onSkin != null) ToolChip(stringResource(R.string.gamepad_skin), onClick = onSkin)
            ToolChip(stringResource(R.string.gamepad_cover), onClick = onCover)
            ToolChip("+ " + stringResource(R.string.gamepad_add_a_key), onClick = onAddKey)
            ToolbarDivider()
            OutlinedButton(onClick = onReset, modifier = Modifier.padding(horizontal = 3.dp).tvFocusRing()) {
                Text(resetLabel, maxLines = 1)
            }
            Button(onClick = onSave, modifier = Modifier.padding(horizontal = 3.dp).tvFocusRing()) {
                Text(stringResource(R.string.gamepad_save))
            }
            TextButton(onClick = onCancel, modifier = Modifier.padding(horizontal = 3.dp).tvFocusRing()) {
                Text(stringResource(R.string.gamepad_cancel), color = Palette.white)
            }
        }
    }
}

@Composable
private fun ToolbarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .size(width = 1.dp, height = 24.dp)
            .background(Palette.white.copy(alpha = 0.25f)),
    )
}

@Composable
private fun ToolChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .tvFocusRing(shape)
            .background(if (selected) Palette.accent.copy(alpha = 0.25f) else Palette.white.copy(alpha = 0f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(text = label, color = Palette.white, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun ButtonOptionsDialog(
    button: ButtonConfig,
    onDismiss: () -> Unit,
    onChange: (ButtonConfig) -> Unit,
    stickMode: Int,
    onStickMode: (Int) -> Unit,
    onChangeKey: () -> Unit,
    onRemoveKey: () -> Unit,
    onAddStep: () -> Unit,
    onEditStep: (Int) -> Unit,
) {
    val name = button.name
    val isStick = button.isStick
    val isMacro = GamepadLayout.isMacroButtonName(name)
    EditorDialog(onDismiss = onDismiss) {
        if (isStick) {
            // The fixed / free stick layout is one setting for the whole pad; it lives on the sticks.
            SectionTitle(stringResource(R.string.gamepad_joystick_title))
            RadioGroup(
                options = listOf(stringResource(R.string.gamepad_free) to 1, stringResource(R.string.gamepad_fixed) to 0),
                selected = stickMode,
                onSelect = onStickMode,
            )
        }
        if (!isStick) {
            val scale = button.scale ?: 1.0
            SectionTitle("${stringResource(R.string.gamepad_size)}: ${jsNumber(scale)}")
            SnapSlider(value = scale, min = 0.5, max = 4.0, step = 0.1, onChange = { onChange(button.copy(scale = it)) })
        }
        BoolSection(
            title = stringResource(R.string.gamepad_show_title),
            value = button.isShown,
            onChange = { onChange(button.copy(show = it)) },
            falseLabel = stringResource(R.string.gamepad_hide),
            trueLabel = stringResource(R.string.gamepad_show),
            trueFirst = true,
        )
        if (!isStick && !button.isKey) {
            BoolSection(
                title = stringResource(R.string.gamepad_turbo),
                value = button.turbo ?: false,
                onChange = { onChange(button.copy(turbo = it)) },
                falseLabel = stringResource(R.string.gamepad_disable),
                trueLabel = stringResource(R.string.gamepad_enable),
            )
        }
        if (button.isKey) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRow()
                    .clickable(onClick = onChangeKey)
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            ) {
                Text(stringResource(R.string.gamepad_change_key), color = Palette.text)
                Text(button.keyLabel ?: "", color = Palette.textSoft, fontSize = 13.sp)
            }
            TextButton(onClick = onRemoveKey, modifier = Modifier.tvFocusRing()) {
                Text(stringResource(R.string.gamepad_remove_key), color = Palette.danger)
            }
        }
        if (!isStick && name != "Nexus" && !isMacro) {
            BoolSection(
                title = stringResource(R.string.gamepad_toggle_hold),
                value = button.holdToggle ?: false,
                onChange = { onChange(button.copy(holdToggle = it)) },
                falseLabel = stringResource(R.string.gamepad_disable),
                trueLabel = stringResource(R.string.gamepad_enable),
            )
        }
        if (isMacro) {
            MacroSection(button, onChange, onAddStep, onEditStep)
        }
        CloseButton(stringResource(R.string.gamepad_close), onDismiss)
    }
}

@Composable
private fun MacroSection(
    button: ButtonConfig,
    onChange: (ButtonConfig) -> Unit,
    onAddStep: () -> Unit,
    onEditStep: (Int) -> Unit,
) {
    val steps = button.macroSteps.orEmpty()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        BoldText(stringResource(R.string.gamepad_macro_sequence), Modifier.weight(1f))
        IconButton(onClick = onAddStep, modifier = Modifier.tvFocusRing(CircleShape)) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.gamepad_add_action), tint = Palette.text)
        }
    }
    Divider(color = Palette.outline)
    if (steps.isEmpty()) {
        DimText(stringResource(R.string.gamepad_no_action_steps))
    } else {
        Column(modifier = Modifier.heightIn(max = 220.dp)) {
            steps.forEachIndexed { index, step ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusRow()
                        .clickable { onEditStep(index) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    Text(macroStepTitle(step, index), color = Palette.text)
                    Text(macroStepDescription(step), color = Palette.textSoft, fontSize = 12.sp)
                }
            }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        Text(stringResource(R.string.gamepad_loop_macro), color = Palette.text, modifier = Modifier.weight(1f))
        Switch(
            checked = button.macroLoopEnabled ?: false,
            onCheckedChange = { onChange(button.copy(macroLoopEnabled = it)) },
            modifier = Modifier.tvFocusRing(),
        )
    }
    var interval by remember(button.name) {
        mutableStateOf(GamepadLayout.normalizeLoopIntervalMs(button.macroLoopIntervalMs).toDouble())
    }
    ValueLabel("${stringResource(R.string.gamepad_loop_interval)}: ${interval.toInt()}ms")
    SnapSlider(
        value = interval,
        min = 0.0,
        max = 10000.0,
        step = 50.0,
        onChange = { interval = it },
        onChangeFinished = {
            onChange(button.copy(macroLoopIntervalMs = GamepadLayout.normalizeLoopIntervalMs(interval)))
        },
    )
}

@Composable
private fun macroStepTitle(step: MacroStep, index: Int): String =
    if (step.isStick) {
        val stick = stringResource(if (step.stick == "right") R.string.gamepad_right_stick else R.string.gamepad_left_stick)
        "${index + 1}. ${stringResource(R.string.gamepad_stick)}: $stick"
    } else {
        "${index + 1}. ${step.buttons.joinToString(" + ")}"
    }

@Composable
private fun macroStepDescription(step: MacroStep): String {
    val wait = "${stringResource(R.string.gamepad_wait)}: ${step.waitAfterMs}ms"
    return if (step.isStick) {
        "X: ${fixed2(step.x)} · Y: ${fixed2(step.y)} · ${stringResource(R.string.gamepad_move)}: ${step.durationMs}ms · $wait"
    } else {
        "${stringResource(R.string.gamepad_hold)}: ${step.durationMs}ms · $wait"
    }
}

private fun fixed2(v: Double): String = String.format(Locale.US, "%.2f", v)

@Composable
private fun MacroStepDialog(
    edit: MacroStepEdit,
    onDismiss: () -> Unit,
    onConfirm: (MacroStep) -> Unit,
    onDelete: () -> Unit,
) {
    var step by remember(edit) { mutableStateOf(edit.step) }
    EditorDialog(
        onDismiss = onDismiss,
        title = stringResource(if (edit.index != -1) R.string.gamepad_edit_action else R.string.gamepad_add_action),
    ) {
        SegmentButtons(
            options = listOf(
                stringResource(R.string.gamepad_button_macro) to !step.isStick,
                stringResource(R.string.gamepad_stick_macro) to step.isStick,
            ),
        ) { i ->
            step = if (i == 0) {
                step.copy(type = MacroStep.TYPE_BUTTONS)
            } else {
                step.copy(type = MacroStep.TYPE_STICK, buttons = step.buttons.ifEmpty { listOf("A") })
            }
        }
        if (step.isStick) {
            SegmentButtons(
                options = listOf(
                    stringResource(R.string.gamepad_left_stick) to (step.stick != "right"),
                    stringResource(R.string.gamepad_right_stick) to (step.stick == "right"),
                ),
            ) { i -> step = step.copy(stick = if (i == 0) "left" else "right") }
            ValueLabel("X: ${fixed2(step.x)}")
            SnapSlider(value = step.x, min = -1.0, max = 1.0, step = 0.01, onChange = { step = step.copy(x = it) })
            ValueLabel("Y: ${fixed2(step.y)}")
            SnapSlider(value = step.y, min = -1.0, max = 1.0, step = 0.01, onChange = { step = step.copy(y = it) })
        } else {
            Divider(color = Palette.outline)
            Column(modifier = Modifier.heightIn(max = 220.dp)) {
                GamepadLayout.MACRO_ALLOWED_BUTTONS.forEach { name ->
                    val selected = name in step.buttons
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusRow()
                            .clickable {
                                step = step.copy(buttons = if (selected) step.buttons - name else step.buttons + name)
                            }
                            .padding(horizontal = 4.dp),
                    ) {
                        Text(name, color = Palette.text, modifier = Modifier.weight(1f))
                        Checkbox(checked = selected, onCheckedChange = null)
                    }
                }
            }
        }
        ValueLabel(
            "${stringResource(if (step.isStick) R.string.gamepad_move_duration else R.string.gamepad_hold_duration)}: ${step.durationMs}ms",
        )
        SnapSlider(
            value = step.durationMs.toDouble(),
            min = 30.0,
            max = 5000.0,
            step = 10.0,
            onChange = { step = step.copy(durationMs = it.toInt()) },
        )
        ValueLabel("${stringResource(R.string.gamepad_wait_after)}: ${step.waitAfterMs}ms")
        SnapSlider(
            value = step.waitAfterMs.toDouble(),
            min = 0.0,
            max = 3000.0,
            step = 10.0,
            onChange = { step = step.copy(waitAfterMs = it.toInt()) },
        )
        DialogActions {
            if (edit.index != -1) {
                TextButton(onClick = onDelete, modifier = Modifier.tvFocusRing()) {
                    Text(stringResource(R.string.gamepad_delete), color = Palette.danger)
                }
            }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.tvFocusRing()) {
                Text(stringResource(R.string.gamepad_cancel))
            }
            Button(onClick = { onConfirm(step) }, modifier = Modifier.tvFocusRing()) {
                Text(stringResource(R.string.gamepad_confirm))
            }
        }
    }
}

@Composable
private fun activationOptions(): List<Pair<String, Int>> = listOf(
    stringResource(R.string.gamepad_while_lt) to 1,
    stringResource(R.string.gamepad_while_lb) to 2,
    stringResource(R.string.gamepad_while_either) to 3,
    stringResource(R.string.gamepad_always) to 4,
)

@Composable
private fun SwipeDialog(
    swipe: SwipeConfig,
    shown: Boolean,
    onShown: (Boolean) -> Unit,
    onSwipe: (SwipeConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorDialog(onDismiss = onDismiss) {
        BoolSection(
            title = stringResource(R.string.gamepad_swipe_aim),
            value = shown,
            onChange = onShown,
            falseLabel = stringResource(R.string.gamepad_disable),
            trueLabel = stringResource(R.string.gamepad_enable),
        )
        SectionTitle("${stringResource(R.string.gamepad_swipe_sens)}: ${swipe.sensitivity}")
        SnapSlider(
            value = swipe.sensitivity.toDouble(),
            min = 0.0,
            max = 100.0,
            step = 1.0,
            onChange = { onSwipe(swipe.copy(sensitivity = it.toInt())) },
        )
        DimText(stringResource(R.string.gamepad_swipe_desc))
        SectionTitle("${stringResource(R.string.gamepad_swipe_accel)}: ${swipe.acceleration}")
        SnapSlider(
            value = swipe.acceleration.toDouble(),
            min = 0.0,
            max = 100.0,
            step = 1.0,
            onChange = { onSwipe(swipe.copy(acceleration = it.toInt())) },
        )
        DimText(stringResource(R.string.gamepad_swipe_accel_desc))
        BoolSection(
            title = stringResource(R.string.gamepad_invert_swipe_y),
            value = swipe.invertY,
            onChange = { onSwipe(swipe.copy(invertY = it)) },
            falseLabel = stringResource(R.string.gamepad_disable),
            trueLabel = stringResource(R.string.gamepad_enable),
        )
        SectionTitle(stringResource(R.string.gamepad_swipe_activation))
        RadioGroup(options = activationOptions(), selected = swipe.activation, onSelect = { onSwipe(swipe.copy(activation = it)) })
        CloseButton(stringResource(R.string.gamepad_close), onDismiss)
    }
}

@Composable
private fun SkinDialog(skin: PadSkin, onSkin: (PadSkin) -> Unit, onDismiss: () -> Unit) {
    EditorDialog(onDismiss = onDismiss) {
        SectionTitle(stringResource(R.string.pad_skin))
        RadioGroup(
            options = listOf(
                stringResource(R.string.pad_skin_standard) to PadSkin.STANDARD,
                stringResource(R.string.pad_skin_dark_metal) to PadSkin.DARK_METAL,
                stringResource(R.string.pad_skin_line) to PadSkin.LINE,
                stringResource(R.string.pad_skin_keycap) to PadSkin.KEYCAP,
            ),
            selected = skin,
            onSelect = onSkin,
        )
        DimText(stringResource(R.string.PadSkinDesc))
        CloseButton(stringResource(R.string.gamepad_close), onDismiss)
    }
}
