package com.xstreaming.stream.xcloud

import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadControl
import com.xstreaming.input.GamepadFrame
import com.xstreaming.stream.TouchAction
import com.xstreaming.stream.TouchPointerEvent
import com.xstreaming.xcloud.XcloudGamepadFrame
import com.xstreaming.xcloud.XcloudPointerEvent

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
    private var aimX = 0f
    private var aimY = 0f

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

    /** Mouse look: right stick of pad 0 while non-zero (RN applyAim wrote gpState's right stick). */
    @Synchronized
    fun aim(x: Float, y: Float): List<XcloudGamepadFrame> {
        aimX = x
        aimY = y
        return snapshot()
    }

    @Synchronized
    fun clearKeys(): List<XcloudGamepadFrame> {
        keyButtons = 0
        keyLeftTrigger = 0f
        keyRightTrigger = 0f
        keyStickX = 0f
        keyStickY = 0f
        aimX = 0f
        aimY = 0f
        return snapshot()
    }

    @Synchronized
    fun snapshot(): List<XcloudGamepadFrame> {
        val aiming = aimX != 0f || aimY != 0f
        val keysActive = keyButtons != 0 || keyLeftTrigger > 0f || keyRightTrigger > 0f ||
            keyStickX != 0f || keyStickY != 0f || aiming
        val merged = LinkedHashMap(pads)
        if (keysActive || merged.isEmpty()) {
            val base = merged[0] ?: GamepadFrame(index = 0)
            val keysOnStick = keyStickX != 0f || keyStickY != 0f
            merged[0] = base.copy(
                buttons = base.buttons or keyButtons,
                leftX = if (keysOnStick) keyStickX else base.leftX,
                leftY = if (keysOnStick) keyStickY else base.leftY,
                rightX = if (aiming) aimX else base.rightX,
                rightY = if (aiming) aimY else base.rightY,
                leftTrigger = maxOf(base.leftTrigger, keyLeftTrigger),
                rightTrigger = maxOf(base.rightTrigger, keyRightTrigger),
            )
        }
        return merged.values.sortedBy { it.index }.map { it.toXcloud() }
    }
}

/**
 * [com.xstreaming.input.PointerInput.buttons] bits (DOM MouseEvent.buttons:
 * 1 left, 2 right, 4 middle, 8 back, 16 forward) to the DOM button numbers
 * the key/mouse bindings use (MouseEvent.button: 0 left, 1 middle, 2 right,
 * 3 back, 4 forward).
 */
internal val XCLOUD_MOUSE_BUTTONS: List<Pair<Int, Int>> = listOf(1 to 0, 2 to 2, 4 to 1, 8 to 3, 16 to 4)

/** No contact size on Android touches: RN fell back to about one pixel of the picture. */
internal const val XCLOUD_TOUCH_SIZE = 0.001

/** RN NativeTouchOverlay's PointerWireData for one finger event (coordinates 0..1 of the picture). */
internal fun TouchPointerEvent.toXcloud(): XcloudPointerEvent = XcloudPointerEvent(
    height = XCLOUD_TOUCH_SIZE,
    pressure = if (action == TouchAction.UP) 0.0 else 1.0,
    twist = 0.0,
    width = XCLOUD_TOUCH_SIZE,
    pointerId = pointerId.coerceAtLeast(0).toDouble(),
    x = x.coerceIn(0f, 1f).toDouble(),
    y = y.coerceIn(0f, 1f).toDouble(),
    type = when (action) {
        TouchAction.DOWN -> "pointerdown"
        TouchAction.MOVE -> "pointermove"
        TouchAction.UP -> "pointerup"
    },
    clientHeight = 1.0,
    clientWidth = 1.0,
)
