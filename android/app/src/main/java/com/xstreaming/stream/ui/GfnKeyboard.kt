package com.xstreaming.stream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gfn.KEY_MOD_ALT
import com.xstreaming.gfn.KEY_MOD_CTRL
import com.xstreaming.gfn.KEY_MOD_META
import com.xstreaming.gfn.KEY_MOD_SHIFT

/** Sends one GFN key packet: Windows VK, modifier mask, down or up. */
internal fun interface GfnKeySender {
    fun send(vk: Int, modifiers: Int, down: Boolean)
}

/**
 * Port of features/virtual-keyboard's useKeyboardModifiers: the Shift / Ctrl
 * / Alt / Win latch shared by the on-screen keyboard and the profile's key
 * buttons. A tap latches a modifier down until it is tapped again, so a
 * latched Shift from a key button applies to a letter typed on the keyboard.
 */
internal class GfnKeyLatch(private val sender: GfnKeySender) {
    var latched by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** The latched modifier bits, leaving out [excludeBit]. */
    fun modifierMask(excludeBit: Int = 0): Int {
        var mask = 0
        for (bit in latched) if (bit != excludeBit) mask = mask or bit
        return mask
    }

    fun toggleModifier(vk: Int, bit: Int) {
        if (bit in latched) {
            latched = latched - bit
            sender.send(vk, modifierMask(bit), false)
        } else {
            latched = latched + bit
            sender.send(vk, modifierMask(bit), true)
        }
    }

    fun keyDown(vk: Int) = sender.send(vk, modifierMask(), true)

    fun keyUp(vk: Int) = sender.send(vk, modifierMask(), false)

    /** Lets go of every latched modifier (input mode left, screen closed). */
    fun releaseAll() {
        if (latched.isEmpty()) return
        for (bit in latched) MOD_BIT_TO_VK[bit]?.let { sender.send(it, 0, false) }
        latched = emptySet()
    }

    companion object {
        const val VK_LSHIFT = 0xa0
        const val VK_LCTRL = 0xa2
        const val VK_LALT = 0xa4
        const val VK_META = 0x5b

        /** virtualKeys.ts VK_TO_MOD_BIT: the keys that latch instead of being held. */
        val VK_TO_MOD_BIT: Map<Int, Int> = mapOf(
            VK_LSHIFT to KEY_MOD_SHIFT,
            VK_LCTRL to KEY_MOD_CTRL,
            VK_LALT to KEY_MOD_ALT,
            VK_META to KEY_MOD_META,
        )
        val MOD_BIT_TO_VK: Map<Int, Int> = VK_TO_MOD_BIT.entries.associate { (vk, bit) -> bit to vk }
    }
}

/** One key on the on-screen keyboard: label, Windows VK, relative width. */
private data class KeyDef(val label: String, val vk: Int, val weight: Float = 1f, val small: Boolean = false)

private fun key(label: String, vk: Int, weight: Float = 1f, small: Boolean = false) = KeyDef(label, vk, weight, small)

private val FUNCTION_ROW = listOf(key("Esc", 0x1b, 1.3f, true)) + (1..12).map { key("F$it", 0x6f + it, 1f, true) }

private val MAIN_ROWS = listOf(
    listOf(key("`", 0xc0)) + (1..9).map { key("$it", 0x30 + it) } + listOf(
        key("0", 0x30), key("-", 0xbd), key("=", 0xbb), key("⌫", 0x08, 1.7f),
    ),
    listOf(key("Tab", 0x09, 1.5f, true)) + "QWERTYUIOP".map { key("$it", it.code) } + listOf(
        key("[", 0xdb), key("]", 0xdd), key("\\", 0xdc, 1.2f),
    ),
    listOf(key("Caps", 0x14, 1.75f, true)) + "ASDFGHJKL".map { key("$it", it.code) } + listOf(
        key(";", 0xba), key("'", 0xde), key("Enter", 0x0d, 2f, true),
    ),
    listOf(key("Shift", GfnKeyLatch.VK_LSHIFT, 2.25f, true)) + "ZXCVBNM".map { key("$it", it.code) } + listOf(
        key(",", 0xbc), key(".", 0xbe), key("/", 0xbf), key("Shift", GfnKeyLatch.VK_LSHIFT, 2f, true),
    ),
)

