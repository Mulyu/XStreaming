package com.xstreaming.stream.gfn

import com.xstreaming.gfn.GAMEPAD_A
import com.xstreaming.gfn.GAMEPAD_B
import com.xstreaming.gfn.GAMEPAD_BACK
import com.xstreaming.gfn.GAMEPAD_DPAD_DOWN
import com.xstreaming.gfn.GAMEPAD_DPAD_LEFT
import com.xstreaming.gfn.GAMEPAD_DPAD_RIGHT
import com.xstreaming.gfn.GAMEPAD_DPAD_UP
import com.xstreaming.gfn.GAMEPAD_GUIDE
import com.xstreaming.gfn.GAMEPAD_LB
import com.xstreaming.gfn.GAMEPAD_LS
import com.xstreaming.gfn.GAMEPAD_RB
import com.xstreaming.gfn.GAMEPAD_RS
import com.xstreaming.gfn.GAMEPAD_START
import com.xstreaming.gfn.GAMEPAD_X
import com.xstreaming.gfn.GAMEPAD_Y
import com.xstreaming.gfn.GamepadInput
import com.xstreaming.gfn.MOUSE_LEFT
import com.xstreaming.gfn.MOUSE_MIDDLE
import com.xstreaming.gfn.MOUSE_RIGHT
import com.xstreaming.gfn.MOUSE_X1
import com.xstreaming.gfn.MOUSE_X2
import com.xstreaming.gfn.normalizeAxisToInt16
import com.xstreaming.gfn.normalizeTriggerToUint8
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame

/** Input conversions from the app's contract types to GFN's wire values. */
object GfnInputMapping {
    private val BUTTON_MAP = listOf(
        GamepadButtons.A to GAMEPAD_A,
        GamepadButtons.B to GAMEPAD_B,
        GamepadButtons.X to GAMEPAD_X,
        GamepadButtons.Y to GAMEPAD_Y,
        GamepadButtons.LEFT_SHOULDER to GAMEPAD_LB,
        GamepadButtons.RIGHT_SHOULDER to GAMEPAD_RB,
        GamepadButtons.VIEW to GAMEPAD_BACK,
        GamepadButtons.MENU to GAMEPAD_START,
        GamepadButtons.LEFT_THUMB to GAMEPAD_LS,
        GamepadButtons.RIGHT_THUMB to GAMEPAD_RS,
        GamepadButtons.DPAD_UP to GAMEPAD_DPAD_UP,
        GamepadButtons.DPAD_DOWN to GAMEPAD_DPAD_DOWN,
        GamepadButtons.DPAD_LEFT to GAMEPAD_DPAD_LEFT,
        GamepadButtons.DPAD_RIGHT to GAMEPAD_DPAD_RIGHT,
        GamepadButtons.NEXUS to GAMEPAD_GUIDE,
    )

    private fun finite(v: Float): Float = if (v.isFinite()) v else 0f

    /**
     * [GamepadFrame] (screen-down positive Y) -> GFN XInput packet (up
     * positive Y). Port of streamAdapter.ts's gpStateToGfnInput. The pad index
     * (0..3, co-op) becomes the GFN controller id.
     */
    fun toGfn(frame: GamepadFrame): GamepadInput {
        var buttons = 0
        for ((bit, mask) in BUTTON_MAP) {
            if (frame.buttons and bit != 0) buttons = buttons or mask
        }
        return GamepadInput(
            controllerId = frame.index.coerceIn(0, 3),
            buttons = buttons,
            leftTrigger = normalizeTriggerToUint8(finite(frame.leftTrigger)),
            rightTrigger = normalizeTriggerToUint8(finite(frame.rightTrigger)),
            leftStickX = normalizeAxisToInt16(finite(frame.leftX)),
            leftStickY = normalizeAxisToInt16(-finite(frame.leftY)),
            rightStickX = normalizeAxisToInt16(finite(frame.rightX)),
            rightStickY = normalizeAxisToInt16(-finite(frame.rightY)),
        )
    }

    /**
     * [com.xstreaming.input.PointerInput.buttons] is read as a DOM
     * MouseEvent.buttons mask (1 left, 2 right, 4 middle, 8 back, 16
     * forward); these are the GFN button numbers for each bit.
     */
    val POINTER_BUTTONS = listOf(
        1 to MOUSE_LEFT,
        2 to MOUSE_RIGHT,
        4 to MOUSE_MIDDLE,
        8 to MOUSE_X1,
        16 to MOUSE_X2,
    )

    /** GFN buttons that went down and up between two pointer button masks. */
    fun buttonChanges(previous: Int, next: Int): Pair<List<Int>, List<Int>> {
        val down = ArrayList<Int>()
        val up = ArrayList<Int>()
        for ((bit, button) in POINTER_BUTTONS) {
            val was = previous and bit != 0
            val now = next and bit != 0
            if (now && !was) down.add(button)
            if (was && !now) up.add(button)
        }
        return down to up
    }
}
