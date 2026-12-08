package com.xstreaming.input

import kotlin.math.abs
import kotlin.math.sign

/**
 * Builds [GamepadFrame]s from physical controller input, the way the RN
 * stream screen (pages/native-stream) did from MainActivity's events:
 *
 * - keys go through the user's key-code -> control bindings;
 * - the D-pad hat reports KEYCODE_DPAD_* codes, which use the same bindings;
 * - sticks get the "dead_zone" setting's linear rescale (normaliseAxis);
 * - analog triggers win once any has been seen; until then a digital
 *   L2/R2 key counts as a full pull (RN ignored digital triggers outright,
 *   which left controllers without trigger axes with no triggers at all);
 * - co-op ([coop]) gives the first four controllers their own frame, by the
 *   controller index the reader assigns (a removed pad's slot goes to the
 *   next one); otherwise every controller drives frame 0.
 *
 * Pure and single-threaded: call it from the thread that delivers input
 * (the main thread) and read [frames] from the same thread, or copy them.
 */
class GamepadFrameAssembler(
    bindings: Map<Int, GamepadControl>,
    deadZone: Float = 0.1f,
    private val coop: Boolean = false,
) {
    var bindings: Map<Int, GamepadControl> = bindings
    var deadZone: Float = deadZone

    private class Player {
        var buttons = 0
        var leftX = 0f
        var leftY = 0f
        var rightX = 0f
        var rightY = 0f
        var leftTrigger = 0f
        var rightTrigger = 0f
        var analogTriggers = false
        val hatControls = HashSet<GamepadControl>()
    }

    private val players = Array(if (coop) MAX_COOP_PLAYERS else 1) { Player() }
    private val coopSlots = LinkedHashMap<Int, Int>()

    /** One frame per player (1, or up to 4 in co-op), indexed 0..n-1. */
    fun frames(): List<GamepadFrame> = players.mapIndexed { index, p ->
        GamepadFrame(
            index = index,
            buttons = p.buttons,
            leftX = p.leftX,
            leftY = p.leftY,
            rightX = p.rightX,
            rightY = p.rightY,
            leftTrigger = p.leftTrigger,
            rightTrigger = p.rightTrigger,
        )
    }

    /** resolveGamepadState: which player a controller index drives, or null to drop it. */
    private fun player(controllerIndex: Int): Player? {
        if (!coop) return players[0]
        if (controllerIndex < 0) return null
        val slot = coopSlots[controllerIndex] ?: run {
            // Lowest free slot, so a reconnecting pad takes the place it left.
            val free = players.indices.firstOrNull { it !in coopSlots.values } ?: return null
            free.also { coopSlots[controllerIndex] = it }
        }
        return players[slot]
    }

    /** The player slot (0..3) a controller drives in co-op, claiming the lowest free one; null outside co-op or when full. */
    fun ensureSlot(controllerIndex: Int): Int? {
        if (!coop || controllerIndex < 0) return null
        player(controllerIndex) ?: return null
        return coopSlots[controllerIndex]
    }

    /** Controller index -> player slot for every controller holding one. */
    fun slots(): Map<Int, Int> = LinkedHashMap(coopSlots)

    /**
     * Moves a controller to [slot]; whoever held it (and its held state) takes the controller's old
     * slot, so two pads can be swapped without anything getting stuck.
     */
    fun assignSlot(controllerIndex: Int, slot: Int) {
        if (!coop || slot !in players.indices) return
        val current = ensureSlot(controllerIndex) ?: return
        if (current == slot) return
        val other = coopSlots.entries.firstOrNull { it.value == slot }?.key
        val tmp = players[current]
        players[current] = players[slot]
        players[slot] = tmp
        coopSlots[controllerIndex] = slot
        if (other != null) coopSlots[other] = current
    }

    /** A controller key press/release. Returns false when the key is not bound. */
    fun onKey(controllerIndex: Int, keyCode: Int, down: Boolean): Boolean {
        val control = bindings[keyCode] ?: return false
        val p = player(controllerIndex) ?: return true
        when (control) {
            GamepadControl.LEFT_TRIGGER -> if (!p.analogTriggers) p.leftTrigger = if (down) 1f else 0f
            GamepadControl.RIGHT_TRIGGER -> if (!p.analogTriggers) p.rightTrigger = if (down) 1f else 0f
            else -> setButton(p, control, down)
        }
        return true
    }

    /** syncDpadState: the hat's currently pressed KEYCODE_DPAD_* codes (empty when centred). */
    fun onHat(controllerIndex: Int, pressedKeyCodes: Collection<Int>) {
        val p = player(controllerIndex) ?: return
        val now = HashSet<GamepadControl>()
        for (code in HAT_KEY_CODES) {
            val control = bindings[code] ?: continue
            if (GamepadMapping.buttonBit(control) == 0) continue
            if (code in pressedKeyCodes) now += control
        }
        for (control in p.hatControls) if (control !in now) setButton(p, control, false)
        for (control in now) setButton(p, control, true)
        p.hatControls.clear()
        p.hatControls += now
    }

    /** Both sticks, -1..1, Y down positive (Android axis convention). */
    fun onSticks(controllerIndex: Int, leftX: Float, leftY: Float, rightX: Float, rightY: Float) {
        val p = player(controllerIndex) ?: return
        p.leftX = normaliseAxis(leftX)
        p.leftY = normaliseAxis(leftY)
        p.rightX = normaliseAxis(rightX)
        p.rightY = normaliseAxis(rightY)
    }

    /** Analog triggers, 0..1. Readings under [TRIGGER_FLOOR] count as released. */
    fun onTriggers(controllerIndex: Int, left: Float, right: Float) {
        val p = player(controllerIndex) ?: return
        if (!p.analogTriggers && (left > 0f || right > 0f)) p.analogTriggers = true
        if (!p.analogTriggers) return
        p.leftTrigger = if (left >= TRIGGER_FLOOR) left.coerceAtMost(1f) else 0f
        p.rightTrigger = if (right >= TRIGGER_FLOOR) right.coerceAtMost(1f) else 0f
    }

    /**
     * A USB-driver report ("onGamepadReport"): XBOX_360 button mask plus
     * analog values. USB mode always drives player 0 and ignores the
     * user's key bindings, as the RN screen did.
     */
    fun onUsbReport(
        buttonMask: Int,
        leftTrigger: Float,
        rightTrigger: Float,
        leftX: Float,
        leftY: Float,
        rightX: Float,
        rightY: Float,
    ) {
        val p = players[0]
        p.buttons = GamepadMapping.buttonsFromUsbMask(buttonMask)
        p.leftTrigger = leftTrigger
        p.rightTrigger = rightTrigger
        p.leftX = normaliseAxis(leftX)
        p.leftY = normaliseAxis(leftY)
        p.rightX = normaliseAxis(rightX)
        p.rightY = normaliseAxis(rightY)
    }

    /**
     * A controller went away: release what it held. In co-op its player slot
     * is freed for the next controller; otherwise frame 0 (shared by every
     * controller) is cleared.
     */
    fun releaseController(controllerIndex: Int) {
        if (!coop) {
            players[0] = Player()
            return
        }
        val slot = coopSlots.remove(controllerIndex) ?: return
        // Other players keep their slot (the game would see a pad swap otherwise).
        players[slot] = Player()
    }

    /** Releases every button and centres every axis (focus loss, stream stop). */
    fun reset() {
        for (i in players.indices) players[i] = Player()
        coopSlots.clear()
    }

    /** normaliseAxis: values inside the dead zone are 0; the rest is rescaled to keep 0..1. */
    fun normaliseAxis(value: Float): Float {
        val dz = deadZone
        if (dz <= 0f) return value
        if (abs(value) < dz) return 0f
        return (value - sign(value) * dz) / (1f - dz)
    }

    private fun setButton(p: Player, control: GamepadControl, down: Boolean) {
        val bit = GamepadMapping.buttonBit(control)
        if (bit == 0) return
        p.buttons = if (down) p.buttons or bit else p.buttons and bit.inv()
    }

    companion object {
        const val MAX_COOP_PLAYERS = 4
        const val TRIGGER_FLOOR = 0.05f

        // KeyEvent.KEYCODE_DPAD_UP/DOWN/LEFT/RIGHT.
        val HAT_KEY_CODES = intArrayOf(19, 20, 21, 22)
    }
}