private val BOTTOM_ROW = listOf(
    key("Ctrl", GfnKeyLatch.VK_LCTRL, 1.5f, true),
    key("Win", GfnKeyLatch.VK_META, 1.2f, true),
    key("Alt", GfnKeyLatch.VK_LALT, 1.2f, true),
    key("Space", 0x20, 6.5f, true),
    key("Alt", GfnKeyLatch.VK_LALT, 1.2f, true),
    key("Ctrl", GfnKeyLatch.VK_LCTRL, 1.5f, true),
)

private val NAV_TOP = listOf(key("Ins", 0x2d, small = true), key("Home", 0x24, small = true), key("PgUp", 0x21, small = true))
private val NAV_BOTTOM = listOf(key("Del", 0x2e, small = true), key("End", 0x23, small = true), key("PgDn", 0x22, small = true))
private val ARROW_UP = key("↑", 0x26)
private val ARROW_ROW = listOf(key("←", 0x25), key("↓", 0x28), key("→", 0x27))

private val KeyShape = RoundedCornerShape(7.dp)

/**
 * Calls [onDown] when a finger lands on this element and [onUp] when the
 * last one lifts (or the element leaves the screen with a finger on it).
 */
private fun Modifier.keyPress(key: Any?, onDown: () -> Unit, onUp: () -> Unit): Modifier = pointerInput(key) {
    var down = false
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                for (change in event.changes) {
                    if (change.changedToDownIgnoreConsumed() && !down) {
                        down = true
                        onDown()
                    }
                    change.consume()
                }
                if (down && event.changes.none { it.pressed }) {
                    down = false
                    onUp()
                }
            }
        }
    } finally {
        if (down) onUp()
    }
}

/** Swallows touches on the panel's gaps so they don't reach the game. */
private fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/**
 * Port of features/virtual-keyboard's VirtualKeyboard: a full PC keyboard
 * (function row, US layout, Ctrl/Win/Alt, navigation and arrows) docked at
 * the bottom. GFN + Native touch only. Shift/Ctrl/Alt/Win latch through
 * [latch]; other keys are held while the finger is down and let go if the
 * panel closes mid-press.
 */
