package com.xstreaming.input

import android.util.SparseIntArray
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.sqrt

/**
 * Feeds Android key/motion events from a game controller into a
 * [GamepadFrameAssembler]. This is MainActivity's stream-screen path
 * (onKeyDown/onKeyUp/onGenericMotionEvent -> "onGamepadKeyDown",
 * "onDpadKeyDown", "onTrigger", "onStickMove") without the React Native
 * bridge: the stream screen (S7) calls [onKeyEvent] / [onMotionEvent] from
 * its Activity or `Modifier.onKeyEvent` and reads frames off the assembler.
 *
 * Main thread only.
 */
class AndroidGamepadReader(private val assembler: GamepadFrameAssembler) {

    private val indexByDeviceId = SparseIntArray()
    private val usedIndices = HashSet<Int>()

    /** Returns true when the event came from a gamepad and was consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.source and InputDevice.SOURCE_GAMEPAD != InputDevice.SOURCE_GAMEPAD) return false
        val down = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return true
        }
        val index = controllerIndex(event)
        val remap = JoyConRemap.remap(event.device, event.scanCode)
        if (remap != null) {
            if (remap.hatDirection != null) {
                assembler.onHat(index, if (down) listOf(remap.hatDirection) else emptyList())
            }
            assembler.onKey(index, remap.keyCode, down)
        } else {
            assembler.onKey(index, event.keyCode, down)
        }
        return true
    }

    /** Returns true when the event is joystick input and was consumed. */
    fun onMotionEvent(event: MotionEvent): Boolean {
        // Mouse, touchpad and other pointer motion is not ours: leave it to the caller.
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK &&
            event.source and InputDevice.SOURCE_GAMEPAD != InputDevice.SOURCE_GAMEPAD
        ) {
            return false
        }
        val device = event.device
        val index = controllerIndex(event)

        // MainActivity's Dpad.isDpadDevice() is true for events *not* from
        // SOURCE_DPAD, i.e. the hat of a joystick motion event.
        if (event.source and InputDevice.SOURCE_DPAD != InputDevice.SOURCE_DPAD) {
            assembler.onHat(index, hatKeyCodes(event))
        }

        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK ||
            event.action != MotionEvent.ACTION_MOVE || device == null
        ) {
            return true
        }

        val (lt, rt) = readTriggers(device, event)
        assembler.onTriggers(index, lt, rt)

        val (rxAxis, ryAxis) = rightStickAxes(device)
        val left = radialDeadZone(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y))
        val right = if (rxAxis >= 0) {
            radialDeadZone(event.getAxisValue(rxAxis), event.getAxisValue(ryAxis))
        } else {
            0f to 0f
        }
        assembler.onSticks(index, left.first, left.second, right.first, right.second)
        return true
    }

    /** Registers every attached game controller now (so each shows up before its first input). */
    fun syncDevices() {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (!ControllerDevices.isGameController(dev)) continue
            assembler.ensureSlot(indexFor(id))
        }
    }

    /** Attached controllers as (controller index, device name), lowest index first. */
    fun controllers(): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        for (i in 0 until indexByDeviceId.size()) {
            val id = indexByDeviceId.keyAt(i)
            out += indexByDeviceId.valueAt(i) to (InputDevice.getDevice(id)?.name ?: "")
        }
        return out.sortedBy { it.first }
    }

    /** A device went away: free its controller index for the next one. */
    fun onDeviceRemoved(deviceId: Int) {
        val index = indexByDeviceId.get(deviceId, -1)
        if (index >= 0) {
            indexByDeviceId.delete(deviceId)
            usedIndices.remove(index)
            // Don't keep sending (or hand a new pad) what the old one last held.
            assembler.releaseController(index)
        }
    }

    /** putControllerInfo's gamepadIndex: a stable small index per game-controller device, else -1. */
    private fun controllerIndex(event: InputEvent): Int {
        val deviceId = event.deviceId
        if (deviceId < 0 || !ControllerDevices.isGameController(event.device)) return -1
        return indexFor(deviceId)
    }

    private fun indexFor(deviceId: Int): Int {
        val existing = indexByDeviceId.get(deviceId, -1)
        if (existing >= 0) return existing
        var index = 0
        while (index in usedIndices) index++
        usedIndices += index
        indexByDeviceId.put(deviceId, index)
        return index
    }

    companion object {
        /** MainActivity's fixed 10% radial stick dead zone, before the user's linear one. */
        const val RADIAL_DEAD_ZONE = 0.1f

        /** A signed ±0.5 threshold: some Bluetooth hats report -0.86 for a full press. */
        fun hatKeyCodes(event: MotionEvent): List<Int> {
            val x = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val y = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            return hatKeyCodes(x, y)
        }

        fun hatKeyCodes(x: Float, y: Float): List<Int> {
            val out = ArrayList<Int>(2)
            if (x <= -0.5f) out += KeyEvent.KEYCODE_DPAD_LEFT else if (x >= 0.5f) out += KeyEvent.KEYCODE_DPAD_RIGHT
            if (y <= -0.5f) out += KeyEvent.KEYCODE_DPAD_UP else if (y >= 0.5f) out += KeyEvent.KEYCODE_DPAD_DOWN
            return out
        }

        /** Zeroes a stick inside [RADIAL_DEAD_ZONE] (not rescaled), then clamps each axis to -1..1. */
        fun radialDeadZone(x: Float, y: Float): Pair<Float, Float> {
            val magnitude = sqrt((x * x + y * y).toDouble())
            if (magnitude <= RADIAL_DEAD_ZONE) return 0f to 0f
            return x.coerceIn(-1f, 1f) to y.coerceIn(-1f, 1f)
        }

        private fun range(dev: InputDevice, axis: Int): InputDevice.MotionRange? =
            dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK)
                ?: dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD)

        /** Picks the trigger axes the way Moonlight/MainActivity does, per controller family. */
        fun readTriggers(dev: InputDevice, event: MotionEvent): Pair<Float, Float> {
            val ltr = range(dev, MotionEvent.AXIS_LTRIGGER)
            val rtr = range(dev, MotionEvent.AXIS_RTRIGGER)
            val brake = range(dev, MotionEvent.AXIS_BRAKE)
            val gas = range(dev, MotionEvent.AXIS_GAS)
            val throttle = range(dev, MotionEvent.AXIS_THROTTLE)
            return when {
                // LTRIGGER/RTRIGGER (e.g. Ouya)
                ltr != null && rtr != null ->
                    event.getAxisValue(MotionEvent.AXIS_LTRIGGER) to event.getAxisValue(MotionEvent.AXIS_RTRIGGER)
                // GAS/BRAKE (e.g. Moga)
                brake != null && gas != null ->
                    event.getAxisValue(MotionEvent.AXIS_BRAKE) to event.getAxisValue(MotionEvent.AXIS_GAS)
                // THROTTLE/BRAKE (e.g. Xiaomi)
                brake != null && throttle != null ->
                    event.getAxisValue(MotionEvent.AXIS_BRAKE) to event.getAxisValue(MotionEvent.AXIS_THROTTLE)
                else -> {
                    val rx = range(dev, MotionEvent.AXIS_RX)
                    val ry = range(dev, MotionEvent.AXIS_RY)
                    if (rx != null && ry != null && dev.name != null) {
                        val oldDs4 = dev.vendorId == 0x054c && dev.hasKeys(KeyEvent.KEYCODE_BUTTON_C)[0]
                        if (oldDs4) {
                            // The old DS4 driver puts the triggers on RX/RY.
                            event.getAxisValue(MotionEvent.AXIS_RX) to event.getAxisValue(MotionEvent.AXIS_RY)
                        } else if (range(dev, MotionEvent.AXIS_Z) != null && range(dev, MotionEvent.AXIS_RZ) != null) {
                            event.getAxisValue(MotionEvent.AXIS_Z) to event.getAxisValue(MotionEvent.AXIS_RZ)
                        } else {
                            0f to 0f
                        }
                    } else {
                        0f to 0f
                    }
                }
            }
        }

        /** Right stick on Z/RZ when present, else RX/RY, else none (-1). */
        fun rightStickAxes(dev: InputDevice): Pair<Int, Int> = when {
            range(dev, MotionEvent.AXIS_Z) != null && range(dev, MotionEvent.AXIS_RZ) != null ->
                MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
            range(dev, MotionEvent.AXIS_RX) != null && range(dev, MotionEvent.AXIS_RY) != null ->
                MotionEvent.AXIS_RX to MotionEvent.AXIS_RY
            else -> -1 to -1
        }
    }
}

