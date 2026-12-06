package com.xstreaming.stream.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import com.xstreaming.gamepad.model.SensorConfig
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Gyro-aim math, a port of the RN stream screen's SensorData handler
 * (pages/native-stream/index.tsx) and the quantization in SensorModule.java /
 * GamepadSensorModule.java. Pure: feed it gyroscope samples with [onSample]
 * and let [apply] write the right stick of pad 0.
 */
class GyroAimModel(private val cfg: SensorConfig, var deadZone: Float) {
    private var carryX = 0f
    private var carryY = 0f

    /** The latest gyro right stick, before the activation gate. */
    var stickX = 0f
        private set
    var stickY = 0f
        private set

    /**
     * One gyroscope sample (rad/s), already turned into the source's
     * stick axes: device `x = -values[0], y = values[1]`, controller
     * `x = -values[1], y = -values[0]`.
     */
    fun onSample(x: Float, y: Float) {
        val sx = (1 shl 8) * cfg.sensitivityX / 100f
        val sy = (1 shl 8) * cfg.sensitivityY / 100f
        val nowX = sx * x + carryX
        val nowY = sy * y + carryY
        val roundX = jsRound(nowX)
        val roundY = jsRound(nowY)
        carryX = nowX - roundX
        carryY = nowY - roundY
        var outX = roundX.coerceIn(-MAX, MAX) / MAX.toFloat()
        var outY = roundY.coerceIn(-MAX, MAX) / MAX.toFloat()
        // Each toggle is independent: swap first, then invert each axis.
        if (cfg.swapXY) {
            val t = outX
            outX = outY
            outY = t
        }
        if (cfg.invertX) outX = -outX
        if (cfg.invertY) outY = -outY
        stickX = round3(outX) * scale(cfg.sensitivityX)
        stickY = round3(outY) * scale(cfg.sensitivityY)
    }

    /**
     * Pad 0 as the game should see it with gyro aim. Gyro stays out while the
     * right stick is in use ([rightStickMoving]: a physical stick past 0.1, the
     * on-screen right stick or swipe-aim). Otherwise the right stick is the
     * gyro while the activation is met (1 LT, 2 LB, 3 either, 4 always) and
     * centred when it isn't.
     */
    fun apply(frame: GamepadFrame, rightStickMoving: Boolean): GamepadFrame {
        if (rightStickMoving) return frame
        val active = when (cfg.activation) {
            1 -> lt(frame)
            2 -> lb(frame)
            3 -> lt(frame) || lb(frame)
            4 -> true
            else -> false
        }
        return if (active) frame.copy(rightX = stickX, rightY = stickY) else frame.copy(rightX = 0f, rightY = 0f)
    }

    fun reset() {
        carryX = 0f
        carryY = 0f
        stickX = 0f
        stickY = 0f
    }

    /** A released trigger (0) never counts, also with a dead zone of 0. */
    private fun lt(frame: GamepadFrame) = frame.leftTrigger > 0f && frame.leftTrigger >= deadZone
    private fun lb(frame: GamepadFrame) = frame.isPressed(GamepadButtons.LEFT_SHOULDER)

    companion object {
        private const val MAX = 32767

        /** Above 10000 the sensitivity also scales the stick (15000 -> 1.5x), as in RN. */
        fun scale(sensitivity: Int): Float = if (sensitivity > 10000) sensitivity / 10000f else 1f

        /** Java Math.round (half up). */
        private fun jsRound(v: Float): Int = Math.round(v)

        /** JS Number(value.toFixed(3)). */
        private fun round3(v: Float): Float = ((v * 1000f).roundToInt() / 1000f)

        /** A physical right stick reading that counts as "moving" (RN onStickMove). */
        fun isMoving(x: Float, y: Float): Boolean = abs(x) > 0.1f || abs(y) > 0.1f
    }
}

/**
 * Reads the gyroscope for [GyroAimModel]: this device's (mode 1) or the
 * controllers' own (mode 2, Android 12+ InputDevice.getSensorManager).
 * Samples arrive on the main thread. Main thread only.
 */
internal class GyroSensorSource(
    context: Context,
    private val mode: Int,
    private val onSample: (x: Float, y: Float) -> Unit,
) : SensorEventListener {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val registered = HashMap<SensorManager, Sensor>()
    private var running = false

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = rescan()
        override fun onInputDeviceChanged(deviceId: Int) = rescan()
        override fun onInputDeviceRemoved(deviceId: Int) = rescan()
    }

    fun start() {
        if (running) return
        running = true
        if (mode == MODE_CONTROLLER) {
            (appContext.getSystemService(Context.INPUT_SERVICE) as? InputManager)
                ?.registerInputDeviceListener(deviceListener, handler)
        }
        rescan()
    }

    fun stop() {
        if (!running) return
        running = false
        if (mode == MODE_CONTROLLER) {
            (appContext.getSystemService(Context.INPUT_SERVICE) as? InputManager)
                ?.unregisterInputDeviceListener(deviceListener)
        }
        for (manager in registered.keys) runCatching { manager.unregisterListener(this) }
        registered.clear()
    }

    private fun rescan() {
        if (!running) return
        val wanted = HashMap<SensorManager, Sensor>()
        if (mode == MODE_DEVICE) {
            val manager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { wanted[manager] = it }
        } else if (mode == MODE_CONTROLLER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (id in InputDevice.getDeviceIds()) {
                val dev = InputDevice.getDevice(id) ?: continue
                if (!isGamepad(dev)) continue
                val manager = runCatching { dev.sensorManager }.getOrNull() ?: continue
                manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { wanted[manager] = it }
            }
        }
        // Controller sensor managers are per device: drop gone ones, add new ones.
        for (manager in registered.keys.toList()) {
            if (manager !in wanted) {
                runCatching { manager.unregisterListener(this) }
                registered.remove(manager)
            }
        }
        for ((manager, sensor) in wanted) {
            if (manager in registered) continue
            val ok = runCatching {
                manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST, handler)
            }.getOrDefault(false)
            if (ok) registered[manager] = sensor
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running || event.sensor.type != Sensor.TYPE_GYROSCOPE || event.values.size < 2) return
        val v = event.values
        if (mode == MODE_CONTROLLER) onSample(-v[1], -v[0]) else onSample(-v[0], v[1])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun isGamepad(dev: InputDevice): Boolean {
        val sources = dev.sources
        val pad = sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        return pad && range(dev, MotionEvent.AXIS_X) != null && range(dev, MotionEvent.AXIS_Y) != null
    }

    private fun range(dev: InputDevice, axis: Int): InputDevice.MotionRange? =
        dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) ?: dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD)

    companion object {
        const val MODE_DEVICE = 1
        const val MODE_CONTROLLER = 2
    }
}
