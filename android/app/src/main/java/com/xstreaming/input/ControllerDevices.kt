package com.xstreaming.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Which input devices are game controllers (GamepadManager.isGameControllerDevice)
 * and whether one is attached (hasPhysicalController / onGamepadConnectionChanged),
 * without the React Native bridge.
 */
object ControllerDevices {

    private fun joystickRange(dev: InputDevice, axis: Int): InputDevice.MotionRange? =
        dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK)
            ?: dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD)

    private fun hasJoystickAxes(dev: InputDevice): Boolean =
        dev.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK &&
            joystickRange(dev, MotionEvent.AXIS_X) != null &&
            joystickRange(dev, MotionEvent.AXIS_Y) != null

    private fun hasGamepadButtons(dev: InputDevice): Boolean =
        dev.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD

    fun isGameController(device: InputDevice?): Boolean {
        device ?: return false
        if (hasJoystickAxes(device) || hasGamepadButtons(device)) return true
        // https://issuetracker.google.com/issues/163120692: on Android 11 input
        // can arrive from a "virtual" device -1 standing in for any attached pad.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R && device.id == -1) {
            return InputDevice.getDeviceIds().any { id ->
                val dev = InputDevice.getDevice(id) ?: return@any false
                hasJoystickAxes(dev) || hasGamepadButtons(dev)
            }
        }
        return false
    }

    /** Whether a physical game controller is attached right now. */
    fun hasPhysicalController(): Boolean =
        InputDevice.getDeviceIds().any { isGameController(InputDevice.getDevice(it)) }

    /** Emits [hasPhysicalController] now and whenever a device is added, removed or changed. */
    fun physicalControllerPresence(context: Context): Flow<Boolean> = callbackFlow {
        val inputManager = context.applicationContext.getSystemService(Context.INPUT_SERVICE) as InputManager
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                trySend(hasPhysicalController())
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                trySend(hasPhysicalController())
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                trySend(hasPhysicalController())
            }
        }
        trySend(hasPhysicalController())
        inputManager.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        awaitClose { inputManager.unregisterInputDeviceListener(listener) }
    }.distinctUntilChanged()
}
