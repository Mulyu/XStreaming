package com.xstreaming.input

import kotlinx.coroutines.flow.StateFlow

/**
 * Contract owned by S8 (input). S5/S6 (stream sessions) consume
 * [GamepadFrame]/[KeyInput]/[PointerInput]; S9 (gamepad editor) consumes
 * [InputBindingsRepository]. Add members with defaults; don't break callers.
 */

/** Xbox-layout button bits for [GamepadFrame.buttons]. */
object GamepadButtons {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val X = 1 shl 2
    const val Y = 1 shl 3
    const val DPAD_UP = 1 shl 4
    const val DPAD_DOWN = 1 shl 5
    const val DPAD_LEFT = 1 shl 6
    const val DPAD_RIGHT = 1 shl 7
    const val LEFT_SHOULDER = 1 shl 8
    const val RIGHT_SHOULDER = 1 shl 9
    const val LEFT_THUMB = 1 shl 10
    const val RIGHT_THUMB = 1 shl 11
    const val VIEW = 1 shl 12
    const val MENU = 1 shl 13
    const val NEXUS = 1 shl 14
}

/** One controller's full state. Axes -1..1 (Y up is negative), triggers 0..1. */
data class GamepadFrame(
    val index: Int = 0,
    val buttons: Int = 0,
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f,
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f,
) {
    fun isPressed(button: Int): Boolean = buttons and button != 0
}

/** A physical/virtual keyboard key, as an Android KeyEvent key code. */
data class KeyInput(val keyCode: Int, val down: Boolean)

/** Relative mouse/trackpad movement and button state (GFN mouse input). */
data class PointerInput(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val buttons: Int = 0,
    val wheel: Float = 0f,
    /** Horizontal wheel, positive to the right (Windows units, 120 per notch). */
    val wheelX: Float = 0f,
)

/** Which pad control a physical key or button is mapped to. */
enum class GamepadControl {
    A, B, X, Y,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_TRIGGER, RIGHT_TRIGGER,
    LEFT_THUMB, RIGHT_THUMB, VIEW, MENU, NEXUS,
}

/**
 * Key-code -> pad-control mapping (the RN "gamepad map" setting). Stored in
 * the existing settings blob so current users keep their mapping.
 */
interface InputBindingsRepository {
    val bindings: StateFlow<Map<Int, GamepadControl>>
    fun setBinding(keyCode: Int, control: GamepadControl?)
    fun resetToDefaults()

    /**
     * Writes a whole game-map draft (button name -> key code) at once, as the
     * RN screen's Save did. Duplicate key codes are kept in storage and the
     * later entry in stored order wins at runtime (RN `sweap()`). The default
     * sets each button in turn, for test doubles.
     */
    fun replaceAll(map: Map<String, Int>) {
        for ((name, keyCode) in map) {
            val control = GamepadMapping.controlForName(name) ?: continue
            setBinding(keyCode, control)
        }
    }

    /** The key code currently mapped to [control], if any (game-map editor rows). */
    fun keyCodeFor(control: GamepadControl): Int? =
        bindings.value.entries.firstOrNull { it.value == control }?.key

    /** Re-read storage (e.g. after the RN side or SettingsActivity wrote). */
    fun reload() {}

    /**
     * Physical keyboard / mouse -> pad bindings ("user.inputBindings"), for the
     * input-mapping screen (S9) and the xCloud keyboard path (S5). The default
     * is an in-memory store so test doubles of this interface need not care.
     */
    val keyMouse: KeyMouseBindingsRepository get() = InMemoryKeyMouseBindingsRepository.shared
}

/** One of the four left-stick directions a keyboard key can push. */
enum class StickDirection { UP, DOWN, LEFT, RIGHT }

/** What a physical keyboard key stands for: a pad control or a left-stick direction. */
sealed interface KeyBindingTarget {
    data class Button(val control: GamepadControl) : KeyBindingTarget
    data class Stick(val direction: StickDirection) : KeyBindingTarget
}

/**
 * Keyboard/mouse -> pad bindings. [keys] is keyed by Android KeyEvent key
 * code; [mouse] by DOM MouseEvent.button numbering (0 left, 1 middle,
 * 2 right, 3 back, 4 forward), as the RN app stores them.
 */
data class KeyMouseBindings(
    val keys: Map<Int, KeyBindingTarget> = emptyMap(),
    val mouse: Map<Int, GamepadControl> = emptyMap(),
)

interface KeyMouseBindingsRepository {
    val bindings: StateFlow<KeyMouseBindings>
    fun assignKey(keyCode: Int, target: KeyBindingTarget)
    fun unbindKey(keyCode: Int)
    fun assignMouse(button: Int, control: GamepadControl)
    fun unbindMouse(button: Int)
    fun resetToDefaults()
}