@Composable
internal fun GfnVirtualKeyboard(latch: GfnKeyLatch, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val currentLatch by rememberUpdatedState(latch)
    val held = remember { HashSet<Int>() }
    DisposableEffect(Unit) {
        onDispose {
            held.forEach { currentLatch.keyUp(it) }
            held.clear()
        }
    }

    @Composable
    fun RowScope.Key(def: KeyDef) {
        val bit = GfnKeyLatch.VK_TO_MOD_BIT[def.vk]
        val active = bit != null && bit in latch.latched
        val press = if (bit != null) {
            Modifier.keyPress(def, onDown = {}, onUp = { currentLatch.toggleModifier(def.vk, bit) })
        } else {
            Modifier.keyPress(
                def,
                onDown = {
                    held += def.vk
                    currentLatch.keyDown(def.vk)
                },
                onUp = {
                    held -= def.vk
                    currentLatch.keyUp(def.vk)
                },
            )
        }
        KeyFace(def.label, def.small, active, Modifier.weight(def.weight).fillMaxHeight().then(press))
    }

    @Composable
    fun ColumnScope.KeyRow(keys: List<KeyDef>, weight: Float) {
        Row(Modifier.fillMaxWidth().weight(weight), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            keys.forEach { Key(it) }
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .swallowTouches()
            .background(Palette.scrim.copy(alpha = 0.94f))
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally)
                .size(36.dp, 4.dp)
                .background(Palette.text.copy(alpha = 0.18f), RoundedCornerShape(999.dp)),
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.stream_keyboard),
                color = Palette.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.size(26.dp)
                    .background(Palette.white.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                    .keyPress(onClose, onDown = {}, onUp = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", color = Palette.textSoft, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(264.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KeyRow(FUNCTION_ROW, 0.65f)
                MAIN_ROWS.forEach { KeyRow(it, 1f) }
                KeyRow(BOTTOM_ROW, 1f)
            }
            Column(Modifier.width(172.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KeyRow(NAV_TOP, 0.65f)
                KeyRow(NAV_BOTTOM, 1f)
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().height(42.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Spacer(Modifier.weight(1f))
                    Key(ARROW_UP)
                    Spacer(Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().height(42.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ARROW_ROW.forEach { Key(it) }
                }
            }
        }
    }
}

@Composable
private fun KeyFace(label: String, small: Boolean, active: Boolean, modifier: Modifier) {
    Box(
        modifier
            .background(
                if (active) Palette.Provider.gfn.copy(alpha = 0.22f) else Palette.white.copy(alpha = 0.05f),
                KeyShape,
            )
            .border(
                if (active) 2.dp else 1.dp,
                if (active) Palette.Provider.gfn else Palette.text.copy(alpha = 0.1f),
                KeyShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) Palette.Provider.gfnBright else Palette.text,
            fontSize = if (small) 10.5.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/**
 * Port of CustomKeyButtons: the profile's `kind: "key"` buttons over the
 * picture (GFN + Native touch), at their saved dp place and size. A
 * modifier key shares [latch]; another key with holdToggle latches itself;
 * any other key is held while pressed.
 */
@Composable
internal fun GfnKeyButtonsLayer(layout: List<ButtonConfig>, latch: GfnKeyLatch, opacity: Float = 0.7f) {
    val buttons = layout.filter { it.isKey && it.isShown && it.keyVk != null }
    if (buttons.isEmpty()) return
    Box(Modifier.fillMaxSize()) {
        for (button in buttons) {
            androidx.compose.runtime.key(button.name) {
                KeyButtonInstance(button, latch, opacity)
            }
        }
    }
}

@Composable
private fun BoxScope.KeyButtonInstance(button: ButtonConfig, latch: GfnKeyLatch, opacity: Float) {
    val vk = button.keyVk ?: return
    val currentLatch by rememberUpdatedState(latch)
    val modBit = GfnKeyLatch.VK_TO_MOD_BIT[vk]
    val holdToggle = button.holdToggle == true
    var localLatched by remember(vk) { mutableStateOf(false) }
    val localRef = remember(vk) { BooleanArray(1) }
    // Removed or hidden while latched: let the key go.
    DisposableEffect(vk) {
        onDispose { if (localRef[0]) currentLatch.keyUp(vk) }
    }
    val press = Modifier.keyPress(
        button,
        onDown = {
            when {
                modBit != null -> currentLatch.toggleModifier(vk, modBit)
                holdToggle -> {
                    val next = !localRef[0]
                    localRef[0] = next
                    localLatched = next
                    if (next) currentLatch.keyDown(vk) else currentLatch.keyUp(vk)
                }
                else -> currentLatch.keyDown(vk)
            }
        },
        onUp = {
            if (modBit == null && !holdToggle) currentLatch.keyUp(vk)
        },
    )
    val active = if (modBit != null) modBit in latch.latched else localLatched
    val scale = button.scale ?: 1.0
    val width = (button.width ?: 50.0) * scale
    val height = (button.height ?: 50.0) * scale
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .offset(button.x.dp, button.y.dp)
            .size(width.dp, height.dp)
            .alpha(opacity)
            .background(
                if (active) Palette.Provider.gfn.copy(alpha = 0.35f) else Palette.white.copy(alpha = 0.06f),
                shape,
            )
            .border(1.dp, if (active) Palette.Provider.gfn else Palette.text.copy(alpha = 0.16f), shape)
            .then(press),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            button.keyLabel ?: "?",
            color = Palette.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/** The key buttons for the current profile, laid out for the whole screen like the virtual pad. */
@Composable
internal fun GfnKeyButtonsForProfile(controller: StreamController) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value.toDouble()
        val height = maxHeight.value.toDouble()
        val version = controller.padVersion
        val layout = remember(width, height, version) { controller.padLayout(width, height) }
        GfnKeyButtonsLayer(layout, controller.gfnKeys)
    }
}
