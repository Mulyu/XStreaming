package com.xstreaming.input

/**
 * Names and default tables shared with the RN app (entities/gamepad and
 * features/physical-input). The stored JSON uses these exact names, so they
 * must never change.
 */
object GamepadMapping {
    /** RN button name ("DPadUp", "LeftShoulder", ...) for each [GamepadControl]. */
    val NAMES: Map<GamepadControl, String> = linkedMapOf(
        GamepadControl.A to "A",
        GamepadControl.B to "B",
        GamepadControl.X to "X",
        GamepadControl.Y to "Y",
        GamepadControl.DPAD_UP to "DPadUp",
        GamepadControl.DPAD_DOWN to "DPadDown",
        GamepadControl.DPAD_LEFT to "DPadLeft",
        GamepadControl.DPAD_RIGHT to "DPadRight",
        GamepadControl.LEFT_SHOULDER to "LeftShoulder",
        GamepadControl.RIGHT_SHOULDER to "RightShoulder",
        GamepadControl.LEFT_TRIGGER to "LeftTrigger",
        GamepadControl.RIGHT_TRIGGER to "RightTrigger",
        GamepadControl.LEFT_THUMB to "LeftThumb",
        GamepadControl.RIGHT_THUMB to "RightThumb",
        GamepadControl.VIEW to "View",
        GamepadControl.MENU to "Menu",
        GamepadControl.NEXUS to "Nexus",
    )

    private val BY_NAME: Map<String, GamepadControl> = NAMES.entries.associate { (k, v) -> v to k }

    fun controlForName(name: String): GamepadControl? = BY_NAME[name]

    fun nameOf(control: GamepadControl): String = NAMES.getValue(control)

    /**
     * entities/gamepad GAMEPAD_MAPING: button name -> Android key code, the
     * default for the "native_gamepad_maping" setting. "Touchpad" (98,
     * KEYCODE_BUTTON_C) has no [GamepadControl]; it is kept in storage as is.
     */
    val DEFAULT_NATIVE_MAP: Map<String, Int> = linkedMapOf(
        "A" to 96,
        "B" to 97,
        "X" to 99,
        "Y" to 100,
        "DPadUp" to 19,
        "DPadDown" to 20,
        "DPadLeft" to 21,
        "DPadRight" to 22,
        "LeftShoulder" to 102,
        "RightShoulder" to 103,
        "LeftThumb" to 106,
        "RightThumb" to 107,
        "LeftTrigger" to 104,
        "RightTrigger" to 105,
        "Menu" to 108,
        "View" to 109,
        "Nexus" to 110,
        "Touchpad" to 98,
    )

    /** The order the RN game-map screen lists buttons in. */
    val GAME_MAP_ORDER: List<GamepadControl> = listOf(
        GamepadControl.A, GamepadControl.B, GamepadControl.X, GamepadControl.Y,
        GamepadControl.DPAD_UP, GamepadControl.DPAD_DOWN, GamepadControl.DPAD_LEFT, GamepadControl.DPAD_RIGHT,
        GamepadControl.LEFT_SHOULDER, GamepadControl.RIGHT_SHOULDER,
        GamepadControl.LEFT_TRIGGER, GamepadControl.RIGHT_TRIGGER,
        GamepadControl.LEFT_THUMB, GamepadControl.RIGHT_THUMB,
        GamepadControl.VIEW, GamepadControl.MENU, GamepadControl.NEXUS,
    )

    /**
     * Inverts a stored button-name -> key-code map to key code -> control,
     * as native-stream's `sweap()` does: when two buttons share a key code,
     * the later entry wins. Unknown names (e.g. "Touchpad") are skipped.
     */
    fun toKeyCodeBindings(stored: Map<String, Int>): Map<Int, GamepadControl> {
        val out = LinkedHashMap<Int, GamepadControl>()
        for ((name, keyCode) in stored) {
            val control = controlForName(name) ?: continue
            out[keyCode] = control
        }
        return out
    }

    /**
     * XBOX_360_GAMEPAD_MAPING: the button bitmask the USB driver
     * (input/ControllerHandler, "onGamepadReport") reports. Triggers come as
     * separate analog values.
     */
    val USB_BUTTON_MASKS: Map<GamepadControl, Int> = linkedMapOf(
        GamepadControl.A to 4096,
        GamepadControl.B to 8192,
        GamepadControl.X to 16384,
        GamepadControl.Y to 32768,
        GamepadControl.DPAD_UP to 1,
        GamepadControl.DPAD_DOWN to 2,
        GamepadControl.DPAD_LEFT to 4,
        GamepadControl.DPAD_RIGHT to 8,
        GamepadControl.LEFT_SHOULDER to 256,
        GamepadControl.RIGHT_SHOULDER to 512,
        GamepadControl.LEFT_THUMB to 64,
        GamepadControl.RIGHT_THUMB to 128,
        GamepadControl.MENU to 16,
        GamepadControl.VIEW to 32,
        GamepadControl.NEXUS to 1024,
    )

    /** The [GamepadButtons] bit for a digital control; triggers have none. */
    fun buttonBit(control: GamepadControl): Int = when (control) {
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

    /** USB report bitmask -> [GamepadButtons] bits. */
    fun buttonsFromUsbMask(mask: Int): Int {
        var bits = 0
        for ((control, m) in USB_BUTTON_MASKS) {
            if (mask and m != 0) bits = bits or buttonBit(control)
        }
        return bits
    }
}
