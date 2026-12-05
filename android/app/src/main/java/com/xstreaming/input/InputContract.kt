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
}
