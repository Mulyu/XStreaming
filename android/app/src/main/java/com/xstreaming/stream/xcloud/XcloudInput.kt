package com.xstreaming.stream.xcloud

import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadControl
import com.xstreaming.input.GamepadFrame
import com.xstreaming.xcloud.XcloudGamepadFrame

/**
 * [GamepadFrame] (the input contract) to the input channel's InputFrame.
 * Both use the browser Gamepad convention (stick Y up is negative); the
 * packet writer flips Y itself.
 */
internal fun GamepadFrame.toXcloud(): XcloudGamepadFrame {
    fun bit(mask: Int) = if (buttons and mask != 0) 1 else 0
    return XcloudGamepadFrame(
        gamepadIndex = index,
        nexus = bit(GamepadButtons.NEXUS),
        menu = bit(GamepadButtons.MENU),
        view = bit(GamepadButtons.VIEW),
        a = bit(GamepadButtons.A),
        b = bit(GamepadButtons.B),
        x = bit(GamepadButtons.X),
        y = bit(GamepadButtons.Y),
        dpadUp = bit(GamepadButtons.DPAD_UP),
        dpadDown = bit(GamepadButtons.DPAD_DOWN),
        dpadLeft = bit(GamepadButtons.DPAD_LEFT),
        dpadRight = bit(GamepadButtons.DPAD_RIGHT),
        leftShoulder = bit(GamepadButtons.LEFT_SHOULDER),
        rightShoulder = bit(GamepadButtons.RIGHT_SHOULDER),
        leftThumb = bit(GamepadButtons.LEFT_THUMB),
        rightThumb = bit(GamepadButtons.RIGHT_THUMB),
        leftThumbXAxis = leftX.toDouble(),
        leftThumbYAxis = leftY.toDouble(),
        rightThumbXAxis = rightX.toDouble(),
        rightThumbYAxis = rightY.toDouble(),
        leftTrigger = leftTrigger.toDouble(),
        rightTrigger = rightTrigger.toDouble(),
    )
}

/** The [GamepadButtons] bit for a pad control; triggers have none (they are axes). */
internal fun GamepadControl.buttonBit(): Int = when (this) {
    GamepadControl.A -> GamepadButtons.A
    GamepadControl.B -> GamepadButtons.B
    GamepadControl.X -> GamepadButtons.X
    GamepadControl.Y -> GamepadButtons.Y
    GamepadControl.DPAD_UP -> GamepadButtons.DPAD_UP
    GamepadControl.DPAD_DOWN -> GamepadButtons.DPAD_DOWN
    GamepadControl.DPAD_LEFT -> GamepadButtons.DPAD_LEFT
    GamepadControl.DPAD_RIGHT -> GamepadButtons.DPAD_RIGHT
    GamepadControl.LEFT_SHOULDER -> GamepadButtons.LEFT_SHOULDER
    GamepadControl.RIGHT_SHOULDER -> GamepadButtons.RIGHT_SHOULDER
    GamepadControl.LEFT_THUMB -> GamepadButtons.LEFT_THUMB
    GamepadControl.RIGHT_THUMB -> GamepadButtons.RIGHT_THUMB
    GamepadControl.VIEW -> GamepadButtons.VIEW
    GamepadControl.MENU -> GamepadButtons.MENU
    GamepadControl.NEXUS -> GamepadButtons.NEXUS
    GamepadControl.LEFT_TRIGGER, GamepadControl.RIGHT_TRIGGER -> 0
}

/**
 * Keeps the last frame per pad and the pad-0 state that keyboard/mouse
 * input produces (xCloud has no keyboard channel, so keys become pad 0
 * input), and merges the two into what the input channel sends.
 * Thread-safe.
 */
internal class XcloudPadState {
    private val pads = LinkedHashMap<Int, GamepadFrame>()
    private var keyButtons = 0
    private var keyLeftTrigger = 0f
    private var keyRightTrigger = 0f
    private var keyStickX = 0f
    private var keyStickY = 0f

    @Synchronized
    fun setPad(frame: GamepadFrame): List<XcloudGamepadFrame> {
        pads[frame.index] = frame
        return snapshot()
    }

    @Synchronized
    fun press(control: GamepadControl, down: Boolean): List<XcloudGamepadFrame> {
        when (control) {
            GamepadControl.LEFT_TRIGGER -> keyLeftTrigger = if (down) 1f else 0f
            GamepadControl.RIGHT_TRIGGER -> keyRightTrigger = if (down) 1f else 0f
            else -> keyButtons = if (down) keyButtons or control.buttonBit() else keyButtons and control.buttonBit().inv()
        }
        return snapshot()
    }

    @Synchronized
    fun moveLeftStick(x: Float, y: Float): List<XcloudGamepadFrame> {
        keyStickX = x
        keyStickY = y
        return snapshot()
    }

    @Synchronized
    fun clearKeys(): List<XcloudGamepadFrame> {
        keyButtons = 0
        keyLeftTrigger = 0f
        keyRightTrigger = 0f
        keyStickX = 0f
        keyStickY = 0f
        return snapshot()
    }

    @Synchronized
    fun snapshot(): List<XcloudGamepadFrame> {
        val keysActive = keyButtons != 0 || keyLeftTrigger > 0f || keyRightTrigger > 0f ||
            keyStickX != 0f || keyStickY != 0f
        val merged = LinkedHashMap(pads)
        if (keysActive || merged.isEmpty()) {
            val base = merged[0] ?: GamepadFrame(index = 0)
            val keysOnStick = keyStickX != 0f || keyStickY != 0f
            merged[0] = base.copy(
                buttons = base.buttons or keyButtons,
                leftX = if (keysOnStick) keyStickX else base.leftX,
                leftY = if (keysOnStick) keyStickY else base.leftY,
                leftTrigger = maxOf(base.leftTrigger, keyLeftTrigger),
                rightTrigger = maxOf(base.rightTrigger, keyRightTrigger),
            )
        }
        return merged.values.sortedBy { it.index }.map { it.toXcloud() }
    }
}