/**
 * MainActivity.handleRemapping: Nintendo Joy-Con report some buttons by scan
 * code only. [hatDirection] is set for the left Joy-Con's arrow buttons,
 * which RN also delivered as hat (D-pad) presses.
 */
object JoyConRemap {
    data class Remap(val keyCode: Int, val hatDirection: Int? = null)

    private const val NINTENDO = 0x057e
    private const val JOYCON_LEFT = 0x2006
    private const val JOYCON_RIGHT = 0x2007

    fun remap(device: InputDevice?, scanCode: Int): Remap? {
        device ?: return null
        if (device.vendorId != NINTENDO) return null
        return remap(device.productId, scanCode)
    }

    fun remap(productId: Int, scanCode: Int): Remap? = when (productId) {
        JOYCON_LEFT -> when (scanCode) {
            546 -> Remap(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT)
            547 -> Remap(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
            544 -> Remap(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
            545 -> Remap(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
            309 -> Remap(KeyEvent.KEYCODE_BUTTON_MODE) // screenshot
            310 -> Remap(KeyEvent.KEYCODE_BUTTON_L1)
            312 -> Remap(KeyEvent.KEYCODE_BUTTON_L2)
            314 -> Remap(KeyEvent.KEYCODE_BUTTON_SELECT)
            317 -> Remap(KeyEvent.KEYCODE_BUTTON_THUMBL)
            else -> null
        }
        JOYCON_RIGHT -> when (scanCode) {
            307 -> Remap(KeyEvent.KEYCODE_BUTTON_Y)
            308 -> Remap(KeyEvent.KEYCODE_BUTTON_X)
            304 -> Remap(KeyEvent.KEYCODE_BUTTON_A)
            305 -> Remap(KeyEvent.KEYCODE_BUTTON_B)
            311 -> Remap(KeyEvent.KEYCODE_BUTTON_R1)
            313 -> Remap(KeyEvent.KEYCODE_BUTTON_R2)
            315 -> Remap(KeyEvent.KEYCODE_BUTTON_START)
            316 -> Remap(KeyEvent.KEYCODE_BUTTON_MODE)
            318 -> Remap(KeyEvent.KEYCODE_BUTTON_THUMBR)
            else -> null
        }
        else -> null
    }
}
