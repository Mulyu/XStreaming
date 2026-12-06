package com.xstreaming.stream.ui

import com.xstreaming.gamepad.model.SensorConfig
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GyroAimModelTest {
    private fun model(cfg: SensorConfig = SensorConfig(mode = 1)) = GyroAimModel(cfg, deadZone = 0.1f)

    @Test
    fun quantizesLikeRn() {
        // sens 15000: (1 << 8) * 15000 / 100 = 38400 per rad/s, then 1.5x.
        val m = model()
        m.onSample(0.1f, -0.05f)
        // 3840 / 32767 = 0.1172 -> 0.117 * 1.5; -1920 / 32767 = -0.0586 -> -0.059 * 1.5
        assertEquals(0.1755f, m.stickX, 1e-5f)
        assertEquals(-0.0885f, m.stickY, 1e-5f)
        // Large rates clamp at 32767 -> 1.0, then the 1.5x scale.
        m.onSample(5f, 5f)
        assertEquals(1.5f, m.stickX, 1e-6f)
        assertEquals(1.5f, m.stickY, 1e-6f)
    }

    @Test
    fun noExtraScaleAtOrBelow10000() {
        val m = model(SensorConfig(mode = 1, sensitivityX = 10000, sensitivityY = 5000))
        m.onSample(100f, 100f)
        assertEquals(1f, m.stickX, 1e-6f)
        assertEquals(1f, m.stickY, 1e-6f)
    }

    @Test
    fun swapThenInvert() {
        val m = model(SensorConfig(mode = 1, sensitivityX = 10000, sensitivityY = 10000, swapXY = true, invertX = true))
        m.onSample(100f, -100f)
        // swap: x=-1, y=1; invert x: x=1.
        assertEquals(1f, m.stickX, 1e-6f)
        assertEquals(1f, m.stickY, 1e-6f)
    }

    @Test
    fun activationGates() {
        val lt = model(SensorConfig(mode = 1, activation = 1))
        lt.onSample(5f, 0f)
        val idle = GamepadFrame(rightX = 0.05f)
        assertEquals(0f, lt.apply(idle, rightStickMoving = false).rightX, 0f)
        assertEquals(1.5f, lt.apply(idle.copy(leftTrigger = 0.1f), rightStickMoving = false).rightX, 1e-6f)

        val lb = model(SensorConfig(mode = 1, activation = 2))
        lb.onSample(5f, 0f)
        assertEquals(0f, lb.apply(GamepadFrame(leftTrigger = 1f), false).rightX, 0f)
        assertEquals(1.5f, lb.apply(GamepadFrame(buttons = GamepadButtons.LEFT_SHOULDER), false).rightX, 1e-6f)

        val either = model(SensorConfig(mode = 1, activation = 3))
        either.onSample(5f, 0f)
        assertEquals(1.5f, either.apply(GamepadFrame(leftTrigger = 1f), false).rightX, 1e-6f)
        assertEquals(1.5f, either.apply(GamepadFrame(buttons = GamepadButtons.LEFT_SHOULDER), false).rightX, 1e-6f)

        val always = model(SensorConfig(mode = 1, activation = 4))
        always.onSample(5f, 0f)
        assertEquals(1.5f, always.apply(GamepadFrame(), false).rightX, 1e-6f)
    }

    @Test
    fun releasedTriggerIsOffWithZeroDeadZone() {
        val m = GyroAimModel(SensorConfig(mode = 1, activation = 1), deadZone = 0f)
        m.onSample(5f, 0f)
        assertEquals(0f, m.apply(GamepadFrame(), false).rightX, 0f)
        assertEquals(1.5f, m.apply(GamepadFrame(leftTrigger = 0.01f), false).rightX, 1e-6f)
    }

    @Test
    fun rightStickWins() {
        val m = model(SensorConfig(mode = 1, activation = 4))
        m.onSample(5f, 5f)
        val frame = GamepadFrame(rightX = -0.8f, rightY = 0.3f)
        assertEquals(frame, m.apply(frame, rightStickMoving = true))
        assertTrue(GyroAimModel.isMoving(0.2f, 0f))
        assertFalse(GyroAimModel.isMoving(0.1f, -0.1f))
    }
}
